package com.taslim.rishuwidget;

import java.util.ArrayList;
import java.util.List;

/**
 * Splits a card's main/sub text into scrollable blocks for the widget
 * ListView. A single ListView item taller than the widget cannot be
 * scrolled within itself, so long paragraphs are chunked at sentence
 * or word boundaries into pieces that fit the visible area; the
 * factory passes chunk sizes derived from the widget's actual size
 * and the chosen text size. No text is dropped or truncated:
 * joining the blocks of one kind reproduces the original words.
 */
public final class TextSplit {

    public static final int MAIN = 0;
    public static final int SUB = 1;

    public static final class Block {
        public final String text;
        public final int kind;

        Block(String text, int kind) {
            this.text = text;
            this.kind = kind;
        }
    }

    private TextSplit() {}

    public static List<Block> blocks(String main, String sub) {
        return blocks(main, sub, 90, 180);
    }

    public static List<Block> blocks(String main, String sub,
                                     int mainMaxChars, int subMaxChars) {
        List<Block> out = new ArrayList<>();
        splitInto(out, main, MAIN, Math.max(20, mainMaxChars));
        splitInto(out, sub, SUB, Math.max(30, subMaxChars));
        return out;
    }

    private static void splitInto(List<Block> out, String text,
                                  int kind, int maxChars) {
        if (text == null) return;
        String[] paragraphs = text.split("\n", -1);
        for (String paragraph : paragraphs) {
            String rest = paragraph.trim();
            while (!rest.isEmpty()) {
                if (rest.length() <= maxChars) {
                    out.add(new Block(rest, kind));
                    break;
                }
                int cut = findCut(rest, maxChars);
                String piece = rest.substring(0, cut).trim();
                if (!piece.isEmpty()) out.add(new Block(piece, kind));
                rest = rest.substring(cut).trim();
            }
        }
    }

    /**
     * Best break point at or before maxChars: prefer the end of a
     * sentence in the second half, else the last space, else a hard
     * cut (single very long word), never splitting a surrogate pair.
     */
    static int findCut(String s, int maxChars) {
        int limit = Math.min(maxChars, s.length());
        int floor = limit / 2;
        for (int i = limit - 1; i >= floor; i--) {
            char c = s.charAt(i);
            if (c == '.' || c == '।' || c == '!' || c == '?' || c == ';') {
                return i + 1;
            }
        }
        for (int i = limit - 1; i >= floor; i--) {
            if (Character.isWhitespace(s.charAt(i))) return i;
        }
        int cut = limit;
        if (cut > 1 && Character.isHighSurrogate(s.charAt(cut - 1))) cut--;
        return Math.max(1, cut);
    }
}
