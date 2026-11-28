package com.realtime.tradehall.item;

import com.realtime.tradehall.TradeHall;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroups;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;

/**
 * 信用点 — a dedicated item that represents the "credit" currency.
 *
 * <p>It is deliberately inert: no recipe, no crafting use, no gameplay logic.
 * Its only job is to be traded (in the trade hall, or by hand between players).
 * It always renders with the vanilla enchantment glint so it reads as a
 * "currency token" rather than a plain item, and it stacks up to 64.
 *
 * <p>It is listed in the creative inventory's Ingredients tab so it can be
 * obtained in creative mode once the mod has loaded.
 */
public class CreditItem extends Item {

    public static final String ID = "credit";

    public static CreditItem INSTANCE;

    public CreditItem(Settings settings) {
        super(settings);
    }

    /** Always glint, like an enchanted item — that is the currency's look. */
    @Override
    public boolean hasGlint(ItemStack stack) {
        return true;
    }

    /** Registered lazily from the common initializer. */
    public static void register() {
        if (INSTANCE != null) {
            return;
        }
        INSTANCE = new CreditItem(new Item.Settings().maxCount(64));
        Registry.register(Registries.ITEM, new Identifier(TradeHall.MOD_ID, ID), INSTANCE);

        // Make it reachable in creative mode: append to the Ingredients tab.
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.INGREDIENTS)
                .register(entries -> entries.add(INSTANCE));
    }
}