package com.taslim.rishuwidget;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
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
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Rishú Widget — study cards that keep catching the eye.
 * Dark liquid-glass UI matched to his wallpaper (near-black, sky blue,
 * warm gold). Main study text is big; controls are small symbols
 * (✓ know / ✗ don't know / ⇋ flip). Settings are Ayaz-controlled online
 * via content.json; manual changes are local overrides with a reset.
 *
 * Back button/gesture order (smart-app behaviour, never instant exit
 * while an internal state is active):
 *   1. flipped card        -> unflip
 *   2. answered MCQ        -> clear the shown answer
 *   3. pinned card         -> unpin (back to rotation)
 *   4. category filter     -> back to All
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
    // Aurora Glass (chosen settings design): deep navy-black with soft
    // sky-blue glow, translucent navy cards, thin sky outline.
    private static final int SKY = 0xFF8FCBF2;
    private static final int NAVY_DEEP = 0xFF080C18;
    private static final int CARD_FILL = 0xD91E3250;
    private static final int CARD_STROKE = 0x668FCBF2;
    private static final int DARK_TEXT = 0xFF0A0F19;

    private static volatile boolean foreground;

    /** True while this app is on screen (falling cards skip it). */
    public static boolean isForeground() {
        return foreground;
    }

    private LinearLayout root;
    private ScrollView scrollView;
    /** Settings sections currently expanded (Aurora Glass cards). */
    private final Set<String> expandedSections = new HashSet<String>();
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
        scroll.setFillViewport(true);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(30), dp(20), dp(40));
        scroll.addView(root);
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(NAVY_DEEP);
        frame.addView(new AuroraView());
        frame.addView(scroll, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(frame);
        if (savedInstanceState != null) {
            ArrayList<String> expanded =
                    savedInstanceState.getStringArrayList("expanded_sections");
            if (expanded != null) expandedSections.addAll(expanded);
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
        outState.putStringArrayList("expanded_sections",
                new ArrayList<String>(expandedSections));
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
                    "Allow Rishú Widget to display over other apps in Settings",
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

        // Header (Aurora Glass)
        root.addView(text("Rishú Widget", 34, INK, true));
        TextView settingsHead = text("Settings", 22, SKY, false);
        settingsHead.setPadding(0, dp(2), 0, dp(4));
        root.addView(settingsHead);
        TextView sub = text(now.result.scheduled
                ? "Cards change at scheduled times"
                : "Cards change every " + Bn.interval(effective)
                + (ContentStore.shuffle(this) ? " · shuffle on" : ""),
                12.5f, MUTED, false);
        sub.setPadding(0, dp(2), 0, dp(8));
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
                ? "⚙ Some settings were changed on this phone"
                : "⚙ Settings are controlled online", 11.5f,
                local ? GOLD : MUTED, false);
        settingsState.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        settingsRow.addView(settingsState);
        settingsRow.setPadding(0, 0, 0, dp(14));
        root.addView(settingsRow);

        // Category sets
        List<String> categories = now.content.categories();
        if (!categories.isEmpty()) {
            LinearLayout chips = chipRow();
            String filter = ContentStore.categoryFilter(this);
            chips.addView(chip("All", filter.isEmpty(), accent, new View.OnClickListener() {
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
        stats.addView(statBox("Left", progress[2], accent));
        root.addView(stats);
        if (ContentStore.mcqAttempts(this) > 0) {
            TextView score = text("MCQ score: " + Bn.num(ContentStore.mcqCorrect(this))
                    + " / " + Bn.num(ContentStore.mcqAttempts(this)) + " correct",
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
                TextView feedback = text((correct ? "✓ Correct!" : "✗ Wrong")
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

        TextView next = text("Next card " + Bn.time(now.result.nextChangeMs),
                11.5f, MUTED, false);
        next.setPadding(0, dp(14), 0, 0);
        card.addView(next);
        root.addView(card);
        root.addView(spacerH(dp(12)));

        // Study actions
        LinearLayout actions = row();
        actions.addView(actionButton("‹", SOFT, "Previous card", new View.OnClickListener() {
            @Override public void onClick(View v) {
                ContentStore.bumpManualOffset(MainActivity.this, -1);
                syncWidget();
                render();
            }
        }));
        actions.addView(spacer(dp(8)));
        actions.addView(actionButton("✗", RED_BAD, "Don't know", new View.OnClickListener() {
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
            actions.addView(actionButton("⇋", accent, flipped ? "Front" : "Flip",
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            ContentStore.toggleFlip(MainActivity.this, item.id);
                            syncWidget();
                            render();
                        }
                    }));
        }
        actions.addView(spacer(dp(8)));
        actions.addView(actionButton("✓", GREEN_OK, "Know", new View.OnClickListener() {
            @Override public void onClick(View v) {
                ContentStore.setKnowState(MainActivity.this, item.id, ContentStore.KNOW);
                ContentStore.bumpManualOffset(MainActivity.this, 1);
                syncWidget();
                render();
            }
        }));
        actions.addView(spacer(dp(8)));
        actions.addView(actionButton("›", SOFT, "Next card", new View.OnClickListener() {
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
                ? "  Not fetched from online yet"
                : "  Last updated: " + Bn.dateTime(fetched), 12, MUTED, false);
        refreshRow.addView(updated);
        root.addView(refreshRow);

        // Settings sections (Aurora Glass cards)
        root.addView(spacerH(dp(26)));
        root.addView(sectionCard("permissions", "🔐", "Permissions",
                permissionSubtitle(), permissionBody(accent)));

        // Interval + shuffle
        LinearLayout studyBody = sectionBody();
        // Interval + shuffle
        int[] values = {0, 5, 10, 15, 30, 60, 180, 360, 720, 1440};
        String[] labels = {"Online setting", "5 min", "10 min", "15 min",
                "30 min", "1 hr", "3 hr", "6 hr", "12 hr", "24 hr"};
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
        studyBody.addView(scroller(intervalChips));
        LinearLayout shuffleRow = chipRow();
        shuffleRow.setPadding(0, dp(8), 0, 0);
        shuffleRow.addView(chip("Shuffle on", ContentStore.shuffle(this), accent,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        ContentStore.setShuffle(MainActivity.this, true);
                        syncWidget();
                        render();
                    }
                }));
        shuffleRow.addView(chip("In order", !ContentStore.shuffle(this), accent,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        ContentStore.setShuffle(MainActivity.this, false);
                        syncWidget();
                        render();
                    }
                }));
        studyBody.addView(shuffleRow);
        TextView smartNote = text("Cards marked ✗ come back sooner; "
                + "cards marked ✓ come back less often. Ayaz can change "
                + "settings online — you never need to open settings.",
                12.5f, MUTED, false);
        smartNote.setPadding(dp(4), dp(8), dp(4), 0);
        studyBody.addView(smartNote);

        root.addView(sectionCard("study", "📚", "Study",
                (ContentStore.categoryFilter(this).isEmpty() ? "All"
                        : ContentStore.categoryFilter(this))
                        + " · " + Bn.interval(effective), studyBody));

        // Falling study cards over other apps
        LinearLayout fallBody = sectionBody();
        // Falling study cards over other apps
        boolean fallOn = ContentStore.fallEnabled(this);
        boolean canDraw = FallService.canDrawOverlays(this);
        TextView fallNote = text(
                "While you use other apps (Facebook, video, chat), study "
                        + "text occasionally floats down from the top in a small "
                        + "message bubble, so it catches your eye for revision. "
                        + "Tapping it does nothing — taps go to the app underneath. Now every "
                        + Bn.num(ContentStore.fallIntervalSeconds(this))
                        + " seconds; Ayaz can change the timing online.",
                12.5f, MUTED, false);
        fallNote.setPadding(dp(4), 0, dp(4), dp(10));
        fallBody.addView(fallNote);
        TextView fallValues = text("Now: " + ContentStore.fallShape(this)
                + " · " + ContentStore.fallSize(this)
                + " · " + Bn.num(ContentStore.fallDurationSeconds(this)) + "s fall"
                + (ContentStore.quietHours(this).isEmpty() ? ""
                        : " · quiet " + ContentStore.quietHours(this))
                + " — Ayaz can change all of this online",
                12, accent, false);
        fallValues.setPadding(dp(4), 0, dp(4), dp(10));
        fallBody.addView(fallValues);
        LinearLayout fallChips = chipRow();
        fallChips.addView(chip("On", fallOn, accent, new View.OnClickListener() {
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
        fallChips.addView(chip("Off", !fallOn, accent, new View.OnClickListener() {
            @Override public void onClick(View v) {
                ContentStore.setFallEnabled(MainActivity.this, false);
                FallService.stop(MainActivity.this);
                render();
            }
        }));
        if (canDraw) {
            fallChips.addView(chip("Show now", false, accent,
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            FallService.dropNow(MainActivity.this);
                        }
                    }));
        }
        fallBody.addView(scroller(fallChips));
        root.addView(sectionCard("falling", "🍃", "Falling Cards",
                (fallOn ? "On" : "Off") + " · every "
                        + Bn.num(ContentStore.fallIntervalSeconds(this)) + " sec",
                fallBody));

        // Widget appearance
        LinearLayout widgetBody = sectionBody();
        // Widget appearance
        widgetBody.addView(miniLabel("Colour (matched to your wallpaper)"));
        String[][] accents = {{"wallpaper", "Wallpaper blue"}, {"gold", "Gold"},
                {"mint", "Mint"}, {"violet", "Violet"}, {"rose", "Rose"}};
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
        widgetBody.addView(scroller(accentChips));

        widgetBody.addView(miniLabel("Glass panel density"));
        int[] opacities = {0, 25, 50, 75};
        String[] opacityLabels = {"0% clear", "Light", "Medium", "Dense"};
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
        widgetBody.addView(opacityChips);

        widgetBody.addView(miniLabel("Text colour and size"));
        LinearLayout textChips = chipRow();
        boolean black = ContentStore.textIsBlack(this);
        textChips.addView(chip("White text", !black, accent, new View.OnClickListener() {
            @Override public void onClick(View v) {
                ContentStore.setTextBlack(MainActivity.this, false);
                syncWidget();
                render();
            }
        }));
        textChips.addView(chip("Black text", black, accent, new View.OnClickListener() {
            @Override public void onClick(View v) {
                ContentStore.setTextBlack(MainActivity.this, true);
                syncWidget();
                render();
            }
        }));
        String size = ContentStore.textSize(this);
        String[][] sizes = {{"S", "Small"}, {"M", "Medium"}, {"L", "Large"}};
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
        widgetBody.addView(scroller(textChips));

        root.addView(sectionCard("widget", "✨", "Widget",
                opacitySubtitle() + " · " + accentSubtitle(), widgetBody));

        // All cards in the current set
        LinearLayout cardsBody = sectionBody();
        // All cards in the current set
        LinearLayout list = sectionBody();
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
            String back = !cardItem.mainText(true).equals(cardItem.mainText(false))
                    ? cardItem.mainText(true)
                    : cardItem.isMcq() && cardItem.answerIndex >= 0
                    ? "Correct: " + cardItem.options.get(cardItem.answerIndex) : "";
            if (!back.isEmpty()) texts.addView(text(back, 13, MUTED, false));
            line.addView(texts);
            if (cardItem.id.equals(item.id)) {
                line.addView(text("Now", 12, accent, true));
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
        cardsBody.addView(list);

        root.addView(sectionCard("cards", "🗂", "All Cards",
                Bn.num(now.eligible.size()) + " cards", cardsBody));

        // Widget instructions
        LinearLayout howBody = sectionBody();
        // Widget instructions
        howBody.addView(text("1. Long-press an empty spot on your home screen.\n"
                + "2. Tap Widgets.\n"
                + "3. Choose Rishú Widget and place it on the home screen.\n"
                + "4. Drag to resize. The small corner symbols do everything: "
                + "✗ don't know, ✓ know, and MCQ answers. Meaning shows automatically.",
                14.5f, SOFT, false));
        root.addView(sectionCard("how", "📌", "How to add the widget",
                "Home screen · Widgets · Rishú Widget", howBody));

        // Full-width sky pill (Aurora Glass)
        TextView backOnline = text("Back to online settings", 17, DARK_TEXT, true);
        backOnline.setGravity(Gravity.CENTER);
        backOnline.setPadding(dp(20), dp(16), dp(20), dp(16));
        backOnline.setBackground(rounded(SKY, 0, 999));
        LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        pillLp.setMargins(0, dp(6), 0, 0);
        backOnline.setLayoutParams(pillLp);
        backOnline.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                ContentStore.clearLocalOverrides(MainActivity.this);
                syncWidget();
                FallService.poke(MainActivity.this);
                render();
                Toast.makeText(MainActivity.this,
                        "Settings now follow the online settings",
                        Toast.LENGTH_SHORT).show();
            }
        });
        root.addView(backOnline);
    }


    // ---------------- permission checklist ----------------

    private LinearLayout permissionBody(int accent) {
        LinearLayout card = sectionBody();
        TextView intro = text("Allow all of these once and you never need to "
                + "touch them again — study content and settings then change online.",
                12.5f, MUTED, false);
        intro.setPadding(0, 0, 0, dp(6));
        card.addView(intro);
        card.addView(permRow("Display over other apps",
                "For the falling message-bubble cards",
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
                "For the small falling-cards notice", notifOk, accent,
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
        card.addView(permRow("Install unknown apps",
                "For auto-update (one Install tap only)",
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
                "So Samsung does not stop the falling cards",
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
        card.addView(permRow("Widget placed",
                widgetCount > 0 ? "Placed on the home screen"
                        : "Long-press home screen → Widgets → Rishú Widget",
                widgetCount > 0, accent, null));
        return card;
    }

    private int widgetCount() {
        try {
            return AppWidgetManager.getInstance(this).getAppWidgetIds(
                    new ComponentName(this, WidgetProvider.class)).length;
        } catch (Exception e) {
            return 0;
        }
    }

    private String permissionSubtitle() {
        int ok = 0;
        if (FallService.canDrawOverlays(this)) ok++;
        if (Build.VERSION.SDK_INT < 33
                || checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                        == PackageManager.PERMISSION_GRANTED) ok++;
        if (Build.VERSION.SDK_INT < 26
                || getPackageManager().canRequestPackageInstalls()) ok++;
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null && pm.isIgnoringBatteryOptimizations(getPackageName())) ok++;
        if (widgetCount() > 0) ok++;
        return Bn.num(ok) + " / 5 allowed";
    }

    private String opacitySubtitle() {
        int o = ContentStore.panelOpacity(this);
        return o == 0 ? "Transparent" : o == 25 ? "Light glass"
                : o == 75 ? "Dense glass" : "Medium glass";
    }

    private String accentSubtitle() {
        String a = ContentStore.accent(this);
        return "gold".equals(a) ? "Gold" : "mint".equals(a) ? "Mint"
                : "violet".equals(a) ? "Violet" : "rose".equals(a) ? "Rose"
                : "Sky blue";
    }

    private LinearLayout permRow(String label, String why, boolean ok,
            int accent, View.OnClickListener listener) {
        LinearLayout line = row();
        line.setPadding(dp(2), dp(11), dp(2), dp(11));
        TextView status = text(ok ? "Allowed" : "Pending", 11,
                ok ? GREEN_OK : GOLD, true);
        status.setWidth(dp(64));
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
            line.addView(chip("Allow", true, accent, listener));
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
                                    ok ? "Updated"
                                            : "No internet — keeping the previous cards",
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
        t.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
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
        c.setBackground(rounded(CARD_FILL, CARD_STROKE, 28));
        int p = dp(22);
        c.setPadding(p, p, p, p);
        return c;
    }

    private LinearLayout statBox(String label, int count, int color) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackground(rounded(CARD_FILL, CARD_STROKE, 20));
        box.setPadding(dp(8), dp(12), dp(8), dp(12));
        box.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView n = text(Bn.num(count), 20, color, true);
        n.setGravity(Gravity.CENTER);
        box.addView(n);
        TextView l = text(label, 14, color, true);
        box.setContentDescription("✓".equals(label) ? "Know"
                : "✗".equals(label) ? "Don't know" : label);
        l.setGravity(Gravity.CENTER);
        box.addView(l);
        return box;
    }


    private LinearLayout sectionBody() {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        return b;
    }

    /** Aurora Glass settings card: sky icon chip, white title, sky
     *  subtitle/status, chevron; tap header to expand/collapse. */
    private LinearLayout sectionCard(final String id, String icon,
            String title, String subtitle, LinearLayout body) {
        final boolean expanded = expandedSections.contains(id);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(rounded(CARD_FILL, CARD_STROKE, 28));
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(14));
        card.setLayoutParams(lp);

        LinearLayout header = row();
        TextView chipIcon = text(icon, 19, DARK_TEXT, true);
        chipIcon.setGravity(Gravity.CENTER);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(SKY);
        chipIcon.setBackground(circle);
        chipIcon.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        header.addView(chipIcon);
        header.addView(spacer(dp(14)));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        texts.addView(text(title, 19, INK, true));
        texts.addView(text(subtitle, 14, SKY, false));
        header.addView(texts);
        TextView chevron = text(expanded ? "⌄" : "›", 30, SKY, true);
        chevron.setGravity(Gravity.CENTER);
        chevron.setPadding(dp(8), 0, dp(2), 0);
        header.addView(chevron);
        header.setContentDescription(title + (expanded ? ", collapse" : ", expand"));
        header.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (expandedSections.contains(id)) {
                    expandedSections.remove(id);
                } else {
                    expandedSections.add(id);
                }
                render();
            }
        });
        card.addView(header);
        if (expanded) {
            body.setPadding(0, dp(14), 0, dp(2));
            card.addView(body);
        }
        return card;
    }

    /** Deep navy background with soft sky-blue aurora glow blobs. */
    private class AuroraView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        AuroraView() {
            super(MainActivity.this);
            setLayoutParams(new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT));
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            canvas.drawColor(NAVY_DEEP);
            float w = getWidth();
            float h = getHeight();
            blob(canvas, w * 0.08f, h * 0.02f, w * 0.85f, 0x668FCBF2);
            blob(canvas, w * 0.95f, h * 0.22f, w * 0.70f, 0x4D5E9FD8);
            blob(canvas, w * 0.15f, h * 0.55f, w * 0.65f, 0x338FCBF2);
            blob(canvas, w * 0.90f, h * 0.88f, w * 0.75f, 0x2EE8B06D);
        }

        private void blob(Canvas canvas, float cx, float cy, float r, int color) {
            paint.setShader(new RadialGradient(cx, cy, r,
                    color, 0x00000000, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, r, paint);
            paint.setShader(null);
        }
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
