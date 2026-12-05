package com.mfn233.mfnabout;

import org.lwjgl.input.Cursor;
import org.lwjgl.input.Mouse;

import java.nio.IntBuffer;

/**
 * 鼠标悬停在链接上时把光标换成手型。
 *
 * 1.12.2 能用的接口只有 LWJGL2 的 {@code Mouse.setNativeCursor(Cursor)}——
 * Cleanroom 用 lwjglxx 在 GLFW 上模拟它，能不能生效取决于该实现，
 * 所以这里所有调用都用 try/catch 兜住：失败了顶多还是箭头，不会崩游戏。
 *
 * 光标图案是代码画出来的（白色手掌 + 黑色描边），不额外带资源文件。
 */
final class HandCursor {

    private static final int SIZE = 32;
    private static Cursor hand;
    private static boolean failed;
    private static Boolean current;   // null = 还没设过

    private HandCursor() {
    }

    /** 每帧调用；overLink 变化时才真正切换，避免每帧都 SetCursor */
    static void update(boolean overLink) {
        if (failed) {
            return;
        }
        if (current != null && current == overLink) {
            return;
        }
        try {
            if (overLink) {
                if (hand == null) {
                    hand = build();
                }
                Mouse.setNativeCursor(hand);
            } else {
                Mouse.setNativeCursor(null);
            }
            current = overLink;
        } catch (Throwable t) {
            failed = true;
            MFnAbout.LOGGER.warn("Cursor switch unavailable, keeping the default one: {}", t.toString());
        }
    }

    /** 界面关闭时恢复，别把系统光标留在手型上 */
    static void reset() {
        if (failed || current == null) {
            return;
        }
        try {
            Mouse.setNativeCursor(null);
        } catch (Throwable ignored) {
        }
        current = false;
    }

    /** 画一个指向手掌光标：食指朝上，掌心在下，黑色描边保证在浅色背景上也看得见 */
    private static Cursor build() throws Exception {
        int[] px = new int[SIZE * SIZE];   // ARGB，0 = 透明

        int black = 0xFF000000;
        int white = 0xFFFFFFFF;

        // 手掌（下半部）
        roundRect(px, 9, 15, 24, 30, 3, white);
        // 拇指
        roundRect(px, 5, 14, 10, 23, 2, white);
        // 食指（竖直，长）
        roundRect(px, 13, 2, 18, 20, 3, white);

        // 描边：任何不透明像素的四邻若是透明的，就补成黑色
        int[] out = px.clone();
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                if (px[y * SIZE + x] != 0) {
                    continue;
                }
                boolean near = false;
                for (int dy = -1; dy <= 1 && !near; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = x + dx, ny = y + dy;
                        if (nx < 0 || ny < 0 || nx >= SIZE || ny >= SIZE) {
                            continue;
                        }
                        if (px[ny * SIZE + nx] != 0) {
                            near = true;
                            break;
                        }
                    }
                }
                if (near) {
                    out[y * SIZE + x] = black;
                }
            }
        }

        IntBuffer buf = IntBuffer.allocate(SIZE * SIZE);
        buf.put(out);
        buf.flip();
        // 热点在食指指尖
        return new Cursor(SIZE, SIZE, 15, 1, 1, buf, null);
    }

    private static void roundRect(int[] px, int x0, int y0, int x1, int y1, int r, int color) {
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                if (x < 0 || y < 0 || x >= SIZE || y >= SIZE) {
                    continue;
                }
                int dx = 0, dy = 0;
                if (x < x0 + r) {
                    dx = x0 + r - x;
                } else if (x > x1 - r) {
                    dx = x - (x1 - r);
                }
                if (y < y0 + r) {
                    dy = y0 + r - y;
                } else if (y > y1 - r) {
                    dy = y - (y1 - r);
                }
                if (dx * dx + dy * dy <= r * r) {
                    px[y * SIZE + x] = color;
                }
            }
        }
    }
}
