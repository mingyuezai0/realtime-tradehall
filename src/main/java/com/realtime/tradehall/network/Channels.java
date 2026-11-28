package com.realtime.tradehall.network;

import com.realtime.tradehall.TradeHall;
import net.minecraft.util.Identifier;

/** Channel ids for the packets this mod uses. */
public final class Channels {
    public static final Identifier SNAPSHOT = new Identifier(TradeHall.MOD_ID, "market_snapshot");
    public static final Identifier LIST_ITEM = new Identifier(TradeHall.MOD_ID, "list_item");
    public static final Identifier LISTING_ACTION = new Identifier(TradeHall.MOD_ID, "listing_action");
    /** Deposit into / withdraw from the wallet. */
    public static final Identifier WALLET_ACTION = new Identifier(TradeHall.MOD_ID, "wallet_action");

    private Channels() {
    }
}