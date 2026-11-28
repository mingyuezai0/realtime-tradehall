package com.realtime.tradehall.client;

import com.realtime.tradehall.market.Currency;
import com.realtime.tradehall.market.Listing;
import com.realtime.tradehall.network.Channels;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.item.ItemStack;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The trade hall: a scrollable list of everything other players are selling,
 * with five currency filter tabs and buy / cancel controls.
 */
public class TradeHallScreen extends Screen {

    private static final int ROW_HEIGHT = 22;
    private static final int PANEL_W = 292;
    private static final int PANEL_H = 206;

    private static final int TITLE_H = 18;
    /** Search box sits in the title bar, right-aligned; the clear button follows it. */
    private static final int SEARCH_W = 100;
    private static final int CLEAR_W = 12;
    private static final int CLEAR_GAP = 3;
    private static final int TAB_Y = TITLE_H + 2;
    private static final int TAB_H = 22;
    private static final int LIST_TOP = TAB_Y + TAB_H + 4;
    private static final int FOOTER_H = 26;
    private static final int WALLET_H = 22;

    private final Screen parent;
    private Currency filter = null; // null = show every currency
    /** When true the list shows only listings created by the local player. */
    private boolean mineOnly = false;

    private int panelX;
    private int panelY;
    private int listX;
    private int listY;
    private int listW;
    private int listH;
    private int footerY;
    private int walletY;

    private double scroll = 0;
    private Listing selected;
    private int hoveredIndex = -1;

    private TextFieldWidget searchField;
    private String query = "";

    public TradeHallScreen(Screen parent) {
        super(Text.literal("实时交易行"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        this.panelX = (this.width - PANEL_W) / 2;
        this.panelY = Math.max(4, (this.height - (PANEL_H + WALLET_H + 2)) / 2);

        this.listX = panelX + 7;
        this.listY = panelY + LIST_TOP;
        this.listW = PANEL_W - 14;
        this.listH = PANEL_H - LIST_TOP - FOOTER_H;
        this.footerY = panelY + PANEL_H - FOOTER_H + 3;
        this.walletY = panelY + PANEL_H + 2;

        // Native 1.20.1 text field look: the widget draws its own black box with a
        // dark border and renders white text, exactly like the world-name field on the
        // create-world screen. Letting it draw its own background is what keeps the
        // typed text crisp — a hand-drawn light box behind near-white text washed out.
        // The field plus the clear button together end on the panel's 7px content margin,
        // so the search box lines up with the list and tab rows below it.
        int searchX = panelX + PANEL_W - 7 - CLEAR_W - CLEAR_GAP - SEARCH_W;
        this.searchField = new TextFieldWidget(this.textRenderer,
                searchX, panelY + 3, SEARCH_W, 14, Text.literal("搜索"));
        this.searchField.setMaxLength(32);
        this.searchField.setDrawsBackground(true);
        this.searchField.setText(this.query);
        this.searchField.setChangedListener(text -> {
            this.query = text;
            this.scroll = 0;
        });
        this.addDrawableChild(this.searchField);
    }

    private int searchClearX() {
        return panelX + PANEL_W - 7 - CLEAR_W;
    }

    // ------------------------------------------------------------------
    // data
    // ------------------------------------------------------------------

    /** Listings selected by the current tab (currency filter + 挂单), ignoring the search box. */
    private List<Listing> tabListings() {
        List<Listing> base = ClientMarket.listingsIn(filter);
        if (!mineOnly) {
            return base;
        }
        UUID me = this.client != null && this.client.player != null
                ? this.client.player.getUuid() : null;
        List<Listing> owned = new ArrayList<>();
        for (Listing l : base) {
            if (me != null && l.getSellerUuid().equals(me)) {
                owned.add(l);
            }
        }
        return owned;
    }

    /** How many listings the current tab would show if the search box were empty. */
    private int unfilteredCount() {
        return tabListings().size();
    }

    private List<Listing> visibleListings() {
        List<Listing> base = tabListings();

        if (query == null || query.isBlank()) {
            return base;
        }
        String q = query.toLowerCase().trim();
        List<Listing> out = new ArrayList<>();
        for (Listing l : base) {
            String name = l.getStack().getName().getString().toLowerCase();
            String id = Registries.ITEM.getId(l.getStack().getItem()).toString().toLowerCase();
            String seller = l.getSellerName().toLowerCase();
            if (name.contains(q) || id.contains(q) || seller.contains(q)) {
                out.add(l);
            }
        }
        return out;
    }

    private int maxScroll(int rows) {
        return Math.max(0, rows * ROW_HEIGHT - listH);
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    // ------------------------------------------------------------------
    // render
    // ------------------------------------------------------------------

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        this.renderBackground(ctx);

        VanillaUi.panel(ctx, panelX, panelY, PANEL_W, PANEL_H);

        drawTitle(ctx);
        drawTabs(ctx, mouseX, mouseY);
        drawList(ctx, mouseX, mouseY);
        drawFooter(ctx, mouseX, mouseY);
        drawWallet(ctx, mouseX, mouseY);

        super.render(ctx, mouseX, mouseY, delta);

        // hover tooltip for the row under the cursor
        if (hoveredIndex >= 0) {
            List<Listing> listings = visibleListings();
            if (hoveredIndex < listings.size()) {
                drawRowTooltip(ctx, listings.get(hoveredIndex), mouseX, mouseY);
            }
        }
    }

    private void drawTitle(DrawContext ctx) {
        ctx.drawText(this.textRenderer, "实时交易行", panelX + 7, panelY + 5, 0xFF404040, false);
        int titleW = this.textRenderer.getWidth("实时交易行");
        String count = "在售 " + ClientMarket.listings().size();
        ctx.drawText(this.textRenderer, "§8" + count, panelX + 7 + titleW + 6, panelY + 5, 0xFF787878, false);

        // The search field draws its own vanilla black box (see init()), so all that is
        // left here is the placeholder and the clear button.
        int fx = panelX + PANEL_W - 7 - CLEAR_W - CLEAR_GAP - SEARCH_W;

        if (query.isEmpty()) {
            ctx.drawText(this.textRenderer, "搜索…", fx + 4, panelY + 6, 0xFF808080, false);
        }

        // clear button: always drawn so the row keeps a stable right edge, dimmed while
        // there is nothing to clear.
        int cx = searchClearX();
        boolean canClear = !query.isEmpty();
        ctx.fill(cx, panelY + 3, cx + CLEAR_W, panelY + 17,
                canClear ? 0xFFC8C8C8 : 0xFFB4B4B4);
        ctx.fill(cx, panelY + 3, cx + CLEAR_W, panelY + 4, canClear ? 0xFFEDEDED : 0xFFCFCFCF);
        ctx.fill(cx, panelY + 16, cx + CLEAR_W, panelY + 17, canClear ? 0xFF7A7A7A : 0xFF9A9A9A);
        ctx.drawText(this.textRenderer, "✕", cx + 3, panelY + 6,
                canClear ? 0xFF404040 : 0xFF909090, false);
    }

    private void drawTabs(DrawContext ctx, int mouseX, int mouseY) {
        int y = panelY + TAB_Y;
        int x = panelX + 7;

        // "全部" — every listing from every currency
        drawTab(ctx, x, y, 26, "全部", !mineOnly && filter == null, mouseX, mouseY, null);
        x += 28;

        // One icon-only tab per currency (no text, per the design).
        for (Currency c : Currency.ALL) {
            drawCurrencyTab(ctx, x, y, 26, c, !mineOnly && filter == c, mouseX, mouseY);
            x += 28;
        }

        // "挂单" — only my own listings
        x += 6;
        drawTab(ctx, x, y, 30, "挂单", mineOnly, mouseX, mouseY, null);

        // Right-hand status line
        String hint;
        if (mineOnly) {
            hint = "我的挂单 " + visibleListings().size() + "/" + ClientMarket.maxListings();
        } else if (filter == null) {
            hint = "全部货币";
        } else {
            hint = filter.getDisplayName();
        }
        int hw = this.textRenderer.getWidth(hint);
        ctx.drawText(this.textRenderer, "§8" + hint, panelX + PANEL_W - 7 - hw, y + 7, 0xFF606060, false);
    }

    /** A tab that shows only the currency's item icon — no text label. */
    private void drawCurrencyTab(DrawContext ctx, int x, int y, int w, Currency c, boolean active,
                                 int mouseX, int mouseY) {
        boolean hovered = VanillaUi.inside(mouseX, mouseY, x, y, w, TAB_H);
        int fill = active ? 0xFF5E9450 : (hovered ? 0xFFD4D4D4 : 0xFFBFBFBF);
        ctx.fill(x, y, x + w, y + TAB_H, fill);
        ctx.fill(x, y, x + w, y + 1, active ? 0xFFB9E3A6 : 0xFFEDEDED);
        ctx.fill(x, y + TAB_H - 1, x + w, y + TAB_H, active ? 0xFF3F6E36 : 0xFF7A7A7A);
        ctx.fill(x, y, x + 1, y + TAB_H, active ? 0xFFB9E3A6 : 0xFFEDEDED);
        ctx.fill(x + w - 1, y, x + w, y + TAB_H, active ? 0xFF3F6E36 : 0xFF7A7A7A);

        // 16x16 icon, centred in the 26x22 tab
        ItemStack icon = c.createIconStack();
        ctx.drawItem(icon, x + (w - 16) / 2, y + 3);
    }

    private void drawTab(DrawContext ctx, int x, int y, int w, String label, boolean active,
                         int mouseX, int mouseY, Currency c) {
        boolean hovered = VanillaUi.inside(mouseX, mouseY, x, y, w, TAB_H);
        int fill = active ? 0xFF5E9450 : (hovered ? 0xFFD4D4D4 : 0xFFBFBFBF);
        ctx.fill(x, y, x + w, y + TAB_H, fill);
        ctx.fill(x, y, x + w, y + 1, active ? 0xFFB9E3A6 : 0xFFEDEDED);
        ctx.fill(x, y + TAB_H - 1, x + w, y + TAB_H, active ? 0xFF3F6E36 : 0xFF7A7A7A);
        ctx.fill(x, y, x + 1, y + TAB_H, active ? 0xFFB9E3A6 : 0xFFEDEDED);
        ctx.fill(x + w - 1, y, x + w, y + TAB_H, active ? 0xFF3F6E36 : 0xFF7A7A7A);

        VanillaUi.centeredText(ctx, this.textRenderer, label, x, y + 7, w,
                active ? 0xFFFFFFFF : 0xFF303030, false);
    }

    private void drawList(DrawContext ctx, int mouseX, int mouseY) {
        VanillaUi.inset(ctx, listX, listY, listW, listH);

        List<Listing> listings = visibleListings();
        int total = listings.size();

        // Drop a selection that the current filter/tab no longer shows (or that was
        // just bought/cancelled away), otherwise the footer keeps acting on an
        // invisible row.
        if (selected != null) {
            boolean stillThere = false;
            for (Listing l : listings) {
                if (l.getId().equals(selected.getId())) {
                    stillThere = true;
                    break;
                }
            }
            if (!stillThere) {
                selected = null;
            }
        }

        this.scroll = clamp(this.scroll, 0, maxScroll(total));
        this.hoveredIndex = -1;

        ctx.enableScissor(listX + 1, listY + 1, listX + listW - 1, listY + listH - 1);

        int first = (int) (scroll / ROW_HEIGHT);
        for (int i = first; i < total; i++) {
            int rowY = listY + 1 + i * ROW_HEIGHT - (int) scroll;
            if (rowY >= listY + listH - 1) {
                break;
            }
            if (rowY + ROW_HEIGHT <= listY + 1) {
                continue;
            }
            Listing listing = listings.get(i);
            boolean hovered = VanillaUi.inside(mouseX, mouseY, listX + 1, rowY, listW - 2, ROW_HEIGHT)
                    && mouseY > listY + 1 && mouseY < listY + listH - 1;
            if (hovered) {
                this.hoveredIndex = i;
            }
            drawRow(ctx, listing, listX + 1, rowY, listW - 2, hovered);
        }

        ctx.disableScissor();

        if (total == 0) {
            // Distinguish "nothing listed at all" from "nothing matches the current
            // tab + search", otherwise the 挂单 tab claims you have no listings even
            // when the search box is what hid them.
            String msg;
            int unfilteredCount = unfilteredCount();
            if (unfilteredCount == 0) {
                if (mineOnly) {
                    msg = "你还没有挂单，点「上架出售」开始吧。";
                } else if (filter == null) {
                    msg = "交易行空空如也，快来上架第一件物品吧！";
                } else {
                    msg = "这个货币下还没有人挂单。";
                }
            } else if (!query.isEmpty()) {
                msg = "没有找到与「" + query + "」匹配的物品。";
            } else {
                msg = "没有符合条件的物品。";
            }
            VanillaUi.centeredText(ctx, this.textRenderer, msg, listX, listY + listH / 2 - 4,
                    listW, 0xFFE0E0E0, true);
        }

        drawScrollbar(ctx, total);
    }

    private void drawRow(DrawContext ctx, Listing listing, int x, int y, int w, boolean hovered) {
        boolean isSelected = selected != null && selected.getId().equals(listing.getId());
        if (isSelected) {
            ctx.fill(x, y, x + w, y + ROW_HEIGHT, 0x70FFE97A);
            ctx.fill(x, y, x + w, y + 1, 0xFFFFFFA0);
        } else if (hovered) {
            ctx.fill(x, y, x + w, y + ROW_HEIGHT, 0x35FFFFFF);
        }

        // separator
        ctx.fill(x + 2, y + ROW_HEIGHT - 1, x + w - 2, y + ROW_HEIGHT, 0x30FFFFFF);

        ItemStack stack = listing.getStack();
        VanillaUi.slot(ctx, x + 2, y + 3, 16);
        ctx.drawItem(stack, x + 3, y + 3);
        ctx.drawItemInSlot(this.textRenderer, stack, x + 3, y + 3);

        int nameX = x + 22;
        int nameW = 104;
        ctx.drawText(this.textRenderer,
                VanillaUi.trim(this.textRenderer, stack.getName().getString(), nameW),
                nameX, y + 3, 0xFF303030, false);

        String sub = "卖家 " + listing.getSellerName();
        ctx.drawText(this.textRenderer, "§8" + VanillaUi.trim(this.textRenderer, sub, nameW),
                nameX, y + 12, 0xFF8A8A8A, false);

        // Prices: 单价 in white, 总价 in green. Both carry a drop shadow so they stay
        // legible on the light list background.
        int priceW = 100;
        int priceX = x + w - priceW - 4;

        String unit = "单价 " + listing.getCurrency().format(listing.getPrice());
        ctx.drawText(this.textRenderer, VanillaUi.trim(this.textRenderer, unit, priceW),
                priceX, y + 3, 0xFFFFFFFF, true);

        String total = "总价 " + listing.getCurrency().format(listing.getTotalPrice());
        ctx.drawText(this.textRenderer, VanillaUi.trim(this.textRenderer, total, priceW),
                priceX, y + 12, 0xFF35D435, true);
    }

    private void drawRowTooltip(DrawContext ctx, Listing listing, int mouseX, int mouseY) {
        List<Text> lines = new ArrayList<>();
        lines.add(listing.getStack().getName());
        lines.add(Text.literal("§7卖家: §f" + listing.getSellerName()));
        lines.add(Text.literal("§7单价: §a" + listing.getCurrency().format(listing.getPrice())));
        lines.add(Text.literal("§7总价: §a" + listing.getCurrency().format(listing.getTotalPrice())));
        if (this.client != null && this.client.player != null
                && listing.getSellerUuid().equals(this.client.player.getUuid())) {
            lines.add(Text.literal("§e这是你自己上架的物品"));
        } else {
            lines.add(Text.literal("§e左键选中，然后点击「购买」"));
        }
        ctx.drawTooltip(this.textRenderer, lines, mouseX, mouseY);
    }

    private void drawScrollbar(DrawContext ctx, int total) {
        int max = maxScroll(total);
        if (max <= 0) {
            return;
        }
        int trackX = listX + listW - 5;
        int trackY = listY + 2;
        int trackH = listH - 4;
        ctx.fill(trackX, trackY, trackX + 3, trackY + trackH, 0xFF6B6B6B);
        int thumbH = Math.max(14, trackH * listH / (total * ROW_HEIGHT));
        int thumbY = trackY + (int) ((trackH - thumbH) * (scroll / max));
        ctx.fill(trackX, thumbY, trackX + 3, thumbY + thumbH, 0xFFCFCFCF);
        ctx.fill(trackX, thumbY, trackX + 1, thumbY + thumbH, 0xFFF0F0F0);
    }

    private void drawFooter(DrawContext ctx, int mouseX, int mouseY) {
        int y = footerY;
        int h = 20;

        Listing sel = selected;
        boolean mine = sel != null && this.client != null && this.client.player != null
                && sel.getSellerUuid().equals(this.client.player.getUuid());
        boolean canBuy = sel != null && !mine;
        boolean canCancel = sel != null && mine;

        int x = panelX + 7;

        VanillaUi.button(ctx, x, y, 44, h, VanillaUi.inside(mouseX, mouseY, x, y, 44, h), canBuy);
        VanillaUi.centeredText(ctx, this.textRenderer, "购买", x, y + 6, 44,
                canBuy ? 0xFF202020 : 0xFF6E6E6E, false);
        x += 46;

        VanillaUi.button(ctx, x, y, 44, h, VanillaUi.inside(mouseX, mouseY, x, y, 44, h), canCancel);
        VanillaUi.centeredText(ctx, this.textRenderer, "下架", x, y + 6, 44,
                canCancel ? 0xFF202020 : 0xFF6E6E6E, false);
        x += 46;

        // 钱包: deposit / withdraw currency
        VanillaUi.button(ctx, x, y, 40, h, VanillaUi.inside(mouseX, mouseY, x, y, 40, h), true);
        VanillaUi.centeredText(ctx, this.textRenderer, "钱包", x, y + 6, 40, 0xFF202020, false);

        int sellW = 62;
        int sellX = panelX + PANEL_W - sellW - 7;
        VanillaUi.button(ctx, sellX, y, sellW, h,
                VanillaUi.inside(mouseX, mouseY, sellX, y, sellW, h), true);
        VanillaUi.centeredText(ctx, this.textRenderer, "上架出售", sellX, y + 6, sellW, 0xFF202020, false);

        // status text between the buttons
        String status;
        if (sel == null) {
            status = "选择一件物品";
        } else {
            status = sel.getStack().getName().getString() + " ×" + sel.getStack().getCount()
                    + "  " + sel.getCurrency().format(sel.getTotalPrice());
        }
        int statusX = panelX + 7 + 138;
        int statusW = sellX - statusX - 6;
        if (statusW > 20) {
            ctx.drawText(this.textRenderer, "§7" + VanillaUi.trim(this.textRenderer, status, statusW),
                    statusX, y + 6, 0xFF707070, false);
        }
    }

    private void drawWallet(DrawContext ctx, int mouseX, int mouseY) {
        VanillaUi.panel(ctx, panelX, walletY, PANEL_W, WALLET_H);
        int cellW = (PANEL_W - 4) / Currency.ALL.size();
        int i = 0;
        Currency hoveredCurrency = null;
        for (Currency c : Currency.ALL) {
            int cx = panelX + 2 + i * cellW;
            boolean hovered = VanillaUi.inside(mouseX, mouseY, cx, walletY, cellW, WALLET_H);
            if (hovered) {
                hoveredCurrency = c;
                ctx.fill(cx, walletY + 2, cx + cellW, walletY + WALLET_H - 2, 0x30FFFFFF);
            }
            ctx.drawItem(c.createIconStack(), cx + 3, walletY + 3);

            String amount = compact(ClientMarket.balance(c));
            ctx.drawText(this.textRenderer, amount, cx + 21, walletY + 7,
                    ClientMarket.balance(c) > 0 ? 0xFF1F4F1F : 0xFF707070, false);
            i++;
        }

        // Buying falls back to currency carried in the inventory, so surface both
        // numbers when the player hovers a currency.
        if (hoveredCurrency != null) {
            long wallet = ClientMarket.balance(hoveredCurrency);
            int bag = bagCount(hoveredCurrency);
            List<Text> lines = new ArrayList<>();
            lines.add(Text.literal("§f" + hoveredCurrency.getDisplayName()));
            lines.add(Text.literal("§7钱包余额: §a" + wallet));
            lines.add(Text.literal("§7背包携带: §a" + bag));
            lines.add(Text.literal("§8购买时优先扣钱包，不足则扣背包"));
            lines.add(Text.literal("§e点击打开钱包存取"));
            ctx.drawTooltip(this.textRenderer, lines, mouseX, mouseY);
        }
    }

    /** How many of this currency the local player is carrying right now. */
    private int bagCount(Currency currency) {
        if (this.client == null || this.client.player == null) {
            return 0;
        }
        int total = 0;
        var inv = this.client.player.getInventory();
        for (int slot = 0; slot < inv.size(); slot++) {
            ItemStack s = inv.getStack(slot);
            if (!s.isEmpty() && s.getItem() == currency.getIcon()) {
                total += s.getCount();
            }
        }
        return total;
    }

    private static String compact(long v) {
        if (v >= 1_000_000_000L) {
            return (v / 1_000_000_000L) + "G";
        }
        if (v >= 1_000_000L) {
            return (v / 1_000_000L) + "M";
        }
        if (v >= 1_000L) {
            return (v / 1_000L) + "k";
        }
        return String.valueOf(v);
    }

    // ------------------------------------------------------------------
    // input
    // ------------------------------------------------------------------

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        // Vanilla only focuses a child when it consumes the click; it never unfocuses one.
        // Without this, clicking a tab/row/button left the search box focused forever, so
        // every later keystroke silently edited the search text instead of the game.
        if (this.searchField != null && !this.searchField.isMouseOver(mouseX, mouseY)
                && this.getFocused() == this.searchField) {
            this.setFocused(null);
        }
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }

        // clear-search button
        if (!query.isEmpty()) {
            int cx = searchClearX();
            if (VanillaUi.inside(mouseX, mouseY, cx, panelY + 3, CLEAR_W, 14)) {
                query = "";
                searchField.setText("");
                this.setFocused(null);
                scroll = 0;
                return true;
            }
        }

        // tabs
        int ty = panelY + TAB_Y;
        int tx = panelX + 7;
        if (VanillaUi.inside(mouseX, mouseY, tx, ty, 26, TAB_H)) {
            filter = null;
            mineOnly = false;
            scroll = 0;
            return true;
        }
        tx += 28;
        for (Currency c : Currency.ALL) {
            if (VanillaUi.inside(mouseX, mouseY, tx, ty, 26, TAB_H)) {
                boolean turningOn = !(filter == c && !mineOnly);
                filter = turningOn ? c : null;
                mineOnly = false;
                scroll = 0;
                return true;
            }
            tx += 28;
        }
        tx += 6;
        if (VanillaUi.inside(mouseX, mouseY, tx, ty, 30, TAB_H)) {
            mineOnly = !mineOnly;
            scroll = 0;
            return true;
        }

        // rows
        if (VanillaUi.inside(mouseX, mouseY, listX + 1, listY + 1, listW - 2, listH - 2)) {
            List<Listing> listings = visibleListings();
            int index = (int) ((mouseY - listY - 1 + scroll) / ROW_HEIGHT);
            if (index >= 0 && index < listings.size()) {
                Listing clicked = listings.get(index);
                if (selected != null && selected.getId().equals(clicked.getId())) {
                    selected = null;
                } else {
                    selected = clicked;
                }
            }
            return true;
        }

        // footer buttons
        int fy = footerY;
        int x = panelX + 7;
        if (VanillaUi.inside(mouseX, mouseY, x, fy, 44, 20)) {
            doBuy();
            return true;
        }
        x += 46;
        if (VanillaUi.inside(mouseX, mouseY, x, fy, 44, 20)) {
            doCancel();
            return true;
        }
        x += 46;
        if (VanillaUi.inside(mouseX, mouseY, x, fy, 40, 20)) {
            openWallet();
            return true;
        }
        int sellW = 62;
        int sellX = panelX + PANEL_W - sellW - 7;
        if (VanillaUi.inside(mouseX, mouseY, sellX, fy, sellW, 20)) {
            if (this.client != null) {
                this.client.setScreen(new SellItemScreen(this));
            }
            return true;
        }

        // clicking the wallet strip also opens the wallet
        if (VanillaUi.inside(mouseX, mouseY, panelX, walletY, PANEL_W, WALLET_H)) {
            openWallet();
            return true;
        }
        return false;
    }

    private void openWallet() {
        if (this.client != null) {
            this.client.setScreen(new WalletScreen(this));
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double amount) {
        if (VanillaUi.inside(mouseX, mouseY, listX, listY, listW, listH)) {
            scroll = clamp(scroll - amount * ROW_HEIGHT, 0, maxScroll(visibleListings().size()));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, amount);
    }

    private void doBuy() {
        if (selected == null || client == null || client.player == null) {
            return;
        }
        if (selected.getSellerUuid().equals(client.player.getUuid())) {
            toast("不能购买自己上架的物品。");
            return;
        }
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeUuid(selected.getId());
        buf.writeVarInt(0); // BUY
        ClientPlayNetworking.send(Channels.LISTING_ACTION, buf);
        selected = null;
    }

    private void doCancel() {
        if (selected == null || client == null || client.player == null) {
            return;
        }
        if (!selected.getSellerUuid().equals(client.player.getUuid())) {
            toast("你只能下架自己上架的物品。");
            return;
        }
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeUuid(selected.getId());
        buf.writeVarInt(1); // CANCEL
        ClientPlayNetworking.send(Channels.LISTING_ACTION, buf);
        selected = null;
    }

    private void toast(String message) {
        if (client != null && client.player != null) {
            client.player.sendMessage(Text.literal("§c[交易行] §f" + message), true);
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == 256) {
            // Escape leaves the search box first, so typing a query can no longer throw the
            // player out of the whole window in one keystroke.
            if (this.searchField != null && this.searchField.isFocused()) {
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