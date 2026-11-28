package com.realtime.tradehall.market;

import com.realtime.tradehall.item.CreditItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;

import java.util.Arrays;
import java.util.List;

/**
 * The five built-in currencies. There is deliberately NO exchange rate between
 * them: a listing is priced in exactly one currency, and every currency is also
 * a tradeable good.
 *
 * <p>信用点 is a dedicated mod item ({@link CreditItem}) that renders with an
 * enchantment glint; the other four are plain vanilla items.
 */
public enum Currency {
    CREDIT("credit", "信用点", null, 0xFFFFD700),
    EMERALD("emerald", "绿宝石", Items.EMERALD, 0xFF17DD62),
    NETHERITE("netherite", "下界合金锭", Items.NETHERITE_INGOT, 0xFF6E6E6E),
    DIAMOND("diamond", "钻石", Items.DIAMOND, 0xFF4AEDD9),
    GOLD("gold", "黄金", Items.GOLD_INGOT, 0xFFFFC800);

    private final String id;
    private final String displayName;
    /** Fixed vanilla icon; null for 信用点, whose icon is the mod item. */
    private final Item vanillaIcon;
    private final int color;

    Currency(String id, String displayName, Item vanillaIcon, int color) {
        this.id = id;
        this.displayName = displayName;
        this.vanillaIcon = vanillaIcon;
        this.color = color;
    }

    public String getId() {
        return id;
    }

    public String getDisplayName() {
        return displayName;
    }

    public int getColor() {
        return color;
    }

    /** The item representing one unit of this currency. */
    public Item getIcon() {
        if (vanillaIcon != null) {
            return vanillaIcon;
        }
        // 信用点: the mod item. Falls back defensively if registration failed.
        return CreditItem.INSTANCE != null ? CreditItem.INSTANCE : Items.GOLD_NUGGET;
    }

    public ItemStack createIconStack() {
        return new ItemStack(getIcon());
    }

    /** e.g. {@code "1200 信用点"}. */
    public String format(long amount) {
        return amount + " " + displayName;
    }

    public static final List<Currency> ALL = Arrays.asList(values());

    public static Currency byId(String id) {
        for (Currency c : ALL) {
            if (c.id.equals(id)) {
                return c;
            }
        }
        return null;
    }

    /** Resolves the currency represented by an item, or null. */
    public static Currency byItem(Item item) {
        if (item == null) {
            return null;
        }
        for (Currency c : ALL) {
            if (c.getIcon() == item) {
                return c;
            }
        }
        return null;
    }

    public static ItemStack stackFromId(String itemId, int count) {
        Identifier ident = Identifier.tryParse(itemId);
        if (ident == null || !Registries.ITEM.containsId(ident)) {
            return ItemStack.EMPTY;
        }
        return new ItemStack(Registries.ITEM.get(ident), Math.max(1, count));
    }
}