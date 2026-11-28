package com.realtime.tradehall.client;

import com.realtime.tradehall.market.Currency;
import com.realtime.tradehall.market.MarketManager;
import com.realtime.tradehall.network.Channels;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;

/**
 * Pick one of your own items, choose how many, choose the currency and the price.
 */
public class SellItemScreen extends Screen {

    private static final int PANEL_W = 292;
    private static final int PANEL_H = 234;

    /*
     * Vertical layout, all offsets relative to panelY. Laid out top to bottom so the
     * rows can never collide:
     *   TITLE_H            14..32   title + hint
     *   GRID_Y             28..85   3 main-inventory rows (19px pitch)
     *   HOTBAR_Y           90..108  hotbar
     *   CURRENCY_TOP      116..136  currency picker (20px icons)
     *   PRICE_TOP         142..162  unit price + total
     *   AMOUNT_TOP        168..184  amount controls
     *   BUTTON_TOP        196..232  status line + buttons
     */
    private static final int TITLE_H = 18;
    private static final int GRID_Y = 28;
    private static final int HOTBAR_Y = 90;
    private static final int CURRENCY_TOP = 116;
    private static final int PRICE_TOP = 142;
    private static final int AMOUNT_TOP = 168;
    private static final int BUTTON_TOP = 192;

    /** Slot pitch: 18px slot + 1px gap. */
    private static final int PITCH = 19;

    /** Currency picker pitch: 20px icon + 1px gap. */
    private static final int CURRENCY_PITCH = 21;

    private final Screen parent;

    private int panelX;
    private int panelY;
    private int gridX;
    private int gridY;

    private int selectedSlot = -1;
    private int amount = 1;
    private Currency currency = Currency.CREDIT;

    private TextFieldWidget priceField;
    /** Kept as text so a re-{@code init()} (window resize, GUI scale change) keeps the price. */
    private String priceText = "1";
    private long price = 0;
    private String error = null;

    public SellItemScreen(Screen parent) {
        super(Text.literal("上架物品"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        this.panelX = (this.width - PANEL_W) / 2;
        // Clamp to the screen: with GUI scale 2 on a 480px-tall window the usable GUI
        // height is only 240, so the panel must never hang past the bottom edge.
        this.panelY = Math.max(2, Math.min((this.height - PANEL_H) / 2, this.height - PANEL_H - 2));
        this.gridX = panelX + 8;
        this.gridY = panelY + GRID_Y;

        int priceY = panelY + PRICE_TOP;
        this.priceField = new TextFieldWidget(this.textRenderer,
                panelX + 84, priceY + 2, 68, 14, Text.literal("单价"));
        this.priceField.setMaxLength(9);
        // Restore whatever the player had typed; re-initialising used to silently reset the
        // price to 1 (a resize or F11 while this screen is open could sell items for 1 each).
        this.priceField.setText(this.priceText);
        this.priceField.setChangedListener(text -> {
            this.priceText = text;
            this.price = parseLong(text);
            this.error = null;
        });
        this.addDrawableChild(this.priceField);
        this.priceText = this.priceField.getText();
        this.price = parseLong(this.priceText);
    }

    private static long parseLong(String text) {
        try {
            return Math.max(0, Long.parseLong(text.trim()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private ItemStack stackAt(int index) {
        if (client == null || client.player == null) {
            return ItemStack.EMPTY;
        }
        PlayerInventory inv = client.player.getInventory();
        if (index < 0 || index >= inv.size()) {
            return ItemStack.EMPTY;
        }
        return inv.getStack(index);
    }

    private int selectedCount() {
        if (selectedSlot < 0) {
            return 0;
        }
        return stackAt(selectedSlot).getCount();
    }

    // ------------------------------------------------------------------
    // render
    // ------------------------------------------------------------------

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        this.renderBackground(ctx);
        VanillaUi.panel(ctx, panelX, panelY, PANEL_W, PANEL_H);

        ctx.drawText(this.textRenderer, "上架物品", panelX + 8, panelY + 5, 0xFF404040, false);
        ctx.drawText(this.textRenderer, "§8点击下方物品栏选择要出售的物品",
                panelX + 60, panelY + 5, 0xFF808080, false);

        drawGrid(ctx, mouseX, mouseY);
        drawCurrency(ctx, mouseX, mouseY);
        drawPrice(ctx);
        drawAmount(ctx, mouseX, mouseY);
        drawButtons(ctx, mouseX, mouseY);

        super.render(ctx, mouseX, mouseY, delta);
    }

    private void drawGrid(DrawContext ctx, int mouseX, int mouseY) {
        // 3 main rows
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                int index = 9 + row * 9 + col;
                drawInvSlot(ctx, index, gridX + col * PITCH, gridY + row * PITCH, mouseX, mouseY);
            }
        }
        // hotbar, below the main rows (HOTBAR_Y leaves a clean gap)
        for (int col = 0; col < 9; col++) {
            drawInvSlot(ctx, col, gridX + col * PITCH, panelY + HOTBAR_Y, mouseX, mouseY);
        }
    }

    private void drawInvSlot(DrawContext ctx, int index, int x, int y, int mouseX, int mouseY) {
        VanillaUi.slot(ctx, x, y, 18);
        ItemStack stack = stackAt(index);
        if (!stack.isEmpty()) {
            ctx.drawItem(stack, x + 1, y + 1);
            ctx.drawItemInSlot(this.textRenderer, stack, x + 1, y + 1);
        }
        if (selectedSlot == index) {
            ctx.fill(x, y, x + 18, y + 18, 0x66FFE97A);
            ctx.fill(x, y, x + 18, y + 1, 0xFFFFFF80);
            ctx.fill(x, y + 17, x + 18, y + 18, 0xFFFFFF80);
            ctx.fill(x, y, x + 1, y + 18, 0xFFFFFF80);
            ctx.fill(x + 17, y, x + 18, y + 18, 0xFFFFFF80);
        } else if (VanillaUi.inside(mouseX, mouseY, x, y, 18, 18) && !stack.isEmpty()) {
            ctx.fill(x, y, x + 18, y + 18, 0x35FFFFFF);
        }
    }

    /**
     * The currency of the item currently being sold, if it is itself a currency.
     * Such an item may not be priced in itself.
     */
    private Currency blockedCurrency() {
        if (selectedSlot < 0) {
            return null;
        }
        ItemStack stack = stackAt(selectedSlot);
        if (stack.isEmpty()) {
            return null;
        }
        return Currency.byItem(stack.getItem());
    }

    private void drawCurrency(DrawContext ctx, int mouseX, int mouseY) {
        int y = panelY + CURRENCY_TOP;
        ctx.drawText(this.textRenderer, "计价货币", panelX + 8, y - 1, 0xFF404040, false);

        Currency blocked = blockedCurrency();
        int x = panelX + 62;
        for (Currency c : Currency.ALL) {
            boolean isBlocked = c == blocked;
            boolean active = currency == c;
            boolean hovered = !isBlocked && VanillaUi.inside(mouseX, mouseY, x, y - 3, 20, 20);
            VanillaUi.slot(ctx, x, y - 3, 20);

            if (isBlocked) {
                // Selling this very currency: it cannot price itself.
                ctx.fill(x, y - 3, x + 20, y + 17, 0x90A0A0A0);
            } else if (active) {
                ctx.fill(x, y - 3, x + 20, y + 17, 0x7060FF60);
                ctx.fill(x, y - 3, x + 20, y - 2, 0xFFB0FFB0);
            } else if (hovered) {
                ctx.fill(x, y - 3, x + 20, y + 17, 0x30FFFFFF);
            }
            ctx.drawItem(c.createIconStack(), x + 2, y - 1);
            if (isBlocked) {
                // red slash, vanilla "unavailable" feel
                ctx.fill(x + 2, y + 7, x + 18, y + 8, 0xFFFF3030);
            }
            x += CURRENCY_PITCH;
        }

        // Keep the hint inside the panel: five 20px icons start at panelX+62 with a
        // 21px pitch, leaving ~104px before the right content margin. The long
        // "出售下界合金锭需用其他货币结算" wording used to spill past the panel edge,
        // so the red hint is kept short and trimmed to the space that is really left.
        int noteX = x + 2;
        int noteW = panelX + PANEL_W - 8 - noteX;
        if (noteW >= 24) {
            if (blocked != null) {
                String hint = VanillaUi.trim(this.textRenderer, "需用其他货币结算", noteW);
                ctx.drawText(this.textRenderer, hint, noteX, y + 1, 0xFFFF5555, false);
            } else {
                String name = VanillaUi.trim(this.textRenderer, currency.getDisplayName(), noteW);
                ctx.drawText(this.textRenderer, name, noteX, y + 1, 0xFF707070, false);
            }
        }
    }

    private void drawPrice(DrawContext ctx) {
        int y = panelY + PRICE_TOP;
        ctx.drawText(this.textRenderer, "单价", panelX + 8, y + 4, 0xFF404040, false);

        VanillaUi.slot(ctx, panelX + 40, y + 1, 20);
        ctx.drawItem(currency.createIconStack(), panelX + 41, y + 2);

        // Frame around the 68x14 price box. This used to be slot(..., 72), which drew a 72x72
        // square that covered the amount row and part of the button row.
        VanillaUi.slot(ctx, panelX + 82, y + 1, 72, 18);
        // The widget is a child of the screen and is drawn by super.render(); drawing it here
        // as well painted the price twice every frame.

        long total = price * Math.max(1, amount);
        int tx = panelX + 164;
        int tw = PANEL_W - (tx - panelX) - 8;

        // 单价 on this screen lives in the input box above, so only 总价 is echoed here,
        // in green, matching the trade hall rows.
        if (tw > 24) {
            String totalText = "总价 " + currency.format(total);
            ctx.drawText(this.textRenderer, VanillaUi.trim(this.textRenderer, totalText, tw),
                    tx, y + 4, 0xFF158F15, false);
        }
    }

    private void drawAmount(DrawContext ctx, int mouseX, int mouseY) {
        int y = panelY + AMOUNT_TOP;
        ctx.drawText(this.textRenderer, "数量", panelX + 8, y + 4, 0xFF404040, false);

        int bx = panelX + 40;
        int max = Math.max(1, selectedCount());
        VanillaUi.button(ctx, bx, y, 14, 16, VanillaUi.inside(mouseX, mouseY, bx, y, 14, 16), amount > 1);
        VanillaUi.centeredText(ctx, this.textRenderer, "-", bx, y + 4, 14, 0xFF202020, false);

        VanillaUi.button(ctx, bx + 16, y, 14, 16, VanillaUi.inside(mouseX, mouseY, bx + 16, y, 14, 16), amount < max);
        VanillaUi.centeredText(ctx, this.textRenderer, "+", bx + 16, y + 4, 14, 0xFF202020, false);

        // Show "—" until an item is actually picked, instead of a misleading "1 / 0".
        String amt = selectedSlot >= 0 && selectedCount() > 0
                ? amount + " / " + selectedCount()
                : "— / —";
        ctx.drawText(this.textRenderer, amt, bx + 36, y + 4, 0xFF303030, false);

        int allX = bx + 36 + this.textRenderer.getWidth(amt) + 8;
        VanillaUi.button(ctx, allX, y, 30, 16,
                VanillaUi.inside(mouseX, mouseY, allX, y, 30, 16), selectedSlot >= 0);
        VanillaUi.centeredText(ctx, this.textRenderer, "全部", allX, y + 4, 30, 0xFF202020, false);
    }

    private void drawButtons(DrawContext ctx, int mouseX, int mouseY) {
        int y = panelY + BUTTON_TOP;

        if (error != null) {
            ctx.drawText(this.textRenderer, "§c" + VanillaUi.trim(this.textRenderer, error, PANEL_W - 16),
                    panelX + 8, y + 6, 0xFFAA0000, false);
        } else if (selectedSlot >= 0 && !stackAt(selectedSlot).isEmpty()) {
            ItemStack s = stackAt(selectedSlot);
            int n = Math.min(amount, s.getCount());
            String summary = "将上架 " + s.getName().getString() + " ×" + n
                    + "，单价 " + currency.format(price);
            ctx.drawText(this.textRenderer, "§2" + VanillaUi.trim(this.textRenderer, summary, 190),
                    panelX + 8, y + 6, 0xFF205020, false);
        }

        int by = y + 18;
        int cancelX = panelX + 8;
        VanillaUi.button(ctx, cancelX, by, 52, 18,
                VanillaUi.inside(mouseX, mouseY, cancelX, by, 52, 18), true);
        VanillaUi.centeredText(ctx, this.textRenderer, "返回", cancelX, by + 5, 52, 0xFF202020, false);

        int okW = 68;
        int okX = panelX + PANEL_W - okW - 8;
        boolean can = selectedSlot >= 0 && price > 0 && !stackAt(selectedSlot).isEmpty();
        VanillaUi.button(ctx, okX, by, okW, 18,
                VanillaUi.inside(mouseX, mouseY, okX, by, okW, 18), can);
        VanillaUi.centeredText(ctx, this.textRenderer, "确认上架", okX, by + 5, okW,
                can ? 0xFF202020 : 0xFF707070, false);
    }

    // ------------------------------------------------------------------
    // input
    // ------------------------------------------------------------------

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        // The price box is the only widget here: clicking anywhere else must release its
        // focus, otherwise every following keystroke keeps editing the price.
        if (this.priceField != null && !this.priceField.isMouseOver(mouseX, mouseY)
                && this.getFocused() == this.priceField) {
            this.setFocused(null);
        }
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }

        // inventory
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                if (VanillaUi.inside(mouseX, mouseY, gridX + col * PITCH, gridY + row * PITCH, 18, 18)) {
                    pick(9 + row * 9 + col);
                    return true;
                }
            }
        }
        for (int col = 0; col < 9; col++) {
            if (VanillaUi.inside(mouseX, mouseY, gridX + col * PITCH, panelY + HOTBAR_Y, 18, 18)) {
                pick(col);
                return true;
            }
        }

        // currency
        Currency blocked = blockedCurrency();
        int cy = panelY + CURRENCY_TOP - 3;
        int cx = panelX + 62;
        for (Currency c : Currency.ALL) {
            if (VanillaUi.inside(mouseX, mouseY, cx, cy, 20, 20)) {
                if (c == blocked) {
                    error = "出售" + c.getDisplayName() + "时不能用同种货币结算。";
                    return true;
                }
                currency = c;
                error = null;
                return true;
            }
            cx += CURRENCY_PITCH;
        }

        // amount controls
        int ay = panelY + AMOUNT_TOP;
        int bx = panelX + 40;
        int max = Math.max(1, selectedCount());
        if (VanillaUi.inside(mouseX, mouseY, bx, ay, 14, 16)) {
            amount = Math.max(1, amount - 1);
            return true;
        }
        if (VanillaUi.inside(mouseX, mouseY, bx + 16, ay, 14, 16)) {
            amount = Math.min(max, amount + 1);
            return true;
        }
        String amt = selectedSlot >= 0 && selectedCount() > 0
                ? amount + " / " + selectedCount()
                : "— / —";
        int allX = bx + 36 + this.textRenderer.getWidth(amt) + 8;
        if (VanillaUi.inside(mouseX, mouseY, allX, ay, 30, 16)) {
            if (selectedSlot >= 0) {
                amount = Math.max(1, selectedCount());
            }
            return true;
        }

        // buttons
        int by = panelY + BUTTON_TOP + 18;
        if (VanillaUi.inside(mouseX, mouseY, panelX + 8, by, 52, 18)) {
            close();
            return true;
        }
        int okW = 68;
        if (VanillaUi.inside(mouseX, mouseY, panelX + PANEL_W - okW - 8, by, okW, 18)) {
            confirm();
            return true;
        }
        return false;
    }

    private void pick(int index) {
        ItemStack stack = stackAt(index);
        if (stack.isEmpty()) {
            selectedSlot = -1;
            amount = 1;
            return;
        }
        selectedSlot = index;
        amount = 1;
        error = null;

        // If the picked item is itself a currency, that currency can no longer be the
        // settlement currency — move the selection to the next allowed one.
        Currency blocked = Currency.byItem(stack.getItem());
        if (blocked != null && currency == blocked) {
            for (Currency c : Currency.ALL) {
                if (c != blocked) {
                    currency = c;
                    break;
                }
            }
        }
    }

    private void confirm() {
        if (client == null || client.player == null) {
            return;
        }
        if (selectedSlot < 0) {
            error = "请先选择要出售的物品。";
            return;
        }
        ItemStack stack = stackAt(selectedSlot);
        if (stack.isEmpty()) {
            error = "该位置已经没有物品了。";
            return;
        }
        if (price <= 0) {
            error = "请输入大于 0 的单价。";
            return;
        }
        if (price > MarketManager.MAX_PRICE) {
            error = "单价过高，最高 " + MarketManager.MAX_PRICE + "。";
            return;
        }
        Currency asCurrency = Currency.byItem(stack.getItem());
        if (asCurrency != null && asCurrency == currency) {
            error = "出售" + asCurrency.getDisplayName() + "时不能用同种货币结算。";
            return;
        }
        int actual = Math.min(amount, stack.getCount());

        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeVarInt(selectedSlot);
        buf.writeVarInt(actual);
        // Say which item we are offering; the server refuses the listing if the slot no
        // longer holds it, so a stale screen can never sell a different item.
        buf.writeString(Registries.ITEM.getId(stack.getItem()).toString(), 128);
        buf.writeString(currency.getId(), 32);
        buf.writeLong(price);
        ClientPlayNetworking.send(Channels.LIST_ITEM, buf);
        close();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == 256) {
            // First Escape only leaves the price box.
            if (this.priceField != null && this.priceField.isFocused()) {
                this.setFocused(null);
                return true;
            }
            close();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void close() {
        if (this.client != null) {
            this.client.setScreen(parent);
        }
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}