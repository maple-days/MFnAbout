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
 * 富文本界面：每行支持 & 颜色代码，内容超长时可滚轮滚动。
 * 底部一个「好的」按钮返回上一界面。
 *
 * 行内的 [[文字|url]] 会变成可点击区域，但**外观完全不变**——
 * 样式由编写者用 & 代码决定，这里不画下划线也不改颜色。
 * 悬停时换成手型光标，并用 tooltip 显示完整地址。
 */
public class GuiAbout extends GuiScreen {

    private final GuiScreen parent;
    private final List<LinkText.Parsed> lines = new ArrayList<LinkText.Parsed>();
    private final String title;

    /** 每帧重建的可点击矩形，坐标是屏幕坐标 */
    private final List<Hit> hits = new ArrayList<Hit>();

    /** 当前悬停的链接地址（null = 没悬停在链接上） */
    private String hoverUrl;

    private int scroll = 0;
    private int panelX, panelY, panelW, panelH;
    private int contentTop;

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
            this.lines.add(LinkText.parse(line));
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
        this.buttonList.add(new GuiButton(0, this.width / 2 - 60, panelY + panelH + 8, 120, 20,
                I18n.format("mfnabout.gui.ok")));
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        this.drawDefaultBackground();

        // 面板
        drawRect(panelX - 1, panelY - 1, panelX + panelW + 1, panelY + panelH + 1, 0xFF000000);
        drawRect(panelX, panelY, panelX + panelW, panelY + panelH, 0xCC101418);

        // 标题
        this.fontRenderer.drawString(this.title, panelX + 10, panelY + 9, 0xFFFFFF);
        drawRect(panelX + 8, panelY + 22, panelX + panelW - 8, panelY + 23, 0xFF3A4A5A);

        // 正文
        int lineHeight = this.fontRenderer.FONT_HEIGHT + 3;
        int maxLines = (panelH - 36) / lineHeight;
        scroll = Math.max(0, Math.min(scroll, Math.max(0, lines.size() - maxLines)));

        hits.clear();
        hoverUrl = null;
        for (int i = 0; i < maxLines && i + scroll < lines.size(); i++) {
            LinkText.Parsed parsed = lines.get(i + scroll);
            int x = panelX + 10;
            int y = contentTop + i * lineHeight;
            String text = LinkText.colorize(parsed.display);
            this.fontRenderer.drawString(text, x, y, 0xE0E0E0);

            // 记录可点击区间：文字的下标 → 屏幕 x 区间
            for (LinkText.Link link : parsed.links) {
                int sx = x + this.fontRenderer.getStringWidth(text.substring(0, link.start));
                int ex = sx + this.fontRenderer.getStringWidth(text.substring(link.start, link.end));
                Hit hit = new Hit(sx, y - 1, ex, y + this.fontRenderer.FONT_HEIGHT, link.url);
                hits.add(hit);
                if (hit.contains(mouseX, mouseY)) {
                    hoverUrl = link.url;
                }
            }
        }

        // 滚动提示
        if (lines.size() > maxLines) {
            String hint = (scroll + maxLines) + " / " + lines.size();
            this.fontRenderer.drawString(hint, panelX + panelW - 10 - this.fontRenderer.getStringWidth(hint),
                    panelY + panelH - 12, 0xFF707070);
        }

        SystemCursor.update(hoverUrl != null);

        super.drawScreen(mouseX, mouseY, partialTicks);

        // tooltip 最后画，保证盖在面板和按钮之上
        if (hoverUrl != null) {
            this.drawHoveringText(Collections.singletonList(hoverUrl), mouseX, mouseY);
        }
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
            // 无桌面环境（服务器 / 精简 JRE）会抛 UnsupportedOperationException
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
