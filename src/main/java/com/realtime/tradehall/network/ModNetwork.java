package com.realtime.tradehall.network;

import com.realtime.tradehall.TradeHall;
import com.realtime.tradehall.market.Currency;
import com.realtime.tradehall.market.Listing;
import com.realtime.tradehall.market.MarketManager;
import com.realtime.tradehall.market.Wallet;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

import java.util.List;
import java.util.UUID;

/**
 * Server side of the wire protocol. Uses the plain {@link net.minecraft.util.Identifier}
 * channel API that Fabric provides on 1.20.1.
 */
public final class ModNetwork {

    private ModNetwork() {
    }

    public static void registerServerReceivers() {
        // ---- wallet deposit / withdraw ----
        ServerPlayNetworking.registerGlobalReceiver(Channels.WALLET_ACTION,
                (server, player, handler, buf, responseSender) -> {
                    int action = buf.readVarInt();   // 0 = deposit, 1 = withdraw
                    String currencyId = buf.readString(32);
                    long amount = buf.readLong();
                    server.execute(() -> {
                        Currency currency = Currency.byId(currencyId);
                        if (currency == null) {
                            player.sendMessage(Text.literal("§c无效的货币类型。"), false);
                            return;
                        }
                        Text error = action == 0
                                ? MarketManager.deposit(player, currency, amount)
                                : MarketManager.withdraw(player, currency, amount);
                        if (error != null) {
                            player.sendMessage(error, false);
                        }
                    });
                });

        // ---- list an item ----
        ServerPlayNetworking.registerGlobalReceiver(Channels.LIST_ITEM,
                (server, player, handler, buf, responseSender) -> {
                    int slot = buf.readVarInt();
                    int count = buf.readVarInt();
                    // Item id of the stack the client believes it is selling; the server
                    // re-checks it against the real slot content (see handleList).
                    String itemId = buf.readString(128);
                    String currencyId = buf.readString(32);
                    long price = buf.readLong();
                    // Networking callbacks run off-thread; hop back onto the server thread.
                    server.execute(() -> handleList(player, slot, count, itemId, currencyId, price));
                });

        // ---- buy / cancel ----
        ServerPlayNetworking.registerGlobalReceiver(Channels.LISTING_ACTION,
                (server, player, handler, buf, responseSender) -> {
                    UUID id = buf.readUuid();
                    int action = buf.readVarInt();
                    server.execute(() -> {
                        Text error = action == 0
                                ? MarketManager.buyListing(player, id)
                                : MarketManager.cancelListing(player, id);
                        if (error != null) {
                            player.sendMessage(error, false);
                        }
                    });
                });
    }

    private static void handleList(ServerPlayerEntity player, int slot, int count, String expectedItemId,
                                   String currencyId, long price) {
        Currency currency = Currency.byId(currencyId);
        if (currency == null) {
            player.sendMessage(Text.literal("§c无效的货币类型。"), false);
            return;
        }
        if (price <= 0) {
            player.sendMessage(Text.literal("§c价格必须大于 0。"), false);
            return;
        }
        if (price > MarketManager.MAX_PRICE) {
            player.sendMessage(Text.literal("§c价格过高，请设置为 " + MarketManager.MAX_PRICE + " 以内。"), false);
            return;
        }
        if (count <= 0) {
            player.sendMessage(Text.literal("§c至少上架 1 个物品。"), false);
            return;
        }
        // Only the 36 main inventory slots are ever shown by the sell screen; armour and
        // off-hand slots must not be reachable through the wire protocol.
        if (slot < 0 || slot >= PlayerInventory.MAIN_SIZE) {
            player.sendMessage(Text.literal("§c无效的物品栏位置。"), false);
            return;
        }

        ItemStack stack = player.getInventory().getStack(slot);
        if (stack.isEmpty()) {
            player.sendMessage(Text.literal("§c该位置没有物品。"), false);
            return;
        }
        // The client's view of the slot may be stale (item moved/consumed in flight), and a
        // modified client may simply lie. Only accept the packet when the slot still holds
        // exactly the item the player was shown, so we never take a different item than the
        // one that was picked.
        Identifier expected = Identifier.tryParse(expectedItemId);
        if (expected == null || !expected.equals(Registries.ITEM.getId(stack.getItem()))) {
            player.sendMessage(Text.literal("§c物品栏已变化，请重新选择要上架的物品。"), false);
            return;
        }
        int actual = Math.min(count, stack.getCount());
        if (actual <= 0) {
            player.sendMessage(Text.literal("§c该位置没有足够的物品。"), false);
            return;
        }
        if (MarketManager.countListingsOf(player.getUuid()) >= MarketManager.MAX_LISTINGS_PER_PLAYER) {
            player.sendMessage(Text.literal("§c你的上架数量已达上限（"
                    + MarketManager.MAX_LISTINGS_PER_PLAYER + " 个）。"), false);
            return;
        }

        ItemStack offered = stack.copy();
        offered.setCount(actual);

        // Take the goods out of the inventory, then register the listing.
        stack.decrement(actual);
        if (stack.isEmpty()) {
            player.getInventory().setStack(slot, ItemStack.EMPTY);
        }

        Text error = MarketManager.createListing(player, offered, currency, price);
        if (error != null) {
            if (!player.getInventory().insertStack(offered)) {
                player.dropItem(offered, false);
            }
            player.sendMessage(error, false);
            return;
        }

        player.currentScreenHandler.sendContentUpdates();
        player.sendMessage(Text.literal("§a[交易行] §f上架成功：§e"
                + offered.getName().getString() + " ×" + actual
                + "§f，单价 §6" + currency.format(price) + "§f。"), false);
    }

    /** Pushes the market state plus the receiver's balances. */
    public static void sendMarketSnapshot(ServerPlayerEntity player, List<Listing> listings, Wallet wallet) {
        if (!ServerPlayNetworking.canSend(player, Channels.SNAPSHOT)) {
            return;
        }
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeVarInt(listings.size());
        for (Listing l : listings) {
            buf.writeNbt(l.toNetworkNbt());
        }
        buf.writeVarInt(Currency.ALL.size());
        for (Currency c : Currency.ALL) {
            buf.writeLong(wallet.get(c));
        }
        buf.writeVarInt(MarketManager.countListingsOf(player.getUuid()));
        buf.writeVarInt(MarketManager.MAX_LISTINGS_PER_PLAYER);
        ServerPlayNetworking.send(player, Channels.SNAPSHOT, buf);
    }

    public static void logError(String message, Throwable t) {
        TradeHall.LOGGER.error(message, t);
    }
}