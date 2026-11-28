package com.realtime.tradehall.market;

import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.MinecraftServer;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Per-player wallet. Holds the five currencies, plus a delivery queue for goods
 * that could not be placed directly into the inventory (e.g. inventory full).
 */
public class Wallet {
    private final long[] balances = new long[Currency.ALL.size()];
    private final List<ItemStack> deliveries = new ArrayList<>();

    public long get(Currency currency) {
        return balances[currency.ordinal()];
    }

    public void set(Currency currency, long amount) {
        balances[currency.ordinal()] = Math.max(0, amount);
    }

    public void add(Currency currency, long amount) {
        balances[currency.ordinal()] = Math.max(0, balances[currency.ordinal()] + amount);
    }

    public boolean canAfford(Currency currency, long amount) {
        return balances[currency.ordinal()] >= amount;
    }

    /** Attempts to withdraw; returns false and changes nothing when too poor. */
    public boolean withdraw(Currency currency, long amount) {
        if (!canAfford(currency, amount)) {
            return false;
        }
        balances[currency.ordinal()] -= amount;
        return true;
    }

    public List<ItemStack> getDeliveries() {
        return deliveries;
    }

    /** Queues goods for hand-over to the player on their next tick. */
    public void queueDelivery(ItemStack stack) {
        if (stack != null && !stack.isEmpty()) {
            deliveries.add(stack.copy());
        }
    }

    /**
     * Counts how many items of the given currency the player physically carries.
     * Used when the player pays with inventory items rather than wallet balance.
     */
    public static int countInInventory(net.minecraft.server.network.ServerPlayerEntity player, Currency currency) {
        int total = 0;
        var inv = player.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (!s.isEmpty() && s.getItem() == currency.getIcon()) {
                total += s.getCount();
            }
        }
        return total;
    }

    public static boolean removeFromInventory(net.minecraft.server.network.ServerPlayerEntity player,
                                              Currency currency, int amount) {
        if (countInInventory(player, currency) < amount) {
            return false;
        }
        int remaining = amount;
        var inv = player.getInventory();
        for (int i = 0; i < inv.size() && remaining > 0; i++) {
            ItemStack s = inv.getStack(i);
            if (!s.isEmpty() && s.getItem() == currency.getIcon()) {
                int take = Math.min(remaining, s.getCount());
                s.decrement(take);
                remaining -= take;
                if (s.isEmpty()) {
                    inv.setStack(i, ItemStack.EMPTY);
                }
            }
        }
        player.currentScreenHandler.sendContentUpdates();
        return true;
    }

    /** Credits a currency straight into the player's inventory, dropping overflow. */
    public static void giveCurrency(net.minecraft.server.network.ServerPlayerEntity player,
                                    Currency currency, int amount) {
        int remaining = amount;
        while (remaining > 0) {
            int chunk = Math.min(remaining, currency.getIcon().getMaxCount());
            ItemStack stack = new ItemStack(currency.getIcon(), chunk);
            if (!player.getInventory().insertStack(stack)) {
                player.dropItem(stack, false);
            }
            remaining -= chunk;
        }
        player.currentScreenHandler.sendContentUpdates();
    }

    /** Pushes queued deliveries into the player's inventory, dropping what will not fit. */
    public void flushDeliveries(net.minecraft.server.network.ServerPlayerEntity player, MinecraftServer server) {
        if (deliveries.isEmpty()) {
            return;
        }
        for (ItemStack stack : new ArrayList<>(deliveries)) {
            if (!player.getInventory().insertStack(stack)) {
                player.dropItem(stack, false);
            }
        }
        deliveries.clear();
        player.currentScreenHandler.sendContentUpdates();
        player.sendMessage(Text.literal("§a[交易行] §f你购买的物品已送达。"), false);
    }

    public static ItemStack placeholder() {
        return new ItemStack(Items.AIR);
    }

    /** Serialises the wallet so balances survive a restart. */
    public net.minecraft.nbt.NbtCompound toNbt() {
        net.minecraft.nbt.NbtCompound nbt = new net.minecraft.nbt.NbtCompound();
        for (Currency c : Currency.ALL) {
            nbt.putLong(c.getId(), get(c));
        }
        net.minecraft.nbt.NbtList list = new net.minecraft.nbt.NbtList();
        for (ItemStack s : deliveries) {
            list.add(s.writeNbt(new net.minecraft.nbt.NbtCompound()));
        }
        nbt.put("deliveries", list);
        return nbt;
    }

    public void readNbt(net.minecraft.nbt.NbtCompound nbt) {
        for (Currency c : Currency.ALL) {
            if (nbt.contains(c.getId())) {
                set(c, nbt.getLong(c.getId()));
            }
        }
        deliveries.clear();
        net.minecraft.nbt.NbtList list = nbt.getList("deliveries", 10);
        for (int i = 0; i < list.size(); i++) {
            ItemStack s = ItemStack.fromNbt(list.getCompound(i));
            if (!s.isEmpty()) {
                deliveries.add(s);
            }
        }
    }

    public static String describe(UUID uuid) {
        return uuid == null ? "?" : uuid.toString();
    }
}