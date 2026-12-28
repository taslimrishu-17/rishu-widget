package com.taslim.rishuwidget;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.util.TypedValue;
import android.view.View;
import android.widget.RemoteViews;

/**
 * Liquid-glass study widget. Shows the current rotating card
 * (vocab / flashcard / MCQ / info) from the online content.json.
 * In-widget actions are small corner symbols only: ⇋ flip, MCQ option
 * tap, ✗ জানি না / ✓ জানি, ‹ › prev/next, ⟳ refresh — the main study
 * text stays big. Tapping the card text opens the app.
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
            manager.updateAppWidget(id, buildViews(context));
        }
    }

    static RemoteViews buildViews(Context context) {
        ContentStore.Now now = ContentStore.now(context);
        Rotation.Item item = now.item;
        boolean flipped = item.isFlippable() && ContentStore.isFlipped(context, item.id);
        int answered = item.isMcq() ? ContentStore.answeredChoice(context, item.id) : -1;

        boolean black = ContentStore.textIsBlack(context);
        int mainColor = black ? 0xFF141414 : Color.WHITE;
        int softColor = black ? 0xB3141414 : 0xD9FFFFFF;
        int faintColor = black ? 0x99141414 : 0xBFFFFFFF;
        int accent = ContentStore.accentColor(context);
        String size = ContentStore.textSize(context);
        float mainSp = "S".equals(size) ? 22f : "L".equals(size) ? 36f : 30f;
        float subSp = "S".equals(size) ? 13f : "L".equals(size) ? 17f : 15f;
        if (item.isMcq()) mainSp = Math.min(mainSp, 23f);

        RemoteViews views = new RemoteViews(
                context.getPackageName(), R.layout.widget_layout);

        int opacity = ContentStore.panelOpacity(context);
        int panel = opacity <= 0 ? R.drawable.glass_0
                : opacity <= 25 ? R.drawable.glass_25
                : opacity <= 50 ? R.drawable.glass_50 : R.drawable.glass_75;
        views.setInt(R.id.widget_root, "setBackgroundResource", panel);

        int know = ContentStore.knowState(context, item.id);
        String label = item.label()
                + (know == ContentStore.KNOW ? "  ·  ✓"
                : know == ContentStore.DONT_KNOW ? "  ·  ✗" : "");
        views.setTextViewText(R.id.widget_label, label);
        views.setTextColor(R.id.widget_label, 0xFFE8B06D);
        views.setTextViewText(R.id.widget_pos,
                Bn.num(now.result.displayPos) + "/" + Bn.num(now.result.displayTotal));
        views.setTextColor(R.id.widget_pos, faintColor);
        views.setTextColor(R.id.widget_refresh, softColor);

        String infoTitle = item.infoTitle();
        views.setViewVisibility(R.id.widget_title,
                infoTitle.isEmpty() ? View.GONE : View.VISIBLE);
        views.setTextViewText(R.id.widget_title, infoTitle);
        views.setTextColor(R.id.widget_title, accent);

        views.setTextViewText(R.id.widget_main, item.mainText(flipped));
        views.setTextColor(R.id.widget_main, mainColor);
        views.setTextViewTextSize(R.id.widget_main, TypedValue.COMPLEX_UNIT_SP, mainSp);

        String sub = item.subText(flipped);
        if (item.isMcq() && answered >= 0) {
            boolean correct = answered == item.answerIndex;
            sub = (correct ? "✓ সঠিক!" : "✗ ভুল — সঠিক: "
                    + OPTION_LETTERS[item.answerIndex] + ". "
                    + item.options.get(item.answerIndex))
                    + (item.explanation.isEmpty() ? "" : "\n" + item.explanation);
        }
        views.setViewVisibility(R.id.widget_sub,
                sub.isEmpty() ? View.GONE : View.VISIBLE);
        views.setTextViewText(R.id.widget_sub, sub);
        views.setTextColor(R.id.widget_sub, softColor);
        views.setTextViewTextSize(R.id.widget_sub, TypedValue.COMPLEX_UNIT_SP, subSp);

        // MCQ options (2x2), tappable, instant green/red feedback.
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
        views.setTextColor(R.id.widget_flip, accent);
        views.setTextViewText(R.id.widget_know, "✓");
        views.setTextColor(R.id.widget_know, 0xFF7FE0A8);
        views.setContentDescription(R.id.widget_know, "জানি");
        views.setTextViewText(R.id.widget_dontknow, "✗");
        views.setTextColor(R.id.widget_dontknow, 0xFFFF9D94);
        views.setContentDescription(R.id.widget_dontknow, "জানি না");
        views.setContentDescription(R.id.widget_flip, flipped ? "সামনে" : "উল্টাও");
        views.setContentDescription(R.id.widget_prev, "আগের কার্ড");
        views.setContentDescription(R.id.widget_next, "পরের কার্ড");
        views.setContentDescription(R.id.widget_refresh, "refresh");
        views.setTextColor(R.id.widget_prev, softColor);
        views.setTextColor(R.id.widget_next, softColor);

        views.setTextViewText(R.id.widget_footer,
                "পরেরটা " + Bn.time(now.result.nextChangeMs));
        views.setTextColor(R.id.widget_footer, faintColor);

        Intent open = new Intent(context, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPi = PendingIntent.getActivity(context, 10, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        views.setOnClickPendingIntent(R.id.widget_label, openPi);
        views.setOnClickPendingIntent(R.id.widget_main, openPi);
        views.setOnClickPendingIntent(R.id.widget_sub, openPi);
        views.setOnClickPendingIntent(R.id.widget_title, openPi);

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
        long tickAt = Math.max(now.result.nextChangeMs + 1500L, t + 60000L);
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, tickAt,
                broadcastPi(context, ACTION_TICK, 21));
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t + REFETCH_MS,
                broadcastPi(context, ACTION_REFRESH, 22));
    }
}
