package com.taslim.rishuwidget;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/**
 * Pure card + rotation logic shared by the widget and the app.
 * Mirrored (simplified) in index.html.
 *
 * Card types: "vocab", "flashcard", "mcq", "info" (title/body fallback).
 *
 * Scheduled mode: if any eligible item has a "time", only timed items
 * rotate; current = latest time <= now today, else last of previous day.
 *
 * Interval mode: slot = floor(epochMinutes / interval) + manualOffset.
 * Smart weights expand the pool (জানি না = 3, অজানা = 2, জানি = 1) so
 * don't-know cards repeat sooner and known cards appear less often.
 * Shuffle reshuffles the pool deterministically each cycle.
 */
public final class Rotation {

    public static final class Item {
        public String id = "";
        public String type = "info";
        public String category = "";
        public String title = "";
        public String body = "";
        public String word = "";
        public String meaning = "";
        public String synonym = "";
        public String antonym = "";
        public String example = "";
        public String front = "";
        public String back = "";
        public String question = "";
        public List<String> options = new ArrayList<>();
        public int answerIndex = -1;
        public String explanation = "";
        /** Minutes after midnight, or -1. */
        public int timeMinutes = -1;

        public boolean isMcq() {
            return "mcq".equals(type) && options.size() >= 2 && answerIndex >= 0;
        }

        public boolean isFlippable() {
            return "vocab".equals(type) || "flashcard".equals(type);
        }

        /** Small label above the card. */
        public String label() {
            if (!category.isEmpty()) return category;
            if ("vocab".equals(type)) return "Vocabulary";
            if ("flashcard".equals(type)) return "Flashcard";
            if ("mcq".equals(type)) return "MCQ";
            return title.isEmpty() ? "তথ্য" : title;
        }

        /** Main large text for the given side. */
        public String mainText(boolean flipped) {
            if ("vocab".equals(type)) {
                return flipped ? meaning : word;
            }
            if ("flashcard".equals(type)) {
                return flipped ? back : front;
            }
            if ("mcq".equals(type)) {
                return question;
            }
            return body.isEmpty() ? title : body;
        }

        /** Secondary text under the main text (may be empty). */
        public String subText(boolean flipped) {
            if ("vocab".equals(type)) {
                if (!flipped) return "মানে দেখতে ⇋";
                StringBuilder b = new StringBuilder();
                b.append(word);
                if (!synonym.isEmpty()) b.append("\nSynonym: ").append(synonym);
                if (!antonym.isEmpty()) b.append("\nAntonym: ").append(antonym);
                if (!example.isEmpty()) b.append("\n").append(example);
                return b.toString();
            }
            if ("flashcard".equals(type)) {
                return flipped ? "" : "উত্তর দেখতে ⇋";
            }
            if ("info".equals(type) && !title.isEmpty() && !body.isEmpty()) {
                return "";
            }
            return "";
        }

        /**
         * Sub text including MCQ answer feedback once answered
         * (answered = chosen option index, -1 = not answered).
         * Shared by the widget provider and its scroll service.
         */
        public String subTextWithAnswer(boolean flipped, int answered) {
            if (isMcq() && answered >= 0) {
                String[] letters = {"A", "B", "C", "D"};
                boolean correct = answered == answerIndex;
                return (correct ? "✓ সঠিক!" : "✗ ভুল — সঠিক: "
                        + letters[answerIndex] + ". " + options.get(answerIndex))
                        + (explanation.isEmpty() ? "" : "\n" + explanation);
            }
            return subText(flipped);
        }

        /** Title line for info cards (empty for other types). */
        public String infoTitle() {
            return "info".equals(type) ? title : "";
        }
    }

    public static final class Result {
        /** Index into the eligible items list passed to compute(). */
        public final int index;
        public final int displayPos;
        public final int displayTotal;
        public final long nextChangeMs;
        public final boolean scheduled;
        /** Current interval slot (for per-slot state), -1 in scheduled mode. */
        public final long slot;

        Result(int index, int displayPos, int displayTotal,
               long nextChangeMs, boolean scheduled, long slot) {
            this.index = index;
            this.displayPos = displayPos;
            this.displayTotal = displayTotal;
            this.nextChangeMs = nextChangeMs;
            this.scheduled = scheduled;
            this.slot = slot;
        }
    }

    private Rotation() {}

    public static int effectiveInterval(int contentIntervalMinutes, int overrideMinutes) {
        if (overrideMinutes > 0) return overrideMinutes;
        if (contentIntervalMinutes >= 1 && contentIntervalMinutes <= 10080) {
            return contentIntervalMinutes;
        }
        return 15;
    }

    /**
     * @param weights parallel to items: 3 = জানি না, 2 = অজানা, 1 = জানি
     */
    public static Result compute(final List<Item> items, List<Integer> weights,
                                 boolean shuffle, int intervalMinutes,
                                 int manualOffset, long manualOffsetSetMs, long nowMs) {
        if (items == null || items.isEmpty()) {
            return new Result(0, 1, 1, nowMs + 15L * 60000L, false, 0);
        }

        List<Integer> timed = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).timeMinutes >= 0) timed.add(i);
        }

        if (!timed.isEmpty()) {
            Collections.sort(timed, new Comparator<Integer>() {
                @Override public int compare(Integer a, Integer b) {
                    return items.get(a).timeMinutes - items.get(b).timeMinutes;
                }
            });
            Calendar cal = Calendar.getInstance();
            cal.setTimeInMillis(nowMs);
            int nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);

            int rank = timed.size() - 1;
            for (int r = 0; r < timed.size(); r++) {
                if (items.get(timed.get(r)).timeMinutes <= nowMin) rank = r;
            }
            long nextChange = -1;
            for (int idx : timed) {
                long t = atTimeToday(nowMs, items.get(idx).timeMinutes);
                if (t > nowMs) { nextChange = t; break; }
            }
            if (nextChange < 0) {
                nextChange = atTimeToday(nowMs, items.get(timed.get(0)).timeMinutes)
                        + 24L * 3600000L;
            }
            int offset = manualOffset;
            if (offset != 0 && manualOffsetSetMs > 0) {
                long lastBoundary = atTimeToday(nowMs, items.get(timed.get(rank)).timeMinutes);
                if (lastBoundary > nowMs) lastBoundary -= 24L * 3600000L;
                if (manualOffsetSetMs < lastBoundary) offset = 0;
            }
            int shownRank = mod(rank + offset, timed.size());
            return new Result(timed.get(shownRank), shownRank + 1, timed.size(),
                    nextChange, true, -1);
        }

        int interval = intervalMinutes >= 1 ? intervalMinutes : 15;
        long epochMinutes = Math.floorDiv(nowMs, 60000L);
        long baseSlot = Math.floorDiv(epochMinutes, (long) interval);
        long slot = baseSlot + manualOffset;
        long nextChange = (baseSlot + 1) * (long) interval * 60000L;

        List<Integer> pool = buildPool(items.size(), weights, shuffle, slot);
        int pos = (int) Math.floorMod(slot, (long) pool.size());
        int index = pool.get(pos);
        return new Result(index, index + 1, items.size(), nextChange, false, slot);
    }

    /**
     * Weighted pool of item indices. Shuffle: seeded by cycle so every
     * device/refresh agrees within a cycle and the order changes next
     * cycle. No shuffle: occurrences spread evenly by (k+0.5)/weight.
     */
    static List<Integer> buildPool(int count, List<Integer> weights,
                                   boolean shuffle, long slot) {
        List<Integer> pool = new ArrayList<>();
        List<Double> keys = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            int w = weights != null && i < weights.size() && weights.get(i) != null
                    ? Math.max(1, Math.min(3, weights.get(i))) : 2;
            for (int k = 0; k < w; k++) {
                pool.add(i);
                keys.add((k + 0.5) / w);
            }
        }
        if (shuffle) {
            long cycle = Math.floorDiv(slot, (long) pool.size());
            Collections.shuffle(pool, new Random(cycle * 2654435761L + count));
        } else {
            List<Integer> order = new ArrayList<>();
            for (int i = 0; i < pool.size(); i++) order.add(i);
            final List<Integer> poolRef = pool;
            final List<Double> keysRef = keys;
            Collections.sort(order, new Comparator<Integer>() {
                @Override public int compare(Integer a, Integer b) {
                    int c = Double.compare(keysRef.get(a), keysRef.get(b));
                    return c != 0 ? c : poolRef.get(a) - poolRef.get(b);
                }
            });
            List<Integer> sorted = new ArrayList<>();
            for (int o : order) sorted.add(pool.get(o));
            pool = sorted;
        }
        return pool;
    }

    private static long atTimeToday(long nowMs, int minutesAfterMidnight) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(nowMs);
        cal.set(Calendar.HOUR_OF_DAY, minutesAfterMidnight / 60);
        cal.set(Calendar.MINUTE, minutesAfterMidnight % 60);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        return cal.getTimeInMillis();
    }

    private static int mod(int a, int n) {
        int r = a % n;
        return r < 0 ? r + n : r;
    }
}
