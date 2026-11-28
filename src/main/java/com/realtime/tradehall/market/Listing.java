package com.realtime.tradehall.market;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;

import java.util.UUID;

/**
 * A single row in the trade hall: one stack of goods, offered by one player,
 * priced in one currency.
 */
public class Listing {
    private final UUID id;
    private final UUID sellerUuid;
    private final String sellerName;
    /** Item id string plus the full stack NBT so that enchanted/named items survive. */
    private final ItemStack stack;
    private final Currency currency;
    private final long price;
    private final long createdAt;

    public Listing(UUID id, UUID sellerUuid, String sellerName, ItemStack stack, Currency currency, long price) {
        this.id = id;
        this.sellerUuid = sellerUuid;
        this.sellerName = sellerName;
        this.stack = stack.copy();
        this.stack.setCount(stack.getCount());
        this.currency = currency;
        this.price = price;
        this.createdAt = System.currentTimeMillis();
    }

    private Listing(UUID id, UUID sellerUuid, String sellerName, ItemStack stack,
                    Currency currency, long price, long createdAt) {
        this.id = id;
        this.sellerUuid = sellerUuid;
        this.sellerName = sellerName;
        this.stack = stack;
        this.currency = currency;
        this.price = price;
        this.createdAt = createdAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getSellerUuid() {
        return sellerUuid;
    }

    public String getSellerName() {
        return sellerName;
    }

    public ItemStack getStack() {
        return stack;
    }

    public Currency getCurrency() {
        return currency;
    }

    public long getPrice() {
        return price;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public long getTotalPrice() {
        return price * stack.getCount();
    }

    public NbtCompound toNbt() {
        NbtCompound nbt = new NbtCompound();
        nbt.putUuid("id", id);
        nbt.putUuid("seller", sellerUuid);
        nbt.putString("sellerName", sellerName);
        nbt.put("stack", stack.writeNbt(new NbtCompound()));
        nbt.putString("currency", currency.getId());
        nbt.putLong("price", price);
        nbt.putLong("createdAt", createdAt);
        return nbt;
    }

    public static Listing fromNbt(NbtCompound nbt) {
        try {
            UUID id = nbt.getUuid("id");
            UUID seller = nbt.getUuid("seller");
            String sellerName = nbt.getString("sellerName");
            ItemStack stack = ItemStack.fromNbt(nbt.getCompound("stack"));
            Currency currency = Currency.byId(nbt.getString("currency"));
            long price = nbt.getLong("price");
            long createdAt = nbt.getLong("createdAt");
            if (currency == null || stack.isEmpty() || price <= 0) {
                return null;
            }
            return new Listing(id, seller, sellerName, stack, currency, price, createdAt);
        } catch (Exception e) {
            return null;
        }
    }

    /** Compact representation used inside the market snapshot packet. */
    public NbtCompound toNetworkNbt() {
        NbtCompound nbt = new NbtCompound();
        nbt.putUuid("id", id);
        nbt.putUuid("seller", sellerUuid);
        nbt.putString("sellerName", sellerName);
        nbt.put("stack", stack.writeNbt(new NbtCompound()));
        nbt.putString("currency", currency.getId());
        nbt.putLong("price", price);
        nbt.putLong("createdAt", createdAt);
        return nbt;
    }

    public static Listing fromNetworkNbt(NbtCompound nbt) {
        return fromNbt(nbt);
    }

    public static NbtList listToNbt(Iterable<Listing> listings) {
        NbtList list = new NbtList();
        for (Listing l : listings) {
            list.add(l.toNetworkNbt());
        }
        return list;
    }

    public static void readList(NbtList list, java.util.List<Listing> out) {
        for (int i = 0; i < list.size(); i++) {
            NbtElement el = list.get(i);
            if (el instanceof NbtCompound c) {
                Listing l = fromNetworkNbt(c);
                if (l != null) {
                    out.add(l);
                }
            }
        }
    }
}