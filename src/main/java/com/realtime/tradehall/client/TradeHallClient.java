package com.realtime.tradehall.client;

import com.realtime.tradehall.market.Listing;
import com.realtime.tradehall.network.Channels;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.PacketByteBuf;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * Client entrypoint: registers the H keybind and keeps {@link ClientMarket} in
 * sync with the server's snapshots.
 */
public class TradeHallClient implements ClientModInitializer {

    private static KeyBinding openKey;

    @Override
    public void onInitializeClient() {
        openKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.tradehall.open",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_H,
                "category.tradehall"));

        ClientPlayNetworking.registerGlobalReceiver(Channels.SNAPSHOT,
                (client, handler, buf, responseSender) -> {
                    // Copy the bytes now (the buffer is reused), then decode on the
                    // client thread so ItemStack/registry access stays thread-safe.
                    PacketByteBuf copy = PacketByteBufs.create();
                    copy.writeBytes(buf);
                    client.execute(() -> applySnapshot(copy));
                });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (openKey.wasPressed()) {
                if (client.player == null) {
                    continue;
                }
                if (client.currentScreen == null) {
                    client.setScreen(new TradeHallScreen(null));
                }
            }
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> ClientMarket.clear());
    }

    public static KeyBinding getOpenKey() {
        return openKey;
    }

    /** Decodes a snapshot buffer. Must run on the client thread. */
    private static void applySnapshot(PacketByteBuf buf) {
        int size = buf.readVarInt();
        List<Listing> listings = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            NbtCompound nbt = buf.readNbt();
            if (nbt != null) {
                Listing l = Listing.fromNetworkNbt(nbt);
                if (l != null) {
                    listings.add(l);
                }
            }
        }
        int currencies = buf.readVarInt();
        long[] balances = new long[currencies];
        for (int i = 0; i < currencies; i++) {
            balances[i] = buf.readLong();
        }
        int own = buf.readVarInt();
        int max = buf.readVarInt();
        ClientMarket.update(listings, balances, own, max);
    }
}