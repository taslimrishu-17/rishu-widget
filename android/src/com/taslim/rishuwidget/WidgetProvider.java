package com.taslim.rishuwidget;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.View;
import android.widget.RemoteViews;

/**
 * Liquid-glass study widget. Shows the current rotating card
 * (vocab / flashcard / MCQ / info) from the online content.json.
 * In-widget actions are small corner symbols only: ⇋ flip, MCQ option
 * tap, ✗ don't know / ✓ know, ‹ › prev/next, ⟳ refresh — the main study
 * text stays big and scrolls inside the widget when long.
 * Tapping the card text opens the app; the widget is resizable
 * to the user's chosen size (default slim 4x2, never full-screen).
 */
public class WidgetProvider extends AppWidgetProvider {

    public static final String ACTION_REFRESH = "com.taslim.rishuwidget.REFRESH";
    public static final String ACTION_NEXT = "com.taslim.rishuwidget.NEXT";
    public static final String ACTION_PREV = "com.taslim.rishuwidget.PREV";
    public static final String ACTION_FLIP = "com.taslim.rishuwidget.FLIP";
    public static final String ACTION_KNOW = "com.taslim.rishuwidget.KNOW";
    public static final String ACTION_DONTKNOW = "com.taslim.rishuwidget.DONTKNOW";
    public static final String ACTION_ANSWER = "com.taslim.rishuwidget.ANSWER";
    public static final String ACTION_TICK = "com.taslim.rishuwidget.TICK";
    public static final String EXTRA_CHOICE = "choice";

    private static final long REFETCH_MS = 30L * 60000L;
    private static final int[] OPTION_IDS = {
            R.id.widget_opt0, R.id.widget_opt1, R.id.widget_opt2, R.id.widget_opt3};
    private static final String[] OPTION_LETTERS = {"A", "B", "C", "D"};

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] appWidgetIds) {
        fetchThenUpdate(context);
    }

    /** Resized by the user: rebuild at the new size, scroll resets. */
    @Override
    public void onAppWidgetOptionsChanged(Context context,
            AppWidgetManager manager, int appWidgetId, Bundle newOptions) {
        manager.updateAppWidget(appWidgetId, buildViews(context, appWidgetId));
        manager.notifyAppWidgetViewDataChanged(appWidgetId, R.id.widget_scroll);
    }

    @Override
    public void onEnabled(Context context) {
        fetchThenUpdate(context);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (action == null) {
            super.onReceive(context, intent);
            return;
        }
        switch (action) {
            case ACTION_NEXT:
                ContentStore.bumpManualOffset(context, 1);
                updateAll(context);
                scheduleAlarms(context);
                break;
            case ACTION_PREV:
                ContentStore.bumpManualOffset(context, -1);
                updateAll(context);
                scheduleAlarms(context);
                break;
            case ACTION_FLIP: {
                ContentStore.Now now = ContentStore.now(context);
                ContentStore.toggleFlip(context, now.item.id);
                updateAll(context);
                break;
            }
            case ACTION_KNOW:
            case ACTION_DONTKNOW: {
                ContentStore.Now now = ContentStore.now(context);
                ContentStore.setKnowState(context, now.item.id,
                        ACTION_KNOW.equals(action)
                                ? ContentStore.KNOW : ContentStore.DONT_KNOW);
                ContentStore.bumpManualOffset(context, 1);
                updateAll(context);
                scheduleAlarms(context);
                break;
            }
            case ACTION_ANSWER: {
                ContentStore.Now now = ContentStore.now(context);
                if (now.item.isMcq()) {
                    int choice = intent.getIntExtra(EXTRA_CHOICE, -1);
                    if (choice >= 0 && choice < now.item.options.size()) {
                        ContentStore.answerMcq(context, now.item, choice, now.result.slot);
                    }
                }
                updateAll(context);
                break;
            }
            case ACTION_REFRESH:
            case ACTION_TICK:
                fetchThenUpdate(context);
                break;
            default:
                super.onReceive(context, intent);
                break;
        }
    }

    private void fetchThenUpdate(final Context context) {
        final PendingResult pending = goAsync();
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    ContentStore.fetch(context);
                } finally {
                    updateAll(context);
                    scheduleAlarms(context);
                    if (pending != null) pending.finish();
                }
            }
        }).start();
    }

    public static void updateAll(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        int[] ids = manager.getAppWidgetIds(
                new ComponentName(context, WidgetProvider.class));
        for (int id : ids) {
            manager.updateAppWidget(id, buildViews(context, id));
            // Reload scroll blocks for the (possibly new) card and
            // reset the in-widget scroll position to the top.
            manager.notifyAppWidgetViewDataChanged(id, R.id.widget_scroll);
        }
    }

    static RemoteViews buildViews(Context context, int appWidgetId) {
        ContentStore.Now now = ContentStore.now(context);
        Rotation.Item item = now.item;
        boolean flipped = item.isFlippable() && ContentStore.isFlipped(context, item.id);
        int answered = item.isMcq() ? ContentStore.answeredChoice(context, item.id) : -1;

        boolean black = ContentStore.textIsBlack(context);
        int mainColor = black ? 0xFF141414 : Color.WHITE;
        int softColor = black ? 0xB3141414 : 0xD9FFFFFF;
        int faintColor = black ? 0x99141414 : 0xBFFFFFFF;
        int accent = ContentStore.accentColor(context);
        // Actual size of this instance. Take the SMALLER reported
        // min/max value (see CardScrollService): overestimating the
        // height clips the study text, underestimating only makes
        // the chrome/font a little smaller.
        int widthDp = 250;
        int heightDp = 110;
        Bundle options = AppWidgetManager.getInstance(context)
                .getAppWidgetOptions(appWidgetId);
        if (options != null) {
            widthDp = smallerPositive(options,
                    AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,
                    AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, widthDp);
            heightDp = smallerPositive(options,
                    AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT,
                    AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, heightDp);
        }
        boolean compact = heightDp < 170;
        boolean strip = heightDp < 120;
        boolean tiny = heightDp < 90;
        float density = context.getResources()
                .getDisplayMetrics().density;

        RemoteViews views = new RemoteViews(
                context.getPackageName(), R.layout.widget_layout);

        int opacity = ContentStore.panelOpacity(context);
        int panel = opacity <= 0 ? R.drawable.glass_0
                : opacity <= 25 ? R.drawable.glass_25
                : opacity <= 50 ? R.drawable.glass_50 : R.drawable.glass_75;
        views.setInt(R.id.widget_root, "setBackgroundResource", panel);

        // No chrome rows: study text fills the whole widget,
        // tiny transparent symbols overlay the bottom-end corner.
        float symA = 0.7f * ContentStore.widgetSymbolAlpha(context);
        views.setTextColor(R.id.widget_refresh,
                withAlpha(black ? 0x141414 : 0xFFFFFF, 0.55f * symA));

        // Scrollable study text (long cards scroll in-widget).
        Intent scrollIntent = new Intent(context, CardScrollService.class);
        scrollIntent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId);
        scrollIntent.setData(Uri.parse(
                scrollIntent.toUri(Intent.URI_INTENT_SCHEME)));
        views.setRemoteAdapter(R.id.widget_scroll, scrollIntent);
        views.setEmptyView(R.id.widget_scroll, R.id.widget_scroll_empty);
        // Bottom padding inside the scroll area so the last line
        // can scroll clear of the overlay symbols (and MCQ row).
        int topPad = tiny ? 10 : strip ? 14 : compact ? 20 : 28;
        views.setViewPadding(R.id.widget_scroll,
                dp(density, 16), dp(density, topPad), dp(density, 16),
                dp(density, item.isMcq() ? 76 : 34));

        float btnSp = tiny ? 10.5f : strip ? 11f : 11.5f;
        int btnPadH = dp(density, 7);
        int btnPadV = dp(density, 4);
        int[] btnIds = {R.id.widget_prev, R.id.widget_dontknow,
                R.id.widget_flip, R.id.widget_know, R.id.widget_next,
                R.id.widget_refresh};
        for (int id : btnIds) {
            views.setTextViewTextSize(id,
                    TypedValue.COMPLEX_UNIT_SP, btnSp);
            views.setViewPadding(id, btnPadH, btnPadV, btnPadH, btnPadV);
        }

        // MCQ options: compact overlay row, tappable, green/red.
        views.setViewVisibility(R.id.widget_options,
                item.isMcq() ? View.VISIBLE : View.GONE);
        if (item.isMcq()) {
            for (int i = 0; i < OPTION_IDS.length; i++) {
                if (i < item.options.size()) {
                    views.setViewVisibility(OPTION_IDS[i], View.VISIBLE);
                    views.setTextViewText(OPTION_IDS[i],
                            OPTION_LETTERS[i] + ". " + item.options.get(i));
                    int bg = R.drawable.option_bg;
                    if (answered >= 0 && i == item.answerIndex) bg = R.drawable.option_correct;
                    else if (answered == i) bg = R.drawable.option_wrong;
                    views.setInt(OPTION_IDS[i], "setBackgroundResource", bg);
                    views.setTextColor(OPTION_IDS[i], Color.WHITE);
                    views.setTextViewTextSize(OPTION_IDS[i],
                            TypedValue.COMPLEX_UNIT_SP,
                            strip ? 10.5f : 11.5f);
                    views.setViewPadding(OPTION_IDS[i], dp(density, 4),
                            dp(density, 4), dp(density, 4),
                            dp(density, 4));
                    Intent answer = new Intent(context, WidgetProvider.class);
                    answer.setAction(ACTION_ANSWER);
                    answer.putExtra(EXTRA_CHOICE, i);
                    views.setOnClickPendingIntent(OPTION_IDS[i],
                            PendingIntent.getBroadcast(context, 30 + i, answer,
                                    PendingIntent.FLAG_UPDATE_CURRENT
                                            | PendingIntent.FLAG_IMMUTABLE));
                } else {
                    views.setViewVisibility(OPTION_IDS[i], View.INVISIBLE);
                }
            }
        }

        views.setViewVisibility(R.id.widget_flip,
                item.isFlippable() ? View.VISIBLE : View.GONE);
        views.setTextViewText(R.id.widget_flip, "⇋");
        views.setTextColor(R.id.widget_flip,
                withAlpha(accent & 0x00FFFFFF, symA));
        views.setTextViewText(R.id.widget_know, "✓");
        views.setTextColor(R.id.widget_know, withAlpha(0x7FE0A8, symA));
        views.setContentDescription(R.id.widget_know, "Know");
        views.setTextViewText(R.id.widget_dontknow, "✗");
        views.setTextColor(R.id.widget_dontknow, withAlpha(0xFF9D94, symA));
        views.setContentDescription(R.id.widget_dontknow, "Don't know");
        views.setContentDescription(R.id.widget_flip, flipped ? "Front" : "Flip");
        views.setContentDescription(R.id.widget_prev, "Previous card");
        views.setContentDescription(R.id.widget_next, "Next card");
        views.setContentDescription(R.id.widget_refresh, "Refresh");
        views.setTextColor(R.id.widget_prev,
                withAlpha(black ? 0x141414 : 0xFFFFFF, symA));
        views.setTextColor(R.id.widget_next,
                withAlpha(black ? 0x141414 : 0xFFFFFF, symA));

        Intent open = new Intent(context, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPi = PendingIntent.getActivity(context, 10, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        // Tap on scroll text opens the app; drag scrolls (template +
        // fill-in intents from CardScrollService).
        views.setPendingIntentTemplate(R.id.widget_scroll, openPi);

        views.setOnClickPendingIntent(R.id.widget_refresh,
                broadcastPi(context, ACTION_REFRESH, 11));
        views.setOnClickPendingIntent(R.id.widget_next,
                broadcastPi(context, ACTION_NEXT, 12));
        views.setOnClickPendingIntent(R.id.widget_prev,
                broadcastPi(context, ACTION_PREV, 13));
        views.setOnClickPendingIntent(R.id.widget_flip,
                broadcastPi(context, ACTION_FLIP, 14));
        views.setOnClickPendingIntent(R.id.widget_know,
                broadcastPi(context, ACTION_KNOW, 15));
        views.setOnClickPendingIntent(R.id.widget_dontknow,
                broadcastPi(context, ACTION_DONTKNOW, 16));
        return views;
    }

    static int withAlpha(int rgb, float alpha) {
        float a = alpha < 0f ? 0f : alpha > 1f ? 1f : alpha;
        return (Math.round(a * 255f) << 24) | (rgb & 0x00FFFFFF);
    }

    private static int smallerPositive(Bundle options, String a,
            String b, int fallback) {
        int va = options.getInt(a, 0);
        int vb = options.getInt(b, 0);
        if (va > 0 && vb > 0) return Math.min(va, vb);
        if (va > 0) return va;
        if (vb > 0) return vb;
        return fallback;
    }

    private static int dp(float density, int dp) {
        return Math.round(dp * density);
    }

    private static PendingIntent broadcastPi(Context context, String action, int code) {
        Intent intent = new Intent(context, WidgetProvider.class);
        intent.setAction(action);
        return PendingIntent.getBroadcast(context, code, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** Inexact alarms only: next rotation + periodic refetch. */
    public static void scheduleAlarms(Context context) {
        AlarmManager alarms =
                (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarms == null) return;
        ContentStore.Now now = ContentStore.now(context);
        long t = System.currentTimeMillis();
        if (ContentStore.rotationEnabled(context)
                && !ContentStore.inQuietHoursNow(context)) {
            long tickAt = Math.max(now.result.nextChangeMs + 1500L, t + 60000L);
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, tickAt,
                    broadcastPi(context, ACTION_TICK, 21));
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t + REFETCH_MS,
                broadcastPi(context, ACTION_REFRESH, 22));
    }
}
