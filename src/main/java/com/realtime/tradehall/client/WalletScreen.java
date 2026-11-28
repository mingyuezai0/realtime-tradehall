package com.realtime.tradehall.client;

import com.realtime.tradehall.market.Currency;
import com.realtime.tradehall.market.MarketManager;
import com.realtime.tradehall.network.Channels;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.item.ItemStack;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.text.Text;

/**
 * 钱包：把背包里的货币存进去，或者取出来。
 *
 * <p>每次存取都会收 {@link MarketManager#WALLET_FEE_GOLD} 个黄金（金锭）手续费，
 * 但存取数量低于 {@link MarketManager#WALLET_FEE_FREE_BELOW} 个时免手续费。
 */
public class WalletScreen extends Screen {

    private static final int PANEL_W = 292;
    private static final int PANEL_H = 190;

    private static final int TABS_Y = 22;
    private static final int TAB_W = 54;
    private static final int TAB_H = 26;

    private static final int INFO_Y = 54;
    private static final int AMOUNT_Y = 74;
    private static final int FEE_Y = 100;
    private static final int STATUS_Y = 118;
    private static final int BUTTON_Y = 148;

    private final Screen parent;

    private int panelX;
    private int panelY;

    private Currency currency = Currency.CREDIT;

    private TextFieldWidget amountField;
    private String amountText = "";
    private long amount = 0;
    private String status = null;
    private boolean statusIsError = false;

    public WalletScreen(Screen parent) {
        super(Text.literal("钱包"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        this.panelX = (this.width - PANEL_W) / 2;
        this.panelY = Math.max(4, (this.height - PANEL_H - 16) / 2);

        this.amountField = new TextFieldWidget(this.textRenderer,
                panelX + 78, panelY + AMOUNT_Y + 2, 84, 14, Text.literal("数量"));
        this.amountField.setMaxLength(9);
        this.amountField.setText(amountText);
        this.amountField.setChangedListener(text -> {
            this.amountText = text;
            this.amount = parse(text);
            this.status = null;
        });
        this.addDrawableChild(this.amountField);

        if (this.amountText.isEmpty()) {
            setAmountToAll();
        } else {
            this.amount = parse(this.amountText);
        }
    }

    private static long parse(String text) {
        try {
            return Math.max(0, Long.parseLong(text.trim()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * Whether a move of {@code value} units costs a fee. Kept as a constant comparison
     * rather than a call into MarketManager so the client never has to load a
     * server-side class.
     */
    private static boolean feeApplies(long value) {
        return value >= MarketManager.WALLET_FEE_FREE_BELOW;
    }

    // ------------------------------------------------------------------
    // data
    // ------------------------------------------------------------------

    private int carried(Currency c) {
        if (client == null || client.player == null) {
            return 0;
        }
        int total = 0;
        var inv = client.player.getInventory();
        for (int slot = 0; slot < inv.size(); slot++) {
            ItemStack s = inv.getStack(slot);
            if (!s.isEmpty() && s.getItem() == c.getIcon()) {
                total += s.getCount();
            }
        }
        return total;
    }

    private long balance(Currency c) {
        return ClientMarket.balance(c);
    }

    /** Default the amount box to everything currently carried (depositing is the common case). */
    private void setAmountToAll() {
        long max = Math.min(carried(this.currency), 999_999_999L);
        this.amountText = String.valueOf(max);
        this.amount = max;
        if (this.amountField != null) {
            this.amountField.setText(this.amountText);
        }
    }

    // ------------------------------------------------------------------
    // render
    // ------------------------------------------------------------------

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        this.renderBackground(ctx);
        VanillaUi.panel(ctx, panelX, panelY, PANEL_W, PANEL_H);

        ctx.drawText(this.textRenderer, "钱包", panelX + 8, panelY + 5, 0xFF404040, false);
        ctx.drawText(this.textRenderer, "§8存取货币，" + MarketManager.WALLET_FEE_FREE_BELOW + " 个以下免手续费",
                panelX + 44, panelY + 5, 0xFF808080, false);

        drawTabs(ctx, mouseX, mouseY);
        drawInfo(ctx);
        drawAmountRow(ctx, mouseX, mouseY);
        drawFee(ctx);
        drawStatus(ctx);
        drawButtons(ctx, mouseX, mouseY);

        super.render(ctx, mouseX, mouseY, delta);
    }

    private void drawTabs(DrawContext ctx, int mouseX, int mouseY) {
        int y = panelY + TABS_Y;
        int x = panelX + 7;
        for (Currency c : Currency.ALL) {
            boolean active = c == currency;
            boolean hovered = VanillaUi.inside(mouseX, mouseY, x, y, TAB_W, TAB_H);
            VanillaUi.panel(ctx, x, y, TAB_W, TAB_H);
            if (active) {
                ctx.fill(x + 1, y + 1, x + TAB_W - 1, y + TAB_H - 1, 0xFF7ED37E);
            } else if (hovered) {
                ctx.fill(x + 1, y + 1, x + TAB_W - 1, y + TAB_H - 1, 0x40FFFFFF);
            }

            // Icon on the left; both numbers stack in the column to its right, so the
            // icon never shares pixels with the text.
            ctx.drawItem(c.createIconStack(), x + 4, y + 5);

            int textX = x + 23;
            int textW = TAB_W - 26;

            String bal = compact(balance(c));
            ctx.drawText(this.textRenderer, VanillaUi.trim(this.textRenderer, bal, textW),
                    textX, y + 4, active ? 0xFF103010 : 0xFF303030, false);

            String bag = "包" + compact(carried(c));
            ctx.drawText(this.textRenderer, VanillaUi.trim(this.textRenderer, bag, textW),
                    textX, y + 14, active ? 0xFF205020 : 0xFF707070, false);

            x += TAB_W + 1;
        }
    }

    /**
     * Keeps the tab numbers inside their narrow column: the tab text area is only
     * ~28 GUI px, which fits about four characters.
     */
    private static String compact(long v) {
        if (v >= 1_000_000L) {
            return (v / 1_000_000L) + "M";
        }
        if (v >= 1_000L) {
            return (v / 1_000L) + "k";
        }
        return String.valueOf(v);
    }

    private void drawInfo(DrawContext ctx) {
        int y = panelY + INFO_Y;
        String head = currency.getDisplayName() + "：";
        ctx.drawText(this.textRenderer, "§8" + head, panelX + 8, y, 0xFF606060, false);
        int x = panelX + 8 + this.textRenderer.getWidth(head) + 2;

        String walletPart = "钱包 " + balance(currency);
        ctx.drawText(this.textRenderer, "§7" + walletPart, x, y, 0xFF303030, false);
        x += this.textRenderer.getWidth(walletPart) + 10;

        ctx.drawText(this.textRenderer, "§7背包 " + carried(currency), x, y, 0xFF303030, false);
    }

    private void drawAmountRow(DrawContext ctx, int mouseX, int mouseY) {
        int y = panelY + AMOUNT_Y;
        ctx.drawText(this.textRenderer, "数量", panelX + 8, y + 5, 0xFF404040, false);

        // The field itself is a child widget; only its frame is drawn here.
        VanillaUi.slot(ctx, panelX + 76, panelY + AMOUNT_Y + 1, 88, 16);

        int bx = panelX + 172;
        VanillaUi.button(ctx, bx, y, 14, 16, VanillaUi.inside(mouseX, mouseY, bx, y, 14, 16), amount > 1);
        VanillaUi.centeredText(ctx, this.textRenderer, "-", bx, y + 4, 14, 0xFF202020, false);

        VanillaUi.button(ctx, bx + 16, y, 14, 16, VanillaUi.inside(mouseX, mouseY, bx + 16, y, 14, 16), true);
        VanillaUi.centeredText(ctx, this.textRenderer, "+", bx + 16, y + 4, 14, 0xFF202020, false);

        int allX = bx + 34;
        VanillaUi.button(ctx, allX, y, 30, 16, VanillaUi.inside(mouseX, mouseY, allX, y, 30, 16), true);
        VanillaUi.centeredText(ctx, this.textRenderer, "全部", allX, y + 4, 30, 0xFF202020, false);
    }

    private void drawFee(DrawContext ctx) {
        int y = panelY + FEE_Y;
        String fee;
        if (feeApplies(this.amount)) {
            fee = "§c手续费：" + MarketManager.WALLET_FEE_GOLD + " 个黄金"
                    + " §8（" + MarketManager.WALLET_FEE_FREE_BELOW + " 个以下免费）";
        } else {
            fee = "§a免手续费 §8（低于 " + MarketManager.WALLET_FEE_FREE_BELOW + " 个）";
        }
        ctx.drawText(this.textRenderer, fee, panelX + 8, y, 0xFF606060, false);
    }

    private void drawStatus(DrawContext ctx) {
        if (status == null) {
            return;
        }
        int y = panelY + STATUS_Y;
        int color = statusIsError ? 0xFFAA0000 : 0xFF1F6F1F;
        ctx.drawText(this.textRenderer, VanillaUi.trim(this.textRenderer, status, PANEL_W - 16),
                panelX + 8, y, color, false);
    }

    private void drawButtons(DrawContext ctx, int mouseX, int mouseY) {
        int y = panelY + BUTTON_Y;

        int depositX = panelX + 8;
        boolean canDeposit = carried(currency) > 0;
        VanillaUi.button(ctx, depositX, y, 66, 20,
                VanillaUi.inside(mouseX, mouseY, depositX, y, 66, 20), canDeposit);
        VanillaUi.centeredText(ctx, this.textRenderer, "存入", depositX, y + 6, 66,
                canDeposit ? 0xFF202020 : 0xFF707070, false);

        int withdrawX = depositX + 70;
        boolean canWithdraw = balance(currency) > 0;
        VanillaUi.button(ctx, withdrawX, y, 66, 20,
                VanillaUi.inside(mouseX, mouseY, withdrawX, y, 66, 20), canWithdraw);
        VanillaUi.centeredText(ctx, this.textRenderer, "取出", withdrawX, y + 6, 66,
                canWithdraw ? 0xFF202020 : 0xFF707070, false);

        int backW = 52;
        int backX = panelX + PANEL_W - backW - 8;
        VanillaUi.button(ctx, backX, y, backW, 20,
                VanillaUi.inside(mouseX, mouseY, backX, y, backW, 20), true);
        VanillaUi.centeredText(ctx, this.textRenderer, "返回", backX, y + 6, backW, 0xFF202020, false);
    }

    // ------------------------------------------------------------------
    // input
    // ------------------------------------------------------------------

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }

        // currency tabs
        int ty = panelY + TABS_Y;
        int tx = panelX + 7;
        for (Currency c : Currency.ALL) {
            if (VanillaUi.inside(mouseX, mouseY, tx, ty, TAB_W, TAB_H)) {
                currency = c;
                setAmountToAll();
                status = null;
                return true;
            }
            tx += TAB_W + 1;
        }

        int y = panelY + AMOUNT_Y;
        int bx = panelX + 172;
        if (VanillaUi.inside(mouseX, mouseY, bx, y, 14, 16)) {
            setAmount(Math.max(0, amount - 1));
            return true;
        }
        if (VanillaUi.inside(mouseX, mouseY, bx + 16, y, 14, 16)) {
            setAmount(Math.min(999_999_999L, amount + 1));
            return true;
        }
        if (VanillaUi.inside(mouseX, mouseY, bx + 34, y, 30, 16)) {
            setAmountToAll();
            return true;
        }

        int by = panelY + BUTTON_Y;
        if (VanillaUi.inside(mouseX, mouseY, panelX + 8, by, 66, 20)) {
            submit(0, "存入");
            return true;
        }
        if (VanillaUi.inside(mouseX, mouseY, panelX + 78, by, 66, 20)) {
            submit(1, "取出");
            return true;
        }
        int backW = 52;
        if (VanillaUi.inside(mouseX, mouseY, panelX + PANEL_W - backW - 8, by, backW, 20)) {
            close();
            return true;
        }
        return false;
    }

    private void setAmount(long value) {
        this.amount = value;
        this.amountText = String.valueOf(value);
        if (this.amountField != null) {
            this.amountField.setText(this.amountText);
        }
    }

    private void submit(int action, String verb) {
        if (client == null || client.player == null) {
            return;
        }
        if (amount <= 0) {
            status = "请输入大于 0 的数量。";
            statusIsError = true;
            return;
        }
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeVarInt(action);
        buf.writeString(currency.getId(), 32);
        buf.writeLong(amount);
        ClientPlayNetworking.send(Channels.WALLET_ACTION, buf);

        status = "已请求" + verb + " " + currency.format(amount)
                + (feeApplies(amount)
                ? "（手续费 " + MarketManager.WALLET_FEE_GOLD + " 黄金）"
                : "（免费）");
        statusIsError = false;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == 256) {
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