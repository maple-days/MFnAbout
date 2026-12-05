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
 * 折行规则：
 *   - 按面板宽度逐字符累加，超出就换行（中文任意处可断）
 *   - 不把连续的 ASCII 单词/网址拆开（"Minecraft"、"https://…" 保持完整）
 *   - 换行处把**当前生效的 & 代码**补到新行开头，颜色与样式不会断
 *
 * 行内的 [[文字|url]] 会变成可点击区域，但**外观完全不变**——
 * 样式由编写者用 & 代码决定，这里不画下划线也不改颜色。
 */
public class GuiAbout extends GuiScreen {

    /** 一条视觉行（已经折好） */
    private static final class Visual {
        final String text;      // 含 & 代码；首部可能带补上的颜色前缀
        final int[] src;        // 每个字符对应的原文下标；前缀字符为 -1
        final LinkText.Parsed owner;   // 来自哪一条原始行（链接下标是相对的）

        Visual(String text, int[] src, LinkText.Parsed owner) {
            this.text = text;
            this.src = src;
            this.owner = owner;
        }
    }

    private final GuiScreen parent;
    private final List<LinkText.Parsed> parsedLines = new ArrayList<LinkText.Parsed>();
    private final List<Visual> visual = new ArrayList<Visual>();
    private final String title;

    private final List<Hit> hits = new ArrayList<Hit>();
    private String hoverUrl;

    private int scroll = 0;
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

    /** 窗口变化时重新折行 */
    private void rewrap() {
        visual.clear();
        for (LinkText.Parsed p : parsedLines) {
            visual.addAll(wrap(p, wrapWidth));
        }
    }

    private List<Visual> wrap(LinkText.Parsed parsed, int maxWidth) {
        List<Visual> out = new ArrayList<Visual>();
        String s = parsed.display;

        StringBuilder cur = new StringBuilder();
        List<Integer> srcMap = new ArrayList<Integer>();
        StringBuilder prefix = new StringBuilder();   // 换行后要补的代码

        String color = "";
        StringBuilder styles = new StringBuilder();

        int width = 0;
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);

            // 格式码：零宽，原样进当前行
            if (c == '&' && i + 1 < s.length()) {
                char code = Character.toLowerCase(s.charAt(i + 1));
                if (isColorCode(code)) {
                    color = "&" + code;
                    styles.setLength(0);
                } else if (code == 'r') {
                    color = "";
                    styles.setLength(0);
                } else if (isStyleCode(code)) {
                    if (styles.indexOf("&" + code) < 0) {
                        styles.append('&').append(code);
                    }
                }
                cur.append(c).append(s.charAt(i + 1));
                srcMap.add(i);
                srcMap.add(i + 1);
                i += 2;
                continue;
            }

            int cw = this.fontRenderer.getCharWidth(c);

            // 折行判断：不在 ASCII 单词中间断开
            boolean midWord = i > 0 && isAsciiWord(s.charAt(i - 1)) && isAsciiWord(c);
            if (width + cw > maxWidth && cur.length() > 0 && !midWord) {
                out.add(finish(cur, srcMap, parsed));
                cur = new StringBuilder();
                srcMap = new ArrayList<Integer>();

                prefix.setLength(0);
                prefix.append(color).append(styles);
                for (int k = 0; k < prefix.length(); k++) {
                    cur.append(prefix.charAt(k));
                    srcMap.add(-1);
                }
                width = 0;
            }

            cur.append(c);
            srcMap.add(i);
            width += cw;
            i++;
        }

        if (cur.length() > 0 || out.isEmpty()) {
            out.add(finish(cur, srcMap, parsed));
        }
        return out;
    }

    private static Visual finish(StringBuilder sb, List<Integer> map, LinkText.Parsed owner) {
        int[] src = new int[map.size()];
        for (int i = 0; i < src.length; i++) {
            src[i] = map.get(i);
        }
        return new Visual(sb.toString(), src, owner);
    }

    private static boolean isColorCode(char c) {
        return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
    }

    private static boolean isStyleCode(char c) {
        return c == 'l' || c == 'o' || c == 'n' || c == 'm' || c == 'k';
    }

    private static boolean isAsciiWord(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                || c == '_' || c == '/' || c == '.' || c == '-' || c == ':' || c == '%';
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
            String text = LinkText.colorize(v.text);
            this.fontRenderer.drawString(text, x, y, 0xE0E0E0);

            // 逐条链接算屏幕区间（折行后可能只剩一段）
            for (LinkText.Link link : linksOf(v)) {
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

        super.drawScreen(mouseX, mouseY, partialTicks);

        if (hoverUrl != null) {
            this.drawHoveringText(Collections.singletonList(hoverUrl), mouseX, mouseY);
        }
    }

    /** 把视觉行和原始链接对起来，返回本行内的屏幕 x 区间 */
    private List<LinkText.Link> linksOf(Visual v) {
        List<LinkText.Link> out = new ArrayList<LinkText.Link>();
        // 找出本行覆盖的原文下标范围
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
        {
            for (LinkText.Link link : v.owner.links) {
                if (link.end <= lo || link.start > hi) {
                    continue;
                }
                int a = Math.max(link.start, lo);
                int b = Math.min(link.end, hi + 1);
                // 原文下标 → 本行字符下标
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
                String shown = LinkText.colorize(v.text);
                int x1 = panelX + 10 + this.fontRenderer.getStringWidth(shown.substring(0, ia));
                int x2 = x1 + this.fontRenderer.getStringWidth(shown.substring(ia, ib + 1));
                out.add(new LinkText.Link(x1, x2, link.url));
            }
        }
        return out;
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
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
