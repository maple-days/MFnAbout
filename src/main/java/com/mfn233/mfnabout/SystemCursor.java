package com.mfn233.mfnabout;

import java.lang.reflect.Method;

/**
 * 用 GLFW 的**标准光标**（Windows 上就是系统自带的手型），而不是自己画像素图。
 *
 * 为什么用反射：这个 mod 编译期只有 LWJGL2（1.12.2 的常规依赖），
 * 而 GLFW 是 Cleanroom 运行时才有的。反射可以避免把 lwjgl3 变成硬依赖。
 *
 * 取窗口句柄用 {@code glfwGetCurrentContext()}——绘制时上下文一定是当前的，
 * 比自己找 Display 的私有字段稳。
 *
 * 任何一步失败都只记一条 warn 并永久停用，不影响点击与 tooltip。
 */
final class SystemCursor {

    /** GLFW 的指向手型；3.3 起叫 GLFW_HAND_CURSOR，3.4 改名但取值不变 */
    private static final int GLFW_POINTING_HAND = 0x00036004;

    private static boolean failed;
    private static Boolean current;

    private static Method getCurrentContext;
    private static Method createStandardCursor;
    private static Method setCursor;

    private static long window;
    private static long handCursor;

    private SystemCursor() {
    }

    static void update(boolean overLink) {
        if (failed) {
            return;
        }
        if (current != null && current == overLink) {
            return;
        }
        try {
            if (!resolve()) {
                failed = true;
                MFnAbout.LOGGER.warn("GLFW cursor API not found, keeping the default cursor");
                return;
            }
            long target = overLink ? handCursor : 0L;   // 0 = 系统默认箭头
            setCursor.invoke(null, window, target);
            current = overLink;
        } catch (Throwable t) {
            failed = true;
            MFnAbout.LOGGER.warn("Cursor switch unavailable, keeping the default one: {}", t.toString());
        }
    }

    static void reset() {
        if (failed || current == null) {
            return;
        }
        try {
            setCursor.invoke(null, window, 0L);
        } catch (Throwable ignored) {
        }
        current = false;
    }

    private static boolean resolve() throws Exception {
        if (setCursor != null) {
            return true;
        }
        Class<?> glfw = Class.forName("org.lwjgl.glfw.GLFW");
        getCurrentContext = glfw.getMethod("glfwGetCurrentContext");
        createStandardCursor = glfw.getMethod("glfwCreateStandardCursor", int.class);
        setCursor = glfw.getMethod("glfwSetCursor", long.class, long.class);

        Object ctx = getCurrentContext.invoke(null);
        if (!(ctx instanceof Long) || (Long) ctx == 0L) {
            return false;
        }
        window = (Long) ctx;
        handCursor = (Long) createStandardCursor.invoke(null, GLFW_POINTING_HAND);
        return handCursor != 0L;
    }
}
