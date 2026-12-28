package com.taslim.rishuwidget;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.net.Uri;
import android.os.Looper;
import android.os.PowerManager;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.provider.Settings;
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
 * warm gold). Main study text is big; controls are small symbols
 * (✓ জানি / ✗ জানি না / ⇋ flip). Settings are Ayaz-controlled online
 * via content.json; manual changes are local overrides with a reset.
 *
 * Back button/gesture order (smart-app behaviour, never instant exit
 * while an internal state is active):
 *   1. flipped card        -> unflip
 *   2. answered MCQ        -> clear the shown answer
 *   3. pinned card         -> unpin (back to rotation)
 *   4. category filter     -> back to সব
 *   5. scrolled down       -> scroll to top
 *   6. otherwise           -> exit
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

    private static volatile boolean foreground;

    /** True while this app is on screen (falling cards skip it). */
    public static boolean isForeground() {
        return foreground;
    }

    private LinearLayout root;
    private ScrollView scrollView;
    private Object backCallback;
    private String updateStatus = ""; // OnBackInvokedCallback on API 33+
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
        scrollView = scroll;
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
        if (savedInstanceState != null) {
            final int y = savedInstanceState.getInt("scroll_y", 0);
            if (y > 0) scroll.post(new Runnable() {
                @Override public void run() { scrollView.scrollTo(0, y); }
            });
        }
        registerPredictiveBack();
        FallService.startIfEnabled(this);
        maybeRequestNotificationPermission();
        render();
        refreshOnline(false);
        AutoUpdate.check(this, new AutoUpdate.Status() {
            @Override public void onStatus(String text) {
                updateStatus = text == null ? "" : text;
                render();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        foreground = true;
        FallService.startIfEnabled(this);
        render();
        handler.postDelayed(ticker, 20000L);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (scrollView != null) outState.putInt("scroll_y", scrollView.getScrollY());
    }

    @Override
    protected void onDestroy() {
        unregisterPredictiveBack();
        super.onDestroy();
    }

    // ---------------- back button / gesture ----------------

    private void registerPredictiveBack() {
        if (Build.VERSION.SDK_INT < 33) return;
        android.window.OnBackInvokedCallback callback =
                new android.window.OnBackInvokedCallback() {
                    @Override public void onBackInvoked() {
                        if (!handleBack()) finish();
                    }
                };
        backCallback = callback;
        getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
    }

    private void unregisterPredictiveBack() {
        if (Build.VERSION.SDK_INT < 33 || backCallback == null) return;
        getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(
                (android.window.OnBackInvokedCallback) backCallback);
        backCallback = null;
    }

    @Override
    public void onBackPressed() {
        if (!handleBack()) super.onBackPressed();
    }

    /** Returns true when an internal state consumed the back press. */
    private boolean handleBack() {
        ContentStore.Now now = ContentStore.now(this);
        Rotation.Item item = now.item;
        if (item.isFlippable() && ContentStore.isFlipped(this, item.id)) {
            ContentStore.clearFlip(this);
            syncWidget();
            render();
            return true;
        }
        if (item.isMcq() && ContentStore.answeredChoice(this, item.id) >= 0) {
            ContentStore.clearAnswered(this);
            syncWidget();
            render();
            return true;
        }
        if (ContentStore.isPinnedActive(this)) {
            ContentStore.clearPin(this);
            syncWidget();
            render();
            return true;
        }
        if (!ContentStore.categoryFilter(this).isEmpty()) {
            ContentStore.setCategoryFilter(this, "");
            syncWidget();
            render();
            return true;
        }
        if (scrollView != null && scrollView.getScrollY() > dp(80)) {
            scrollView.smoothScrollTo(0, 0);
            return true;
        }
        return false;
    }

    @Override
    protected void onPause() {
        super.onPause();
        foreground = false;
        handler.removeCallbacks(ticker);
    }

    /** One-time notification permission (falling-card service notice). */
    private void maybeRequestNotificationPermission() {
        if (Build.VERSION.SDK_INT < 33) return;
        if (checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                == PackageManager.PERMISSION_GRANTED) return;
        android.content.SharedPreferences prefs =
                getSharedPreferences("rishu_widget", MODE_PRIVATE);
        if (prefs.getBoolean("notif_perm_asked", false)) return;
        prefs.edit().putBoolean("notif_perm_asked", true).apply();
        requestPermissions(
                new String[]{"android.permission.POST_NOTIFICATIONS"}, 7);
    }

    /** Opens the one-time "draw over other apps" system setting. */
    private void openOverlayPermissionSettings() {
        try {
            Intent intent = new Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this,
                    "Settings থেকে Rishú Widget-কে অন্য app-এর ওপরে "
                            + "দেখানোর অনুমতি দাও",
                    Toast.LENGTH_LONG).show();
        }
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
        root.addView(text("Rishú Widget", 25, INK, true));
        TextView sub = text(now.result.scheduled
                ? "নির্দিষ্ট সময় অনুযায়ী কার্ড বদলাচ্ছে"
                : "প্রতি " + Bn.interval(effective) + " পর পর কার্ড বদলাচ্ছে"
                + (ContentStore.shuffle(this) ? " · shuffle চালু" : ""),
                12.5f, MUTED, false);
        sub.setPadding(0, dp(3), 0, dp(8));
        root.addView(sub);
        if (!updateStatus.isEmpty()) {
            TextView upd = text(updateStatus, 11.5f, GOLD, false);
            upd.setPadding(0, 0, 0, dp(8));
            root.addView(upd);
        }

        // Remote-settings indicator: Ayaz controls settings online;
        // a manual change is a local override until reset here.
        boolean local = ContentStore.hasLocalOverrides(this);
        LinearLayout settingsRow = row();
        TextView settingsState = text(local
                ? "⚙ কিছু settings ফোনে বদলানো আছে"
                : "⚙ settings অনলাইন থেকে চলছে", 11.5f,
                local ? GOLD : MUTED, false);
        settingsState.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        settingsRow.addView(settingsState);
        if (local) {
            TextView reset = chip("অনলাইন settings-এ ফিরে যাও", false, accent,
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            ContentStore.clearLocalOverrides(MainActivity.this);
                            syncWidget();
                            FallService.poke(MainActivity.this);
                            render();
                            Toast.makeText(MainActivity.this,
                                    "এখন থেকে settings অনলাইন অনুযায়ী চলবে",
                                    Toast.LENGTH_SHORT).show();
                        }
                    });
            settingsRow.addView(reset);
        }
        settingsRow.setPadding(0, 0, 0, dp(14));
        root.addView(settingsRow);
        root.addView(permissionSection(accent));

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
        stats.addView(statBox("✓", progress[0], GREEN_OK));
        stats.addView(spacer(dp(10)));
        stats.addView(statBox("✗", progress[1], RED_BAD));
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
                + (know == ContentStore.KNOW ? "  ·  ✓"
                : know == ContentStore.DONT_KNOW ? "  ·  ✗" : ""),
                11.5f, GOLD, true);
        card.addView(label);
        if (!item.infoTitle().isEmpty()) {
            TextView t = text(item.infoTitle(), 16, accent, true);
            t.setPadding(0, dp(10), 0, 0);
            card.addView(t);
        }
        TextView main = text(item.mainText(flipped),
                item.isMcq() ? 23 : 32, INK, true);
        main.setLineSpacing(0, 1.2f);
        main.setPadding(0, dp(8), 0, 0);
        card.addView(main);
        String subText = item.subText(flipped);
        if (!subText.isEmpty()) {
            TextView s = text(subText, 16, SOFT, false);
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
                11.5f, MUTED, false);
        next.setPadding(0, dp(14), 0, 0);
        card.addView(next);
        root.addView(card);
        root.addView(spacerH(dp(12)));

        // Study actions
        LinearLayout actions = row();
        actions.addView(actionButton("‹", SOFT, "আগের কার্ড", new View.OnClickListener() {
            @Override public void onClick(View v) {
                ContentStore.bumpManualOffset(MainActivity.this, -1);
                syncWidget();
                render();
            }
        }));
        actions.addView(spacer(dp(8)));
        actions.addView(actionButton("✗", RED_BAD, "জানি না", new View.OnClickListener() {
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
            actions.addView(actionButton("⇋", accent, flipped ? "সামনে" : "উল্টাও",
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            ContentStore.toggleFlip(MainActivity.this, item.id);
                            syncWidget();
                            render();
                        }
                    }));
        }
        actions.addView(spacer(dp(8)));
        actions.addView(actionButton("✓", GREEN_OK, "জানি", new View.OnClickListener() {
            @Override public void onClick(View v) {
                ContentStore.setKnowState(MainActivity.this, item.id, ContentStore.KNOW);
                ContentStore.bumpManualOffset(MainActivity.this, 1);
                syncWidget();
                render();
            }
        }));
        actions.addView(spacer(dp(8)));
        actions.addView(actionButton("›", SOFT, "পরের কার্ড", new View.OnClickListener() {
            @Override public void onClick(View v) {
                ContentStore.bumpManualOffset(MainActivity.this, 1);
                syncWidget();
                render();
            }
        }));
        root.addView(actions);

        LinearLayout refreshRow = row();
        refreshRow.setPadding(0, dp(14), 0, 0);
        refreshRow.addView(actionButton("⟳", accent, "refresh",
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
        root.addView(sectionTitle("📚 পড়া · কতক্ষণ পর পর বদলাবে"));
        int[] values = {0, 5, 10, 15, 30, 60, 180, 360, 720, 1440};
        String[] labels = {"অনলাইন অনুযায়ী", "৫ মিনিট", "১০ মিনিট", "১৫ মিনিট",
                "৩০ মিনিট", "১ ঘণ্টা", "৩ ঘণ্টা", "৬ ঘণ্টা", "১২ ঘণ্টা", "২৪ ঘণ্টা"};
        LinearLayout intervalChips = chipRow();
        int selectedInterval = ContentStore.isLocalOverride(
                this, ContentStore.SET_INTERVAL)
                ? ContentStore.intervalOverride(this) : 0;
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
        TextView smartNote = text("✗ দেওয়া কার্ড তাড়াতাড়ি আবার আসবে, "
                + "✓ দেওয়া কার্ড কম আসবে। Settings আয়াজ অনলাইন থেকেই "
                + "বদলে দিতে পারবে — তোমাকে settings-এ ঢুকতে হবে না।",
                12.5f, MUTED, false);
        smartNote.setPadding(dp(4), dp(8), dp(4), 0);
        root.addView(smartNote);

        // Falling study cards over other apps
        root.addView(sectionTitle("🍃 ভেসে পড়া কার্ড"));
        boolean fallOn = ContentStore.fallEnabled(this);
        boolean canDraw = FallService.canDrawOverlays(this);
        TextView fallNote = text(
                "অন্য app ব্যবহারের সময় (Facebook, video, chat) মাঝে মাঝে "
                        + "পাতা, বাবল, পাপড়ির মতো সুন্দর আকারে পড়ার লেখা "
                        + "ওপর থেকে ভেসে নামবে, যাতে চোখে পড়ে আর revision হয়। "
                        + "ওটাতে tap করলেও কিছু হবে না, নিচের app-এই tap কাজ করবে। এখন প্রতি "
                        + Bn.num(ContentStore.fallIntervalSeconds(this))
                        + " সেকেন্ড পর পর আসছে; সময়টা আয়াজ অনলাইন থেকে "
                        + "বদলে দিতে পারবে।",
                12.5f, MUTED, false);
        fallNote.setPadding(dp(4), 0, dp(4), dp(10));
        root.addView(fallNote);
        TextView fallValues = text("এখন: " + ContentStore.fallShape(this)
                + " · " + ContentStore.fallSize(this)
                + " · " + Bn.num(ContentStore.fallDurationSeconds(this)) + " সেকেন্ডে নামে"
                + (ContentStore.quietHours(this).isEmpty() ? ""
                        : " · রাতে বন্ধ " + ContentStore.quietHours(this))
                + " — সব আয়াজ অনলাইন থেকে বদলাতে পারবে",
                12, accent, false);
        fallValues.setPadding(dp(4), 0, dp(4), dp(10));
        root.addView(fallValues);
        LinearLayout fallChips = chipRow();
        fallChips.addView(chip("চালু", fallOn, accent, new View.OnClickListener() {
            @Override public void onClick(View v) {
                ContentStore.setFallEnabled(MainActivity.this, true);
                if (FallService.canDrawOverlays(MainActivity.this)) {
                    FallService.startIfEnabled(MainActivity.this);
                } else {
                    openOverlayPermissionSettings();
                }
                render();
            }
        }));
        fallChips.addView(chip("বন্ধ", !fallOn, accent, new View.OnClickListener() {
            @Override public void onClick(View v) {
                ContentStore.setFallEnabled(MainActivity.this, false);
                FallService.stop(MainActivity.this);
                render();
            }
        }));
        if (canDraw) {
            fallChips.addView(chip("এখনই দেখাও", false, accent,
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            FallService.dropNow(MainActivity.this);
                        }
                    }));
        }
        root.addView(scroller(fallChips));
        // Widget appearance
        root.addView(sectionTitle("✨ Widget"));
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
        root.addView(sectionTitle("🗂 সব কার্ড (" + Bn.num(now.eligible.size()) + "টা)"));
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
        root.addView(sectionTitle("📌 Widget বসানোর নিয়ম"));
        LinearLayout how = glassCard();
        how.addView(text("১. ফোনের home screen-এ খালি জায়গায় চেপে ধরে রাখো।\n"
                + "২. Widgets-এ যাও।\n"
                + "৩. Rishú Widget বেছে home screen-এ বসাও।\n"
                + "৪. টেনে বড়-ছোট করা যাবে। Widget-এর কোণার ছোট চিহ্নে "
                + "⇋ উল্টানো, ✗ জানি না, ✓ জানি আর MCQ-র উত্তর — সব করা যাবে।",
                14.5f, SOFT, false));
        root.addView(how);
    }


    // ---------------- permission checklist ----------------

    private LinearLayout permissionSection(int accent) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(sectionTitle("🔐 অনুমতি"));
        LinearLayout card = glassCard();
        TextView intro = text("একবার সবগুলো ✓ করে দিলে আর কিছু করা লাগবে না — "
                + "এরপর পড়া আর settings সব অনলাইন থেকে বদলাবে।",
                12.5f, MUTED, false);
        intro.setPadding(0, 0, 0, dp(6));
        card.addView(intro);
        card.addView(permRow("অন্য app-এর ওপরে দেখানো",
                "ভেসে পড়া পাতা/বাবলের জন্য",
                FallService.canDrawOverlays(this), accent,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        openOverlayPermissionSettings();
                    }
                }));
        card.addView(divider());
        boolean notifOk = Build.VERSION.SDK_INT < 33
                || checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                        == PackageManager.PERMISSION_GRANTED;
        card.addView(permRow("Notification",
                "ভেসে পড়া কার্ডের ছোট notice-এর জন্য", notifOk, accent,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (Build.VERSION.SDK_INT >= 33
                                && checkSelfPermission(
                                        "android.permission.POST_NOTIFICATIONS")
                                        != PackageManager.PERMISSION_GRANTED) {
                            requestPermissions(new String[]{
                                    "android.permission.POST_NOTIFICATIONS"}, 7);
                        } else {
                            openSettings(new Intent(
                                    Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE,
                                            getPackageName()));
                        }
                    }
                }));
        card.addView(divider());
        boolean installOk = Build.VERSION.SDK_INT < 26
                || getPackageManager().canRequestPackageInstalls();
        card.addView(permRow("অজানা app install",
                "Auto-update-এর জন্য (শুধু একবার Install চাপতে হবে)",
                installOk, accent, new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        openSettings(new Intent(
                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:" + getPackageName())));
                    }
                }));
        card.addView(divider());
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        boolean batteryOk = pm != null
                && pm.isIgnoringBatteryOptimizations(getPackageName());
        card.addView(permRow("Battery unrestricted",
                "Samsung যাতে ভেসে পড়া কার্ড বন্ধ না করে",
                batteryOk, accent, new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        openSettings(new Intent(
                                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:" + getPackageName())));
                    }
                }));
        card.addView(divider());
        int widgetCount = 0;
        try {
            widgetCount = AppWidgetManager.getInstance(this).getAppWidgetIds(
                    new ComponentName(this, WidgetProvider.class)).length;
        } catch (Exception e) { }
        card.addView(permRow("Widget বসানো",
                widgetCount > 0 ? "Home screen-এ বসানো আছে"
                        : "Home screen চেপে ধরে Widgets → Rishú Widget",
                widgetCount > 0, accent, null));
        wrap.addView(card);
        return wrap;
    }

    private LinearLayout permRow(String label, String why, boolean ok,
            int accent, View.OnClickListener listener) {
        LinearLayout line = row();
        line.setPadding(dp(2), dp(11), dp(2), dp(11));
        TextView status = text(ok ? "✓" : "বাকি", ok ? 17 : 12,
                ok ? GREEN_OK : GOLD, true);
        status.setWidth(dp(44));
        status.setGravity(Gravity.CENTER);
        line.addView(status);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        texts.addView(text(label, 15, INK, true));
        texts.addView(text(why, 12, MUTED, false));
        line.addView(texts);
        if (!ok && listener != null) {
            line.addView(chip("অনুমতি দাও", true, accent, listener));
        }
        return line;
    }

    private void openSettings(Intent intent) {
        try {
            startActivity(intent);
        } catch (Exception e) {
            try {
                startActivity(new Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception ignored) { }
        }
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
        int p = dp(22);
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
        TextView l = text(label, 14, color, true);
        box.setContentDescription("✓".equals(label) ? "জানি"
                : "✗".equals(label) ? "জানি না" : label);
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

    /** Small symbol pill; the word lives in the content description. */
    private TextView actionButton(String label, int color, String description,
                                  View.OnClickListener listener) {
        TextView b = text(label, 17f, color, true);
        b.setContentDescription(description);
        b.setGravity(Gravity.CENTER);
        b.setMinWidth(dp(46));
        b.setPadding(dp(14), dp(8), dp(14), dp(8));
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
