package com.realtime.tradehall.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.realtime.tradehall.market.Currency;
import com.realtime.tradehall.market.Listing;
import com.realtime.tradehall.market.MarketManager;
import com.realtime.tradehall.market.Wallet;
import net.minecraft.item.ItemStack;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;

import java.util.List;

/**
 * Command surface for the trade hall.
 *
 * <p>The H-key GUI is the primary interface, but every action is also reachable
 * from the command line — handy for server operators, for scripting, and for
 * testing without a mouse.
 */
public final class TradeHallCommand {

    private TradeHallCommand() {
    }

    public static void register(CommandDispatcher<ServerCommandSource> dispatcher) {
        dispatcher.register(CommandManager.literal("tradehall")
                .then(CommandManager.literal("balance")
                        .executes(ctx -> balance(ctx.getSource())))
                .then(CommandManager.literal("listings")
                        .executes(ctx -> listings(ctx.getSource())))
                .then(CommandManager.literal("sell")
                        .then(CommandManager.argument("currency", StringArgumentType.word())
                                .suggests((ctx, b) -> {
                                    for (Currency c : Currency.ALL) {
                                        b.suggest(c.getId());
                                    }
                                    return b.buildFuture();
                                })
                                .then(CommandManager.argument("price", LongArgumentType.longArg(1, MarketManager.MAX_PRICE))
                                        .executes(ctx -> sell(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "currency"),
                                                LongArgumentType.getLong(ctx, "price"))))))
                .then(CommandManager.literal("cancel")
                        .then(CommandManager.argument("index", LongArgumentType.longArg(1, 1000))
                                .executes(ctx -> cancel(ctx.getSource(),
                                        (int) LongArgumentType.getLong(ctx, "index")))))
                .then(CommandManager.literal("buy")
                        .then(CommandManager.argument("index", LongArgumentType.longArg(1, 1000))
                                .executes(ctx -> buy(ctx.getSource(),
                                        (int) LongArgumentType.getLong(ctx, "index")))))
                .then(CommandManager.literal("give")
                        .requires(source -> source.hasPermissionLevel(2))
                        .then(CommandManager.argument("currency", StringArgumentType.word())
                                .suggests((ctx, b) -> {
                                    for (Currency c : Currency.ALL) {
                                        b.suggest(c.getId());
                                    }
                                    return b.buildFuture();
                                })
                                .then(CommandManager.argument("amount", LongArgumentType.longArg(1, 1_000_000))
                                        .executes(ctx -> give(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "currency"),
                                                LongArgumentType.getLong(ctx, "amount"))))))
                .then(CommandManager.literal("reload")
                        .requires(source -> source.hasPermissionLevel(2))
                        .executes(ctx -> {
                            MarketManager.load();
                            ctx.getSource().sendFeedback(() -> Text.literal("§a交易行数据已重新载入。"), false);
                            return 1;
                        })));
    }

    // ------------------------------------------------------------------

    private static int balance(ServerCommandSource source) {
        ServerPlayerEntity player = source.getPlayer();
        if (player == null) {
            return 0;
        }
        Wallet w = MarketManager.getWallet(player.getUuid());
        StringBuilder sb = new StringBuilder("余额:");
        for (Currency c : Currency.ALL) {
            sb.append(' ').append(c.getId()).append('=').append(w.get(c));
        }
        String msg = sb.toString();
        source.sendFeedback(() -> Text.literal(msg), false);
        return 1;
    }

    private static int listings(ServerCommandSource source) {
        List<Listing> all = MarketManager.getAllListings();
        source.sendFeedback(() -> Text.literal("交易行共 " + all.size() + " 条挂单:"), false);
        int i = 1;
        for (Listing l : all) {
            int idx = i++;
            String line = idx + ". " + l.getStack().getName().getString()
                    + " x" + l.getStack().getCount()
                    + " | " + l.getCurrency().format(l.getPrice()) + " 单价"
                    + " | 总价 " + l.getCurrency().format(l.getTotalPrice())
                    + " | 卖家 " + l.getSellerName()
                    + " | id=" + l.getId();
            source.sendFeedback(() -> Text.literal(line), false);
        }
        return all.size();
    }

    /** Lists the item currently held in the main hand. */
    private static int sell(ServerCommandSource source, String currencyId, long price) {
        ServerPlayerEntity player = source.getPlayer();
        if (player == null) {
            return 0;
        }
        Currency currency = Currency.byId(currencyId);
        if (currency == null) {
            source.sendError(Text.literal("未知货币: " + currencyId));
            return 0;
        }
        ItemStack held = player.getMainHandStack();
        if (held.isEmpty()) {
            source.sendError(Text.literal("手上没有物品。"));
            return 0;
        }
        ItemStack offered = held.copy();
        held.setCount(0);
        player.getInventory().setStack(player.getInventory().selectedSlot, ItemStack.EMPTY);
        Text error = MarketManager.createListing(player, offered, currency, price);
        if (error != null) {
            // insertStack only puts back what fits and leaves the rest in `offered`; drop that
            // remainder instead of silently voiding it.
            if (!player.getInventory().insertStack(offered)) {
                player.dropItem(offered, false);
            }
            source.sendError(error);
            return 0;
        }
        source.sendFeedback(() -> Text.literal("已上架 " + offered.getName().getString()
                + " x" + offered.getCount() + "，单价 " + currency.format(price)), false);
        return 1;
    }

    /** Cancels one of your own listings by its 1-based index in /tradehall listings. */
    private static int cancel(ServerCommandSource source, int index) {
        ServerPlayerEntity player = source.getPlayer();
        if (player == null) {
            return 0;
        }
        Listing target = nthOwnListing(player, index);
        if (target == null) {
            source.sendError(Text.literal("找不到第 " + index + " 条你自己的挂单。"));
            return 0;
        }
        Text error = MarketManager.cancelListing(player, target.getId());
        if (error != null) {
            source.sendError(error);
            return 0;
        }
        return 1;
    }

    /** Buys the listing at the given 1-based index of the global listing order. */
    private static int buy(ServerCommandSource source, int index) {
        ServerPlayerEntity player = source.getPlayer();
        if (player == null) {
            return 0;
        }
        List<Listing> all = MarketManager.getAllListings();
        if (index < 1 || index > all.size()) {
            source.sendError(Text.literal("没有第 " + index + " 条挂单。"));
            return 0;
        }
        Listing target = all.get(index - 1);
        Text error = MarketManager.buyListing(player, target.getId());
        if (error != null) {
            source.sendError(error);
            return 0;
        }
        return 1;
    }

    private static Listing nthOwnListing(ServerPlayerEntity player, int index) {
        int n = 1;
        for (Listing l : MarketManager.getAllListings()) {
            if (l.getSellerUuid().equals(player.getUuid())) {
                if (n == index) {
                    return l;
                }
                n++;
            }
        }
        return null;
    }

    private static int give(ServerCommandSource source, String currencyId, long amount) {
        ServerPlayerEntity player = source.getPlayer();
        if (player == null) {
            return 0;
        }
        Currency currency = Currency.byId(currencyId);
        if (currency == null) {
            source.sendError(Text.literal("未知货币: " + currencyId));
            return 0;
        }
        int n = (int) Math.min(Integer.MAX_VALUE, amount);
        Wallet.giveCurrency(player, currency, n);
        source.sendFeedback(() -> Text.literal("已发放 " + n + " 个 " + currency.getDisplayName()), false);
        return 1;
    }
}