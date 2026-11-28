package com.realtime.tradehall;

import com.realtime.tradehall.command.TradeHallCommand;
import com.realtime.tradehall.item.CreditItem;
import com.realtime.tradehall.market.MarketManager;
import com.realtime.tradehall.network.ModNetwork;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 实时交易行 (Real-Time Trade Hall) — server entrypoint.
 *
 * <p>The market is authoritative on the server: every listing lives in
 * {@link MarketManager}, and clients only ever see snapshots the server pushes.
 */
public class TradeHall implements ModInitializer {
    public static final String MOD_ID = "tradehall";
    public static final Logger LOGGER = LoggerFactory.getLogger("RealTimeTradeHall");

    @Override
    public void onInitialize() {
        LOGGER.info("[实时交易行] 正在初始化服务端...");

        // 信用点 is our own item; register it before anything can reference it.
        CreditItem.register();
        ModNetwork.registerServerReceivers();

        ServerLifecycleEvents.SERVER_STARTING.register(MarketManager::onServerStarting);
        ServerLifecycleEvents.SERVER_STOPPING.register(MarketManager::onServerStopping);

        // Refresh market snapshots on a fixed cadence, so the hall really is real-time
        // without the client polling for anything.
        ServerTickEvents.END_SERVER_TICK.register(MarketManager::onServerTick);

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                MarketManager.onPlayerJoin(handler.getPlayer()));

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                TradeHallCommand.register(dispatcher));

        LOGGER.info("[实时交易行] 服务端初始化完成。");
    }
}