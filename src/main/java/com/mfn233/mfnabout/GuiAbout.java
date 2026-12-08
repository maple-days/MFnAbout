package com.mfn233.mfnabout;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;
import org.lwjgl.input.Mouse;

import java.awt.Desktop;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 富文本界面：每行支持 & 颜色代码，超长自动折行，内容超出面板时可滚轮翻页。
 *
 * 折行交给原版的 {@code FontRenderer#listFormattedStringToWidth}：
 * 它用 {@code sizeStringToWidth} 精确测量、在空格处优先断行，
 * 并把断点处的格式码带到下一行——比手写的字符宽度累加准确得多。
 *
 * 之后再补两条排版规则（原版没有）：
 *   - 避头：行首不放收尾类标点（，。、；：？！）」』】…—），这类标点挂到上一行末尾
 *   - 避尾：行尾不放起始类标点（（「『【），遇到就挪到下一行
 *
 * 行内的 [[文字|url]] 会变成可点击区域，但**外观完全不变**——
 * 样式由编写者用 & 代码决定，这里不画下划线也不改颜色。
 */
public class GuiAbout extends GuiScreen {

    /** 一条视觉行（已经折好） */
    private static final class Visual {
        final String text;              // 已转成 § 代码
        final int[] src;                // 每个字符对应的原文下标；代码字符与补码为 -1
        final LinkText.Parsed owner;

        Visual(String text, int[] src, LinkText.Parsed owner) {
            this.text = text;
            this.src = src;
            this.owner = owner;
        }
    }

    /** 行首不应出现的标点 */
    private static final String NO_LINE_START = "，。、；：？！）〕〉》」』】〗…—～·,.;:?!)]}>%";
    /** 行尾不应出现的标点 */
    private static final String NO_LINE_END = "（〔〈《「『【〖([{<";

    private final GuiScreen parent;
    private final List<LinkText.Parsed> parsedLines = new ArrayList<LinkText.Parsed>();
    private final List<Visual> visual = new ArrayList<Visual>();
    private final String title;

    private final List<Hit> hits = new ArrayList<Hit>();
    private String hoverUrl;

    private int scroll = 0;

    /** 滚动条拖拽状态 */
    private boolean dragging;
    private int dragStartY;
    private int dragStartScroll;
    private int barX, barTop, barBottom, barW = 6;
    private int thumbY, thumbH;
    private int panelX, panelY, panelW, panelH;
    private int contentTop;
    private int maxLines;
    private int wrapWidth = -1;

    private static final class Hit {
        final int x1, y1, x2, y2;
        final String url;

        Hit(int x1, int y1, int x2, int y2, String url) {
            this.x1 = x1;
            this.y1 = y1;
            this.x2 = x2;
            this.y2 = y2;
            this.url = url;
        }

        boolean contains(int mx, int my) {
            return mx >= x1 && mx <= x2 && my >= y1 && my <= y2;
        }
    }

    public GuiAbout(GuiScreen parent) {
        this.parent = parent;
        this.title = LinkText.colorize(AboutConfig.title);
        for (String line : AboutConfig.body) {
            this.parsedLines.add(LinkText.parse(line));
        }
    }

    @Override
    public void initGui() {
        this.buttonList.clear();
        this.panelW = Math.min(this.width - 40, 340);
        this.panelH = Math.min(this.height - 60, 220);
        this.panelX = (this.width - panelW) / 2;
        this.panelY = (this.height - panelH) / 2 - 10;
        this.contentTop = panelY + 30;

        int lineHeight = this.fontRenderer.FONT_HEIGHT + 3;
        this.maxLines = (panelH - 36) / lineHeight;

        int w = panelW - 20;
        if (w != wrapWidth) {
            wrapWidth = w;
            rewrap();
        }

        this.buttonList.add(new GuiButton(0, this.width / 2 - 60, panelY + panelH + 8, 120, 20,
                I18n.format("mfnabout.gui.ok")));
    }

    private void rewrap() {
        visual.clear();
        for (LinkText.Parsed p : parsedLines) {
            String colored = LinkText.colorize(p.display);
            List<String> chunks = new ArrayList<String>(
                    this.fontRenderer.listFormattedStringToWidth(colored, wrapWidth));
            applyLineBreakRules(chunks);
            buildVisual(chunks, colored, p);
        }
    }

    /** 避头尾：只挪标点，不改字符内容 */
    private static void applyLineBreakRules(List<String> chunks) {
        for (int i = 1; i < chunks.size(); i++) {
            String cur = chunks.get(i);
            String prev = chunks.get(i - 1);

            // 行首是收尾标点 → 挂到上一行末尾
            int k = 0;
            while (k < cur.length() && cur.charAt(k) == '\u00a7' && k + 1 < cur.length()) {
                k += 2;   // 跳过开头的格式码
            }
            if (k < cur.length() && NO_LINE_START.indexOf(cur.charAt(k)) >= 0) {
                chunks.set(i - 1, prev + cur.charAt(k));
                chunks.set(i, cur.substring(0, k) + cur.substring(k + 1));
                cur = chunks.get(i);
            }

            // 行尾是起始标点 → 挪到下一行开头
            if (cur.length() > 0) {
                String p = chunks.get(i - 1);
                int last = p.length() - 1;
                if (last >= 0 && NO_LINE_END.indexOf(p.charAt(last)) >= 0) {
                    chunks.set(i - 1, p.substring(0, last));
                    chunks.set(i, p.charAt(last) + cur);
                }
            }
        }
    }

    /** 把折好的行与原文下标对上，供链接命中使用 */
    private void buildVisual(List<String> chunks, String src, LinkText.Parsed owner) {
        // 逐行消费源串：源里的空格可能在断行处被丢弃，这里允许跳过
        int[] cursor = {0};
        for (String chunk : chunks) {
            int[] map = new int[chunk.length()];
            for (int k = 0; k < chunk.length(); k++) {
                char c = chunk.charAt(k);
                if (c == '\u00a7' && k + 1 < chunk.length()) {
                    map[k] = -1;
                    map[++k] = -1;
                    continue;
                }
                int found = -1;
                while (cursor[0] < src.length()) {
                    char sc = src.charAt(cursor[0]);
                    if (sc == '\u00a7' && cursor[0] + 1 < src.length()) {
                        cursor[0] += 2;
                        continue;
                    }
                    if (sc == c) {
                        found = cursor[0];
                        cursor[0]++;
                        break;
                    }
                    if (sc == ' ') {          // 断行处丢掉的空格
                        cursor[0]++;
                        continue;
                    }
                    break;                    // 对不上（例如避头尾挪过的标点）
                }
                map[k] = found;
            }
            this.visual.add(new Visual(chunk, map, owner));
        }
    }


    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        this.drawDefaultBackground();

        drawRect(panelX - 1, panelY - 1, panelX + panelW + 1, panelY + panelH + 1, 0xFF000000);
        drawRect(panelX, panelY, panelX + panelW, panelY + panelH, 0xCC101418);

        this.fontRenderer.drawString(this.title, panelX + 10, panelY + 9, 0xFFFFFF);
        drawRect(panelX + 8, panelY + 22, panelX + panelW - 8, panelY + 23, 0xFF3A4A5A);

        int lineHeight = this.fontRenderer.FONT_HEIGHT + 3;
        scroll = Math.max(0, Math.min(scroll, Math.max(0, visual.size() - maxLines)));

        hits.clear();
        hoverUrl = null;

        for (int i = 0; i < maxLines && i + scroll < visual.size(); i++) {
            Visual v = visual.get(i + scroll);
            int x = panelX + 10;
            int y = contentTop + i * lineHeight;
            this.fontRenderer.drawString(v.text, x, y, 0xE0E0E0);

            for (LinkText.Link link : linksOf(v, x)) {
                hits.add(new Hit(link.start, y - 1, link.end, y + this.fontRenderer.FONT_HEIGHT, link.url));
                if (hits.get(hits.size() - 1).contains(mouseX, mouseY)) {
                    hoverUrl = link.url;
                }
            }
        }

        if (visual.size() > maxLines) {
            String hint = (scroll + maxLines) + " / " + visual.size();
            this.fontRenderer.drawString(hint, panelX + panelW - 10 - this.fontRenderer.getStringWidth(hint),
                    panelY + panelH - 12, 0xFF707070);
        }

        SystemCursor.update(hoverUrl != null);
        drawScrollBar(mouseX, mouseY);

        super.drawScreen(mouseX, mouseY, partialTicks);

        if (hoverUrl != null) {
            this.drawHoveringText(Collections.singletonList(hoverUrl), mouseX, mouseY);
        }
    }

    /** 把视觉行与原始链接对应起来，返回本行的屏幕 x 区间 */
    private List<LinkText.Link> linksOf(Visual v, int x0) {
        List<LinkText.Link> out = new ArrayList<LinkText.Link>();
        int lo = Integer.MAX_VALUE, hi = -1;
        for (int s : v.src) {
            if (s >= 0) {
                lo = Math.min(lo, s);
                hi = Math.max(hi, s);
            }
        }
        if (hi < 0) {
            return out;
        }
        for (LinkText.Link link : v.owner.links) {
            if (link.end <= lo || link.start > hi) {
                continue;
            }
            int a = Math.max(link.start, lo);
            int b = Math.min(link.end, hi + 1);
            int ia = -1, ib = -1;
            for (int k = 0; k < v.src.length; k++) {
                if (v.src[k] == a && ia < 0) {
                    ia = k;
                }
                if (v.src[k] == b - 1) {
                    ib = k;
                }
            }
            if (ia < 0 || ib < 0) {
                continue;
            }
            int x1 = x0 + this.fontRenderer.getStringWidth(v.text.substring(0, ia));
            int x2 = x1 + this.fontRenderer.getStringWidth(v.text.substring(ia, ib + 1));
            out.add(new LinkText.Link(x1, x2, link.url));
        }
        return out;
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        // 先看滚动条：点滑块开始拖，点轨道直接跳
        if (mouseButton == 0 && maxScroll() > 0
                && mouseX >= barX && mouseX <= barX + barW
                && mouseY >= barTop && mouseY <= barBottom) {
            if (mouseY >= thumbY && mouseY <= thumbY + thumbH) {
                dragging = true;
                dragStartY = mouseY;
                dragStartScroll = scroll;
                return;
            }
            int travel = (barBottom - barTop) - thumbH;
            if (travel > 0) {
                scroll = Math.max(0, Math.min(maxScroll(), (mouseY - barTop) * maxScroll() / travel));
            }
            return;
        }
        if (mouseButton == 0) {
            for (Hit hit : hits) {
                if (hit.contains(mouseX, mouseY)) {
                    open(hit.url);
                    return;
                }
            }
        }
        super.mouseClicked(mouseX, mouseY, mouseButton);
    }

    @Override
    protected void mouseReleased(int mouseX, int mouseY, int state) {
        dragging = false;
        super.mouseReleased(mouseX, mouseY, state);
    }

    private void open(String url) {
        try {
            Desktop.getDesktop().browse(new URI(url));
        } catch (Throwable t) {
            MFnAbout.LOGGER.warn("Cannot open link {}: {}", url, t.toString());
        }
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int dw = Mouse.getEventDWheel();
        if (dw != 0) {
            scroll += dw > 0 ? -1 : 1;
        }
    }


    /** 原版同款滚动条：黑色轨道 + 灰色滑块，拖动即滚动 */
    private void drawScrollBar(int mouseX, int mouseY) {
        int maxScroll = Math.max(0, visual.size() - maxLines);
        if (maxScroll <= 0) {
            dragging = false;
            return;
        }

        barX = panelX + panelW - barW - 2;
        barTop = contentTop;
        barBottom = panelY + panelH - 8;
        int trackH = barBottom - barTop;

        int contentH = visual.size() * (this.fontRenderer.FONT_HEIGHT + 3);
        thumbH = Math.max(24, trackH * trackH / Math.max(1, contentH));
        thumbH = Math.min(thumbH, trackH - 8);
        int travel = trackH - thumbH;
        thumbY = barTop + (maxScroll == 0 ? 0 : scroll * travel / maxScroll);

        if (dragging) {
            int dy = mouseY - dragStartY;
            scroll = dragStartScroll + (travel == 0 ? 0 : dy * maxScroll / travel);
            scroll = Math.max(0, Math.min(maxScroll, scroll));
            thumbY = barTop + (maxScroll == 0 ? 0 : scroll * travel / maxScroll);
        }

        drawRect(barX, barTop, barX + barW, barBottom, 0xFF000000);
        drawRect(barX, thumbY, barX + barW, thumbY + thumbH, 0xFF808080);
        drawRect(barX, thumbY, barX + barW - 1, thumbY + thumbH - 1, 0xFFC0C0C0);
    }

    private int maxScroll() {
        return Math.max(0, visual.size() - maxLines);
    }

    @Override
    public void onGuiClosed() {
        SystemCursor.reset();
        super.onGuiClosed();
    }

    @Override
    protected void actionPerformed(GuiButton button) throws IOException {
        if (button.id == 0) {
            this.mc.displayGuiScreen(this.parent);
        }
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }
}
