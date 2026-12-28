package com.taslim.rishuwidget;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * Rishú Widget — study cards that keep catching the eye.
 * Dark liquid-glass UI matched to his wallpaper (near-black, sky blue,
 * warm gold). Current card with flip / MCQ answering, জানি / জানি না,
 * category sets, progress, rotation + widget appearance settings.
 */
public class MainActivity extends Activity {

    private static final int INK = 0xFFFFFFFF;
    private static final int SOFT = 0xD9FFFFFF;
    private static final int MUTED = 0xA6FFFFFF;
    private static final int GOLD = 0xFFE8B06D;
    private static final int GREEN_OK = 0xFF7FE0A8;
    private static final int RED_BAD = 0xFFFF9D94;
    private static final int GLASS = 0x14FFFFFF;
    private static final int GLASS_STRONG = 0x1FFFFFFF;
    private static final int STROKE = 0x408FCBF2;

    private LinearLayout root;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            render();
            handler.postDelayed(this, 20000L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ScrollView scroll = new ScrollView(this);
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF05070D, 0xFF0A1424, 0xFF120E08, 0xFF05070D});
        scroll.setBackground(bg);
        scroll.setFillViewport(true);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(30), dp(20), dp(40));
        scroll.addView(root);
        setContentView(scroll);
        render();
        refreshOnline(false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
        handler.postDelayed(ticker, 20000L);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(ticker);
    }

    private void syncWidget() {
        WidgetProvider.updateAll(this);
        WidgetProvider.scheduleAlarms(this);
    }

    // ---------------- rendering ----------------

    private void render() {
        if (root == null) return;
        root.removeAllViews();
        final int accent = ContentStore.accentColor(this);
        final ContentStore.Now now = ContentStore.now(this);
        final Rotation.Item item = now.item;
        boolean flipped = item.isFlippable() && ContentStore.isFlipped(this, item.id);
        int answered = item.isMcq() ? ContentStore.answeredChoice(this, item.id) : -1;
        int effective = Rotation.effectiveInterval(
                now.content.intervalMinutes, ContentStore.intervalOverride(this));

        // Header
        root.addView(text("Rishú Widget", 27, INK, true));
        TextView sub = text(now.result.scheduled
                ? "নির্দিষ্ট সময় অনুযায়ী কার্ড বদলাচ্ছে"
                : "প্রতি " + Bn.interval(effective) + " পর পর কার্ড বদলাচ্ছে"
                + (ContentStore.shuffle(this) ? " · shuffle চালু" : ""),
                13.5f, MUTED, false);
        sub.setPadding(0, dp(3), 0, dp(16));
        root.addView(sub);

        // Category sets
        List<String> categories = now.content.categories();
        if (!categories.isEmpty()) {
            LinearLayout chips = chipRow();
            String filter = ContentStore.categoryFilter(this);
            chips.addView(chip("সব", filter.isEmpty(), accent, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    ContentStore.setCategoryFilter(MainActivity.this, "");
                    syncWidget();
                    render();
                }
            }));
            for (final String cat : categories) {
                chips.addView(chip(cat, cat.equals(filter), accent,
                        new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                ContentStore.setCategoryFilter(MainActivity.this, cat);
                                syncWidget();
                                render();
                            }
                        }));
            }
            root.addView(scroller(chips));
            root.addView(spacerH(dp(14)));
        }

        // Progress
        int[] progress = ContentStore.progress(this, now.eligible);
        LinearLayout stats = row();
        stats.addView(statBox("জানি", progress[0], GREEN_OK));
        stats.addView(spacer(dp(10)));
        stats.addView(statBox("জানি না", progress[1], RED_BAD));
        stats.addView(spacer(dp(10)));
        stats.addView(statBox("বাকি", progress[2], accent));
        root.addView(stats);
        if (ContentStore.mcqAttempts(this) > 0) {
            TextView score = text("MCQ score: " + Bn.num(ContentStore.mcqCorrect(this))
                    + " / " + Bn.num(ContentStore.mcqAttempts(this)) + " সঠিক",
                    13, MUTED, false);
            score.setPadding(dp(4), dp(8), dp(4), 0);
            root.addView(score);
        }
        root.addView(spacerH(dp(16)));

        // Current card
        LinearLayout card = glassCard();
        int know = ContentStore.knowState(this, item.id);
        TextView label = text(item.label()
                + "  ·  " + Bn.num(now.result.displayPos) + "/"
                + Bn.num(now.result.displayTotal)
                + (know == ContentStore.KNOW ? "  ·  জানি ✓"
                : know == ContentStore.DONT_KNOW ? "  ·  জানি না" : ""),
                12.5f, GOLD, true);
        card.addView(label);
        if (!item.infoTitle().isEmpty()) {
            TextView t = text(item.infoTitle(), 16, accent, true);
            t.setPadding(0, dp(10), 0, 0);
            card.addView(t);
        }
        TextView main = text(item.mainText(flipped),
                item.isMcq() ? 21 : 27, INK, true);
        main.setLineSpacing(0, 1.2f);
        main.setPadding(0, dp(8), 0, 0);
        card.addView(main);
        String subText = item.subText(flipped);
        if (!subText.isEmpty()) {
            TextView s = text(subText, 15, SOFT, false);
            s.setPadding(0, dp(8), 0, 0);
            card.addView(s);
        }

        if (item.isMcq()) {
            card.addView(spacerH(dp(14)));
            String[] letters = {"A", "B", "C", "D", "E", "F"};
            for (int i = 0; i < item.options.size(); i++) {
                final int choice = i;
                int bgColor = GLASS;
                int stroke = STROKE;
                if (answered >= 0 && i == item.answerIndex) {
                    bgColor = 0xCC1E7A4C;
                    stroke = GREEN_OK;
                } else if (answered == i) {
                    bgColor = 0xCCB3261E;
                    stroke = RED_BAD;
                }
                TextView opt = text(letters[i] + ".  " + item.options.get(i),
                        16, INK, true);
                opt.setPadding(dp(16), dp(13), dp(16), dp(13));
                opt.setBackground(rounded(bgColor, stroke, 16));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.setMargins(0, 0, 0, dp(8));
                opt.setLayoutParams(lp);
                opt.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        ContentStore.answerMcq(MainActivity.this, item, choice,
                                now.result.slot);
                        syncWidget();
                        render();
                    }
                });
                card.addView(opt);
            }
            if (answered >= 0) {
                boolean correct = answered == item.answerIndex;
                TextView feedback = text((correct ? "✓ সঠিক!" : "✗ ভুল হয়েছে")
                        + (item.explanation.isEmpty() ? "" : "\n" + item.explanation),
                        14.5f, correct ? GREEN_OK : RED_BAD, false);
                feedback.setPadding(dp(2), dp(4), dp(2), 0);
                card.addView(feedback);
            }
        }

        if (item.isFlippable()) {
            card.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    ContentStore.toggleFlip(MainActivity.this, item.id);
                    syncWidget();
                    render();
                }
            });
        }

        TextView next = text("পরের কার্ড " + Bn.time(now.result.nextChangeMs),
                12.5f, MUTED, false);
        next.setPadding(0, dp(14), 0, 0);
        card.addView(next);
        root.addView(card);
        root.addView(spacerH(dp(12)));

        // Study actions
        LinearLayout actions = row();
        actions.addView(actionButton("‹", SOFT, new View.OnClickListener() {
            @Override public void onClick(View v) {
                ContentStore.bumpManualOffset(MainActivity.this, -1);
                syncWidget();
                render();
            }
        }));
        actions.addView(spacer(dp(8)));
        actions.addView(actionButton("জানি না", RED_BAD, new View.OnClickListener() {
            @Override public void onClick(View v) {
                ContentStore.setKnowState(MainActivity.this, item.id,
                        ContentStore.DONT_KNOW);
                ContentStore.bumpManualOffset(MainActivity.this, 1);
                syncWidget();
                render();
            }
        }));
        if (item.isFlippable()) {
            actions.addView(spacer(dp(8)));
            actions.addView(actionButton(flipped ? "সামনে ⇋" : "উল্টাও ⇋", accent,
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            ContentStore.toggleFlip(MainActivity.this, item.id);
                            syncWidget();
                            render();
                        }
                    }));
        }
        actions.addView(spacer(dp(8)));
        actions.addView(actionButton("জানি ✓", GREEN_OK, new View.OnClickListener() {
            @Override public void onClick(View v) {
                ContentStore.setKnowState(MainActivity.this, item.id, ContentStore.KNOW);
                ContentStore.bumpManualOffset(MainActivity.this, 1);
                syncWidget();
                render();
            }
        }));
        actions.addView(spacer(dp(8)));
        actions.addView(actionButton("›", SOFT, new View.OnClickListener() {
            @Override public void onClick(View v) {
                ContentStore.bumpManualOffset(MainActivity.this, 1);
                syncWidget();
                render();
            }
        }));
        root.addView(actions);

        LinearLayout refreshRow = row();
        refreshRow.setPadding(0, dp(14), 0, 0);
        refreshRow.addView(actionButton("⟳ এখনই refresh", accent,
                new View.OnClickListener() {
                    @Override public void onClick(View v) { refreshOnline(true); }
                }));
        long fetched = ContentStore.lastFetchedAt(this);
        TextView updated = text(fetched == 0
                ? "  অনলাইন থেকে এখনো আনা হয়নি"
                : "  শেষ আপডেট: " + Bn.dateTime(fetched), 12, MUTED, false);
        refreshRow.addView(updated);
        root.addView(refreshRow);

        // Interval + shuffle
        root.addView(sectionTitle("কতক্ষণ পর পর বদলাবে"));
        int[] values = {0, 5, 10, 15, 30, 60, 180, 360, 720, 1440};
        String[] labels = {"অনলাইন অনুযায়ী", "৫ মিনিট", "১০ মিনিট", "১৫ মিনিট",
                "৩০ মিনিট", "১ ঘণ্টা", "৩ ঘণ্টা", "৬ ঘণ্টা", "১২ ঘণ্টা", "২৪ ঘণ্টা"};
        LinearLayout intervalChips = chipRow();
        int selectedInterval = ContentStore.intervalOverride(this);
        for (int i = 0; i < values.length; i++) {
            final int value = values[i];
            intervalChips.addView(chip(labels[i], selectedInterval == value, accent,
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            ContentStore.setIntervalOverride(MainActivity.this, value);
                            syncWidget();
                            render();
                        }
                    }));
        }
        root.addView(scroller(intervalChips));
        LinearLayout shuffleRow = chipRow();
        shuffleRow.setPadding(0, dp(8), 0, 0);
        shuffleRow.addView(chip("Shuffle চালু", ContentStore.shuffle(this), accent,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        ContentStore.setShuffle(MainActivity.this, true);
                        syncWidget();
                        render();
                    }
                }));
        shuffleRow.addView(chip("সিরিয়াল অনুযায়ী", !ContentStore.shuffle(this), accent,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        ContentStore.setShuffle(MainActivity.this, false);
                        syncWidget();
                        render();
                    }
                }));
        root.addView(shuffleRow);
        TextView smartNote = text("জানি না বলা কার্ড তাড়াতাড়ি আবার আসবে, "
                + "জানি বলা কার্ড কম আসবে।", 12.5f, MUTED, false);
        smartNote.setPadding(dp(4), dp(8), dp(4), 0);
        root.addView(smartNote);

        // Widget appearance
        root.addView(sectionTitle("Widget-এর চেহারা"));
        root.addView(miniLabel("রঙ (wallpaper-এর সাথে মিলিয়ে)"));
        String[][] accents = {{"wallpaper", "Wallpaper নীল"}, {"gold", "সোনালি"},
                {"mint", "Mint"}, {"violet", "বেগুনি"}, {"rose", "গোলাপি"}};
        LinearLayout accentChips = chipRow();
        for (String[] a : accents) {
            final String value = a[0];
            accentChips.addView(chip(a[1], value.equals(ContentStore.accent(this)),
                    accent, new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            ContentStore.setAccent(MainActivity.this, value);
                            syncWidget();
                            render();
                        }
                    }));
        }
        root.addView(scroller(accentChips));

        root.addView(miniLabel("Glass panel কতটা ঘন"));
        int[] opacities = {0, 25, 50, 75};
        String[] opacityLabels = {"০% স্বচ্ছ", "হালকা", "মাঝারি", "ঘন"};
        LinearLayout opacityChips = chipRow();
        for (int i = 0; i < opacities.length; i++) {
            final int value = opacities[i];
            opacityChips.addView(chip(opacityLabels[i],
                    ContentStore.panelOpacity(this) == value, accent,
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            ContentStore.setPanelOpacity(MainActivity.this, value);
                            syncWidget();
                            render();
                        }
                    }));
        }
        root.addView(opacityChips);

        root.addView(miniLabel("লেখার রঙ ও আকার"));
        LinearLayout textChips = chipRow();
        boolean black = ContentStore.textIsBlack(this);
        textChips.addView(chip("সাদা লেখা", !black, accent, new View.OnClickListener() {
            @Override public void onClick(View v) {
                ContentStore.setTextBlack(MainActivity.this, false);
                syncWidget();
                render();
            }
        }));
        textChips.addView(chip("কালো লেখা", black, accent, new View.OnClickListener() {
            @Override public void onClick(View v) {
                ContentStore.setTextBlack(MainActivity.this, true);
                syncWidget();
                render();
            }
        }));
        String size = ContentStore.textSize(this);
        String[][] sizes = {{"S", "ছোট"}, {"M", "মাঝারি"}, {"L", "বড়"}};
        for (String[] s : sizes) {
            final String value = s[0];
            textChips.addView(chip(s[1], value.equals(size), accent,
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            ContentStore.setTextSize(MainActivity.this, value);
                            syncWidget();
                            render();
                        }
                    }));
        }
        root.addView(scroller(textChips));

        // All cards in the current set
        root.addView(sectionTitle("সব কার্ড (" + Bn.num(now.eligible.size()) + "টা)"));
        LinearLayout list = glassCard();
        for (int i = 0; i < now.eligible.size(); i++) {
            final Rotation.Item cardItem = now.eligible.get(i);
            if (i > 0) list.addView(divider());
            LinearLayout line = row();
            line.setPadding(dp(2), dp(11), dp(2), dp(11));
            int state = ContentStore.knowState(this, cardItem.id);
            TextView mark = text(state == ContentStore.KNOW ? "✓"
                    : state == ContentStore.DONT_KNOW ? "✗" : Bn.num(i + 1), 14,
                    state == ContentStore.KNOW ? GREEN_OK
                            : state == ContentStore.DONT_KNOW ? RED_BAD : MUTED, true);
            mark.setWidth(dp(32));
            line.addView(mark);
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setLayoutParams(new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            texts.addView(text(cardItem.label(), 11.5f, GOLD, true));
            texts.addView(text(cardItem.mainText(false), 15.5f, INK,
                    cardItem.id.equals(item.id)));
            String back = cardItem.isFlippable() ? cardItem.mainText(true)
                    : cardItem.isMcq() && cardItem.answerIndex >= 0
                    ? "সঠিক: " + cardItem.options.get(cardItem.answerIndex) : "";
            if (!back.isEmpty()) texts.addView(text(back, 13, MUTED, false));
            line.addView(texts);
            if (cardItem.id.equals(item.id)) {
                line.addView(text("এখন", 12, accent, true));
            }
            line.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    ContentStore.pin(MainActivity.this, cardItem.id,
                            now.result.nextChangeMs);
                    ContentStore.clearFlip(MainActivity.this);
                    syncWidget();
                    render();
                }
            });
            list.addView(line);
        }
        root.addView(list);

        // Widget instructions
        root.addView(sectionTitle("Widget বসানোর নিয়ম"));
        LinearLayout how = glassCard();
        how.addView(text("১. ফোনের home screen-এ খালি জায়গায় চেপে ধরে রাখো।\n"
                + "২. Widgets-এ যাও।\n"
                + "৩. Rishú Widget বেছে home screen-এ বসাও।\n"
                + "৪. টেনে বড়-ছোট করা যাবে। Widget-এর ভেতরেই উল্টানো, "
                + "MCQ-র উত্তর আর জানি/জানি না — সব করা যাবে।", 14.5f, SOFT, false));
        root.addView(how);
    }

    private void refreshOnline(final boolean announce) {
        new Thread(new Runnable() {
            @Override public void run() {
                final boolean ok = ContentStore.fetch(MainActivity.this);
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        syncWidget();
                        render();
                        if (announce) {
                            Toast.makeText(MainActivity.this,
                                    ok ? "আপডেট হয়ে গেছে"
                                            : "ইন্টারনেট পাওয়া যাচ্ছে না, আগের কার্ডই আছে",
                                    Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            }
        }).start();
    }

    // ---------------- view helpers ----------------

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setLineSpacing(0, 1.3f);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private GradientDrawable rounded(int fill, int stroke, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radiusDp));
        if (stroke != 0) g.setStroke(Math.max(1, dp(1)), stroke);
        return g;
    }

    private LinearLayout glassCard() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(rounded(GLASS, STROKE, 24));
        int p = dp(18);
        c.setPadding(p, p, p, p);
        return c;
    }

    private LinearLayout statBox(String label, int count, int color) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackground(rounded(GLASS, STROKE, 18));
        box.setPadding(dp(8), dp(12), dp(8), dp(12));
        box.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView n = text(Bn.num(count), 20, color, true);
        n.setGravity(Gravity.CENTER);
        box.addView(n);
        TextView l = text(label, 12, MUTED, false);
        l.setGravity(Gravity.CENTER);
        box.addView(l);
        return box;
    }

    private TextView sectionTitle(String s) {
        TextView t = text(s, 16, INK, true);
        t.setPadding(dp(4), dp(26), dp(4), dp(10));
        return t;
    }

    private TextView miniLabel(String s) {
        TextView t = text(s, 12.5f, MUTED, false);
        t.setPadding(dp(4), dp(12), dp(4), dp(8));
        return t;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    private View spacer(int width) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(width, 1));
        return v;
    }

    private View spacerH(int height) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, height));
        return v;
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(0x1FFFFFFF);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));
        return v;
    }

    private TextView actionButton(String label, int color, View.OnClickListener listener) {
        TextView b = text(label, 14.5f, color, true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(15), dp(11), dp(15), dp(11));
        b.setBackground(rounded(GLASS_STRONG, STROKE, 999));
        b.setOnClickListener(listener);
        return b;
    }

    private LinearLayout chipRow() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        return r;
    }

    private HorizontalScrollView scroller(View child) {
        HorizontalScrollView s = new HorizontalScrollView(this);
        s.setHorizontalScrollBarEnabled(false);
        s.addView(child);
        return s;
    }

    private TextView chip(String label, boolean selected, int accent,
                          View.OnClickListener listener) {
        TextView c = text(label, 13.5f, selected ? 0xFF05070D : SOFT, true);
        c.setGravity(Gravity.CENTER);
        c.setPadding(dp(15), dp(9), dp(15), dp(9));
        c.setBackground(selected
                ? rounded(accent, 0, 999)
                : rounded(GLASS, STROKE, 999));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd(dp(8));
        c.setLayoutParams(lp);
        c.setOnClickListener(listener);
        return c;
    }
}
