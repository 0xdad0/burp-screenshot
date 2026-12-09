package shot.core;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;

/**
 * Minimal XML/HTML indenter with source-position tracking (same contract as JsonFmt.pretty: src[i] = input index of
 * output char i, -1 for inserted whitespace). Not a validator: raw-text elements (script, style, pre, textarea) and
 * comments/CDATA are copied verbatim, void elements do not indent. Returns null when the text does not look like markup.
 */
public final class MarkupFmt {
    private MarkupFmt() {}

    private static final Set<String> VOID = Set.of("area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "source", "track", "wbr");
    private static final Set<String> RAW = Set.of("script", "style", "pre", "textarea");

    public static boolean looksLikeMarkup(String t) {
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (!Character.isWhitespace(c) && c != '﻿') return c == '<' && t.indexOf('>', i) > i;
        }
        return false;
    }

    public static JsonFmt.Pretty pretty(String in) {
        try {
            return new P(in).run();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static final class P {
        final String in;
        final StringBuilder out = new StringBuilder();
        int[] src = new int[256];
        int n, depth;

        P(String in) { this.in = in; }

        void emit(char c, int from) {
            if (n == src.length) src = Arrays.copyOf(src, n * 2);
            src[n++] = from;
            out.append(c);
        }

        void copy(int a, int b) { for (int k = a; k < b; k++) emit(in.charAt(k), k); }

        void line() {
            if (n > 0 && out.charAt(n - 1) != '\n') emit('\n', -1);
            for (int k = 0; k < depth * 2; k++) emit(' ', -1);
        }

        JsonFmt.Pretty run() {
            int i = 0, len = in.length();
            boolean inline = false; // last token was an opening tag followed directly by text: keep text and close tag on its line
            while (i < len) {
                if (in.charAt(i) != '<') { // text node
                    int e = in.indexOf('<', i);
                    if (e < 0) e = len;
                    int a = i, b = e;
                    while (a < b && Character.isWhitespace(in.charAt(a))) a++;
                    while (b > a && Character.isWhitespace(in.charAt(b - 1))) b--;
                    if (a < b) {
                        if (!inline) line();
                        copy(a, b);
                        inline = true;
                    }
                    i = e;
                    continue;
                }
                int gt;
                if (in.startsWith("<!--", i)) gt = idx("-->", i + 4, 3);
                else if (in.startsWith("<![CDATA[", i)) gt = idx("]]>", i + 9, 3);
                else gt = tagEnd(i);
                String tag = in.substring(i, gt);
                boolean closing = tag.startsWith("</");
                String name = name(tag);
                boolean self = tag.endsWith("/>") || tag.startsWith("<!") || tag.startsWith("<?") || VOID.contains(name);
                if (closing) {
                    depth = Math.max(0, depth - 1);
                    if (!inline) line();
                    inline = false;
                } else {
                    line();
                    inline = false;
                }
                copy(i, gt);
                i = gt;
                if (!closing && !self) {
                    if (RAW.contains(name)) { // verbatim up to the closing tag
                        int c = indexIgnoreCase("</" + name, i);
                        if (c < 0) c = len;
                        copy(i, c);
                        i = c;
                        if (c < len) {
                            int ce = tagEnd(c);
                            copy(c, ce);
                            i = ce;
                        }
                    } else {
                        depth++;
                        inline = true; // set; a following tag resets it (see above), text keeps it on the same line
                        if (i < len && in.charAt(i) == '<') inline = false;
                    }
                }
            }
            return new JsonFmt.Pretty(out.toString(), Arrays.copyOf(src, n));
        }

        int idx(String s, int from, int add) {
            int k = in.indexOf(s, from);
            if (k < 0) throw new IllegalArgumentException("unterminated");
            return k + add;
        }

        /** End (exclusive) of the tag starting at i, skipping quoted attribute values. */
        int tagEnd(int i) {
            char q = 0;
            for (int k = i + 1; k < in.length(); k++) {
                char c = in.charAt(k);
                if (q != 0) { if (c == q) q = 0; }
                else if (c == '"' || c == '\'') q = c;
                else if (c == '>') return k + 1;
            }
            throw new IllegalArgumentException("unterminated tag");
        }

        int indexIgnoreCase(String needle, int from) {
            int max = in.length() - needle.length();
            for (int k = from; k <= max; k++) if (in.regionMatches(true, k, needle, 0, needle.length())) return k;
            return -1;
        }

        static String name(String tag) {
            int a = tag.startsWith("</") ? 2 : 1, b = a;
            while (b < tag.length() && (Character.isLetterOrDigit(tag.charAt(b)) || tag.charAt(b) == '-' || tag.charAt(b) == ':')) b++;
            return tag.substring(a, b).toLowerCase(Locale.ROOT);
        }
    }
}
