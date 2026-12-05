package com.mfn233.mfnabout;

import java.util.ArrayList;
import java.util.List;

/**
 * 把一行文本里的链接标记解析出来。
 *
 * 语法：
 *   [[文字|https://example.com]]   渲染「文字」，可点击
 *   [[https://example.com]]        渲染网址本身，可点击
 *   [[文字]]                       原样显示（没有网址）
 *   [[文字|ftp://x]]               原样显示（只认 http / https）
 *   未闭合的 [[文字                 原样显示
 *
 * 关键约定：**标记只影响"能不能点"，不影响外观**。
 * 文字的颜色、粗细全部由编写者用 & 代码决定，这里不加下划线也不改色。
 */
final class LinkText {

    /** 显示文本 + 其中的可点击区间 */
    static final class Parsed {
        final String display;
        final List<Link> links;

        Parsed(String display, List<Link> links) {
            this.display = display;
            this.links = links;
        }
    }

    /** start / end 是 display 里的字符下标（不含 end） */
    static final class Link {
        final int start;
        final int end;
        final String url;

        Link(int start, int end, String url) {
            this.start = start;
            this.end = end;
            this.url = url;
        }
    }

    private LinkText() {
    }

    static Parsed parse(String raw) {
        if (raw == null) {
            return new Parsed("", new ArrayList<Link>());
        }
        StringBuilder out = new StringBuilder();
        List<Link> links = new ArrayList<Link>();
        int i = 0;
        while (i < raw.length()) {
            int open = raw.indexOf("[[", i);
            if (open < 0) {
                out.append(raw, i, raw.length());
                break;
            }
            // [[ 之前的普通文本
            out.append(raw, i, open);
            int close = raw.indexOf("]]", open + 2);
            if (close < 0) {
                // 未闭合：剩下的原样保留，不吞字
                out.append(raw, open, raw.length());
                break;
            }
            String inner = raw.substring(open + 2, close);
            String label;
            String url;
            int bar = inner.indexOf('|');
            if (bar >= 0) {
                label = inner.substring(0, bar);
                url = inner.substring(bar + 1).trim();
            } else {
                label = inner;
                url = inner.trim();
            }
            boolean okUrl = isHttp(url) && !label.trim().isEmpty();
            if (okUrl) {
                int start = out.length();
                out.append(label);
                links.add(new Link(start, out.length(), url));
            } else {
                // 不是合法链接：整段原样显示，当作普通文字
                out.append("[[").append(inner).append("]]");
            }
            i = close + 2;
        }
        return new Parsed(out.toString(), links);
    }

    private static boolean isHttp(String url) {
        if (url == null) {
            return false;
        }
        String u = url.toLowerCase();
        return u.startsWith("http://") || u.startsWith("https://");
    }

    /** & 代码 → § 代码；长度不变，所以字符下标可以直接沿用 */
    static String colorize(String s) {
        return s == null ? "" : s.replace('&', '\u00a7');
    }
}
