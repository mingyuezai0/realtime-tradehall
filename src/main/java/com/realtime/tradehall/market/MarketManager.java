package com.realtime.tradehall.market;

import com.realtime.tradehall.TradeHall;
import com.realtime.tradehall.network.ModNetwork;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.WorldSavePath;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Authoritative market state, stored in <code>world/tradehall/market.dat</code>.
 * Only the server ever mutates this, and every change is broadcast as a snapshot.
 */
public class MarketManager {
    private static final Map<UUID, Listing> LISTINGS = new LinkedHashMap<>();
    private static final Map<UUID, Wallet> WALLETS = new HashMap<>();
    private static MinecraftServer server;
    private static long lastBroadcastTick = 0L;
    private static boolean dirty = false;

    /** Snapshot broadcast interval, in ticks (once per second). */
    private static final int BROADCAST_INTERVAL = 20;

    /** How many listings a single player may have up at once. */
    public static final int MAX_LISTINGS_PER_PLAYER = 20;

    public static final long MAX_PRICE = 9_999_999L;

    /**
     * Hard ceiling on a single listing's total (unit price × count). Settlement
     * pays the seller in physical stacks, so this keeps one trade from generating
     * hundreds of thousands of stacks and freezing the server thread.
     */
    public static final long MAX_TOTAL_PRICE = 1_000_000L;

    /** Deposits/withdrawals below this many units are free of charge. */
    public static final int WALLET_FEE_FREE_BELOW = 32;

    /** Fee charged for one deposit or withdrawal, in gold ingots. */
    public static final int WALLET_FEE_GOLD = 1;

    /** Whether a wallet operation of {@code amount} units costs a fee. */
    public static boolean walletFeeApplies(long amount) {
        return amount >= WALLET_FEE_FREE_BELOW;
    }

    public static void onServerStarting(MinecraftServer srv) {
        server = srv;
        LISTINGS.clear();
        WALLETS.clear();
        // Both are plain statics, so they survive the death of one MinecraftServer inside the
        // same JVM (integrated server: quit to title -> load a world) while getTicks() of the
        // new server starts again at 0. Without this reset the tick handler below stays idle
        // until the new session catches up with the old tick count, i.e. for the length of the
        // previous session: no broadcasts, no delivery flush, no periodic save.
        lastBroadcastTick = 0L;
        dirty = false;
        load();
        TradeHall.LOGGER.info("[实时交易行] 已加载 {} 条上架记录。", LISTINGS.size());
    }

    public static void onServerStopping(MinecraftServer srv) {
        save();
        server = null;
    }

    public static void onServerTick(MinecraftServer srv) {
        long tick = srv.getTicks();
        if (tick - lastBroadcastTick < BROADCAST_INTERVAL) {
            return;
        }
        lastBroadcastTick = tick;

        // Flush any goods that could not be handed over immediately.
        for (ServerPlayerEntity player : srv.getPlayerManager().getPlayerList()) {
            getWallet(player.getUuid()).flushDeliveries(player, srv);
        }

        if (dirty) {
            // Only clear the flag once the write really succeeded; clearing it first meant a
            // failing save silently dropped every change made since the previous flush.
            dirty = !save();
        }
        broadcastSnapshot(srv);
    }

    public static void onPlayerJoin(ServerPlayerEntity player) {
        broadcastSnapshot(player.getServer());
    }

    public static Wallet getWallet(UUID uuid) {
        return WALLETS.computeIfAbsent(uuid, k -> new Wallet());
    }

    public static List<Listing> getAllListings() {
        return new ArrayList<>(LISTINGS.values());
    }

    public static Listing getListing(UUID id) {
        return LISTINGS.get(id);
    }

    public static int countListingsOf(UUID seller) {
        int n = 0;
        for (Listing l : LISTINGS.values()) {
            if (l.getSellerUuid().equals(seller)) {
                n++;
            }
        }
        return n;
    }

    /**
     * Creates a listing. The goods are assumed to have already been removed from
     * the player's inventory by the caller.
     *
     * @return null on success, otherwise a player-facing error message.
     */
    public static Text createListing(ServerPlayerEntity player, ItemStack stack, Currency currency, long pricePerItem) {
        if (pricePerItem <= 0) {
            return Text.literal("§c价格必须大于 0。");
        }
        if (pricePerItem > MAX_PRICE) {
            return Text.literal("§c价格过高，请设置为 " + MAX_PRICE + " 以内。");
        }
        if (stack.isEmpty()) {
            return Text.literal("§c请选择要上架的物品。");
        }
        // Selling a currency for itself is meaningless (and lets players launder a
        // unit back and forth), so it has to be priced in a different currency.
        Currency soldAs = Currency.byItem(stack.getItem());
        if (soldAs != null && soldAs == currency) {
            return Text.literal("§c出售" + soldAs.getDisplayName()
                    + "时不能用" + currency.getDisplayName() + "结算，请换一种货币。");
        }
        // Guard the total, not just the unit price. A single sale is settled by
        // handing over physical currency stacks, so an absurd total would make the
        // server hand out millions of stacks and stall the main thread.
        long total = pricePerItem * stack.getCount();
        if (total <= 0 || total > MAX_TOTAL_PRICE) {
            return Text.literal("§c单笔挂单总价不能超过 " + MAX_TOTAL_PRICE
                    + "（当前 " + total + "）。请调低单价或减少数量。");
        }
        if (countListingsOf(player.getUuid()) >= MAX_LISTINGS_PER_PLAYER) {
            return Text.literal("§c你的上架数量已达上限（" + MAX_LISTINGS_PER_PLAYER + " 个）。");
        }
        UUID id = UUID.randomUUID();
        Listing listing = new Listing(id, player.getUuid(), player.getGameProfile().getName(),
                stack.copy(), currency, pricePerItem);
        LISTINGS.put(id, listing);
        dirty = true;
        broadcastSnapshot(player.getServer());
        return null;
    }

    /**
     * Buys a listing.
     *
     * @return null on success, otherwise a player-facing error message.
     */
    public static Text buyListing(ServerPlayerEntity buyer, UUID listingId) {
        Listing listing = LISTINGS.get(listingId);
        if (listing == null) {
            return Text.literal("§c该物品已下架。");
        }
        if (listing.getSellerUuid().equals(buyer.getUuid())) {
            return Text.literal("§c不能购买自己上架的物品。");
        }

        Currency currency = listing.getCurrency();
        long total = listing.getTotalPrice();
        if (total <= 0) {
            // Only reachable with a corrupted/hand-edited market.dat (fromNbt only rejects
            // price <= 0, so an absurd price can overflow the multiplication). Without this a
            // negative total would *credit* the buyer through Wallet.withdraw.
            return Text.literal("§c该挂单价格异常，已拒绝交易。");
        }
        Wallet buyerWallet = getWallet(buyer.getUuid());

        // Prefer the wallet balance; fall back to physical items of that currency.
        if (buyerWallet.canAfford(currency, total)) {
            buyerWallet.withdraw(currency, total);
        } else {
            int needed = (int) Math.min(Integer.MAX_VALUE, total);
            if (Wallet.countInInventory(buyer, currency) < needed) {
                return Text.literal("§c余额不足：需要 " + currency.format(total) + "。");
            }
            Wallet.removeFromInventory(buyer, currency, needed);
        }

        LISTINGS.remove(listingId);
        dirty = true;

        // Hand over the goods.
        ItemStack goods = listing.getStack().copy();
        if (!buyer.getInventory().insertStack(goods)) {
            buyerWallet.queueDelivery(goods);
        }
        buyer.currentScreenHandler.sendContentUpdates();

        // Pay the seller.
        ServerPlayerEntity seller = buyer.getServer() == null
                ? null
                : buyer.getServer().getPlayerManager().getPlayer(listing.getSellerUuid());
        if (seller != null) {
            Wallet.giveCurrency(seller, currency, (int) Math.min(Integer.MAX_VALUE, total));
            seller.sendMessage(Text.literal("§a[交易行] §f你上架的 §e"
                    + listing.getStack().getName().getString() + " §f已售出，收入 §6"
                    + currency.format(total) + "§f。"), false);
        } else {
            getWallet(listing.getSellerUuid()).add(currency, total);
        }

        buyer.sendMessage(Text.literal("§a[交易行] §f你购买了 §e"
                + listing.getStack().getName().getString() + " ×" + listing.getStack().getCount()
                + "§f，花费 §6" + currency.format(total) + "§f。"), false);
        broadcastSnapshot(buyer.getServer());
        return null;
    }

    /** Cancels a listing and returns the goods to its owner. */
    public static Text cancelListing(ServerPlayerEntity player, UUID listingId) {
        Listing listing = LISTINGS.get(listingId);
        if (listing == null) {
            return Text.literal("§c该物品已不存在。");
        }
        if (!listing.getSellerUuid().equals(player.getUuid())) {
            return Text.literal("§c你只能下架自己上架的物品。");
        }
        LISTINGS.remove(listingId);
        dirty = true;
        ItemStack goods = listing.getStack().copy();
        if (!player.getInventory().insertStack(goods)) {
            getWallet(player.getUuid()).queueDelivery(goods);
        }
        player.currentScreenHandler.sendContentUpdates();
        player.sendMessage(Text.literal("§a[交易行] §f已下架 §e"
                + goods.getName().getString() + "§f。"), false);
        broadcastSnapshot(player.getServer());
        return null;
    }

    /**
     * Moves currency from the player's inventory into their wallet.
     *
     * <p>Operations of {@link #WALLET_FEE_FREE_BELOW} units or more also cost
     * {@link #WALLET_FEE_GOLD} gold ingot(s), taken from the inventory.
     *
     * @return null on success, otherwise a player-facing error message.
     */
    public static Text deposit(ServerPlayerEntity player, Currency currency, long amount) {
        if (amount <= 0) {
            return Text.literal("§c数量必须大于 0。");
        }
        int wanted = (int) Math.min(Integer.MAX_VALUE, amount);
        boolean fee = walletFeeApplies(amount);

        // When depositing gold itself, the fee is paid out of the same stacks, so the
        // player needs amount + fee gold in total.
        int goldNeeded = currency == Currency.GOLD && fee ? WALLET_FEE_GOLD : 0;
        int carried = Wallet.countInInventory(player, currency);
        if (carried < wanted + goldNeeded) {
            return Text.literal("§c背包里的" + currency.getDisplayName() + "不足（有 "
                    + carried + "，需要 " + (wanted + goldNeeded) + "）。");
        }
        if (fee && goldNeeded == 0 && Wallet.countInInventory(player, Currency.GOLD) < WALLET_FEE_GOLD) {
            return Text.literal("§c手续费需要 " + WALLET_FEE_GOLD + " 个黄金（金锭）。");
        }

        // Take the fee first so the deposit amount itself stays exact.
        if (goldNeeded > 0) {
            // goldNeeded already validated as part of `carried`, but remove it explicitly.
            if (!Wallet.removeFromInventory(player, Currency.GOLD, WALLET_FEE_GOLD)) {
                return Text.literal("§c手续费需要 " + WALLET_FEE_GOLD + " 个黄金（金锭）。");
            }
        } else if (fee) {
            if (!Wallet.removeFromInventory(player, Currency.GOLD, WALLET_FEE_GOLD)) {
                return Text.literal("§c手续费需要 " + WALLET_FEE_GOLD + " 个黄金（金锭）。");
            }
        }

        if (!Wallet.removeFromInventory(player, currency, wanted)) {
            // Extremely unlikely (we just counted); refund the fee.
            if (fee) {
                Wallet.giveCurrency(player, Currency.GOLD, WALLET_FEE_GOLD);
            }
            return Text.literal("§c存款失败：背包已变化，请重试。");
        }

        getWallet(player.getUuid()).add(currency, wanted);
        dirty = true;
        broadcastSnapshot(player.getServer());
        player.sendMessage(Text.literal("§a[交易行] §f已存入 §6" + currency.format(wanted)
                + (fee ? "§f（手续费 " + WALLET_FEE_GOLD + " 黄金）" : "§f（免手续费）")), false);
        return null;
    }

    /**
     * Moves currency out of the wallet back into the player's inventory.
     * The same fee rule applies as for {@link #deposit}.
     *
     * @return null on success, otherwise a player-facing error message.
     */
    public static Text withdraw(ServerPlayerEntity player, Currency currency, long amount) {
        if (amount <= 0) {
            return Text.literal("§c数量必须大于 0。");
        }
        int wanted = (int) Math.min(Integer.MAX_VALUE, amount);
        Wallet wallet = getWallet(player.getUuid());
        if (!wallet.canAfford(currency, amount)) {
            return Text.literal("§c钱包余额不足（有 " + wallet.get(currency) + "）。");
        }
        boolean fee = walletFeeApplies(amount);
        if (fee && Wallet.countInInventory(player, Currency.GOLD) < WALLET_FEE_GOLD) {
            return Text.literal("§c手续费需要 " + WALLET_FEE_GOLD + " 个黄金（金锭）。");
        }

        if (fee) {
            Wallet.removeFromInventory(player, Currency.GOLD, WALLET_FEE_GOLD);
        }
        wallet.withdraw(currency, amount);

        // Hand the currency over in stacks; overflow goes to the ground with a note.
        Wallet.giveCurrency(player, currency, wanted);
        dirty = true;
        broadcastSnapshot(player.getServer());
        player.sendMessage(Text.literal("§a[交易行] §f已取出 §6" + currency.format(wanted)
                + (fee ? "§f（手续费 " + WALLET_FEE_GOLD + " 黄金）" : "§f（免手续费）")), false);
        return null;
    }

    /** Sends the whole market plus each receiver's wallet to everyone online. */
    public static void broadcastSnapshot(MinecraftServer srv) {
        if (srv == null) {
            return;
        }
        List<Listing> all = getAllListings();
        for (ServerPlayerEntity player : srv.getPlayerManager().getPlayerList()) {
            ModNetwork.sendMarketSnapshot(player, all, getWallet(player.getUuid()));
        }
    }

    // ------------------------------------------------------------------
    // Persistence
    // ------------------------------------------------------------------

    private static Path marketFile(MinecraftServer srv) {
        Path worldDir = srv.getSavePath(WorldSavePath.ROOT);
        Path dir = worldDir.resolve("tradehall");
        try {
            java.nio.file.Files.createDirectories(dir);
        } catch (Exception e) {
            TradeHall.LOGGER.error("[实时交易行] 无法创建数据目录", e);
        }
        return dir.resolve("market.dat");
    }

    /** @return true when the file was written, false when it could not be saved. */
    public static boolean save() {
        if (server == null) {
            return false;
        }
        try {
            NbtCompound root = new NbtCompound();

            NbtList listingList = new NbtList();
            for (Listing l : LISTINGS.values()) {
                listingList.add(l.toNbt());
            }
            root.put("listings", listingList);

            NbtCompound walletTag = new NbtCompound();
            for (Map.Entry<UUID, Wallet> e : WALLETS.entrySet()) {
                walletTag.put(e.getKey().toString(), e.getValue().toNbt());
            }
            root.put("wallets", walletTag);

            NbtIo.writeCompressed(root, marketFile(server).toFile());
            return true;
        } catch (Exception e) {
            TradeHall.LOGGER.error("[实时交易行] 保存失败", e);
            return false;
        }
    }

    public static void load() {
        if (server == null) {
            return;
        }
        try {
            Path file = marketFile(server);
            if (!java.nio.file.Files.exists(file)) {
                return;
            }
            NbtCompound root = NbtIo.readCompressed(file.toFile());

            NbtList listingList = root.getList("listings", NbtElement.COMPOUND_TYPE);
            for (int i = 0; i < listingList.size(); i++) {
                Listing l = Listing.fromNbt(listingList.getCompound(i));
                if (l != null) {
                    LISTINGS.put(l.getId(), l);
                }
            }

            NbtCompound walletTag = root.getCompound("wallets");
            for (String key : walletTag.getKeys()) {
                try {
                    UUID uuid = UUID.fromString(key);
                    Wallet w = new Wallet();
                    w.readNbt(walletTag.getCompound(key));
                    WALLETS.put(uuid, w);
                } catch (IllegalArgumentException ignored) {
                }
            }
        } catch (Exception e) {
            TradeHall.LOGGER.error("[实时交易行] 读取失败", e);
        }
    }
}