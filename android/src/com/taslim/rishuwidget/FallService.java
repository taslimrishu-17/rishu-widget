package com.taslim.rishuwidget;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.LinearInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Falling study cards: every fallIntervalSeconds (remote setting,
 * default 60s) a small liquid-glass bubble/card with short study text
 * drops from the top of the screen over whatever app is in use —
 * Facebook, video, chat — in rotating pretty styles (bubble sway,
 * bounce, leaf flutter, parachute), 1 card at a time (sometimes 2),
 * never a constant rain. Purely visual: FLAG_NOT_TOUCHABLE, so every
 * tap passes through to the app underneath. Pauses while the screen
 * is off or the phone is locked, and inside Rishú Widget itself.
 *
 * A foreground service (specialUse type, minimal low-importance
 * notification) keeps it alive on Samsung; a plain background service
 * would be killed quickly. Needs the one-time "draw over other apps"
 * permission. No wakelock is held.
 */
public class FallService extends Service {

    public static final String ACTION_DROP_NOW =
            "com.taslim.rishuwidget.FALL_DROP_NOW";
    public static final String ACTION_POKE =
            "com.taslim.rishuwidget.FALL_POKE";

    private static final int NOTIF_ID = 42;
    private static final String CHANNEL_ID = "falling_cards";
    private static final long REFETCH_MS = 30L * 60000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Random random = new Random();
    private final List<View> activeViews = new ArrayList<>();
    private final List<ValueAnimator> activeAnimators = new ArrayList<>();
    private WindowManager windowManager;
    private String lastCardId = "";
    private boolean screenReceiverRegistered;

    private final Runnable cycle = new Runnable() {
        @Override public void run() { runCycle(false); }
    };

    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                handler.removeCallbacks(cycle);
                clearActiveCards();
            } else if (Intent.ACTION_SCREEN_ON.equals(action)) {
                scheduleNext(15000L);
            }
        }
    };

    // ---------------- start / stop helpers ----------------

    public static boolean canDrawOverlays(Context ctx) {
        return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(ctx);
    }

    /** Starts the service when enabled + permission granted. Safe to call often. */
    public static void startIfEnabled(Context ctx) {
        if (!ContentStore.fallEnabled(ctx) || !canDrawOverlays(ctx)) return;
        try {
            Intent intent = new Intent(ctx, FallService.class);
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(intent);
            else ctx.startService(intent);
        } catch (Exception e) {
            // Background FGS start not allowed right now (Android 12+);
            // it will start next time the app opens or after reboot.
        }
    }

    /** Re-read remote settings now (call from foreground, e.g. app refresh). */
    public static void poke(Context ctx) {
        if (!ContentStore.fallEnabled(ctx)) {
            stop(ctx);
            return;
        }
        if (!canDrawOverlays(ctx)) return;
        try {
            Intent intent = new Intent(ctx, FallService.class)
                    .setAction(ACTION_POKE);
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(intent);
            else ctx.startService(intent);
        } catch (Exception e) {
            // see startIfEnabled
        }
    }

    /** One immediate falling card (in-app "এখনই দেখাও" test button). */
    public static void dropNow(Context ctx) {
        if (!canDrawOverlays(ctx)) return;
        try {
            Intent intent = new Intent(ctx, FallService.class)
                    .setAction(ACTION_DROP_NOW);
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(intent);
            else ctx.startService(intent);
        } catch (Exception e) {
            // see startIfEnabled
        }
    }

    public static void stop(Context ctx) {
        try {
            ctx.stopService(new Intent(ctx, FallService.class));
        } catch (Exception e) {
            // already stopped
        }
    }

    // ---------------- service lifecycle ----------------

    @Override
    public void onCreate() {
        super.onCreate();
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        startForegroundWithNotification();
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        registerReceiver(screenReceiver, filter);
        screenReceiverRegistered = true;
        maybeRefetch();
        // First card soon after starting, so he sees it works.
        scheduleNext(8000L);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_DROP_NOW.equals(action)) {
            handler.postDelayed(new Runnable() {
                @Override public void run() { dropCards(true); }
            }, 1200L);
        } else if (ACTION_POKE.equals(action)) {
            if (!ContentStore.fallEnabled(this) || !canDrawOverlays(this)) {
                stopSelf();
                return START_NOT_STICKY;
            }
            maybeRefetch();
            scheduleNext(ContentStore.fallIntervalSeconds(this) * 1000L);
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        clearActiveCards();
        if (screenReceiverRegistered) {
            try { unregisterReceiver(screenReceiver); } catch (Exception e) { }
            screenReceiverRegistered = false;
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void startForegroundWithNotification() {
        NotificationManager nm =
                (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm != null) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "ভেসে পড়া কার্ড",
                    NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("মাঝে মাঝে পড়ার কার্ড ভেসে ওঠে");
            channel.setShowBadge(false);
            nm.createNotificationChannel(channel);
        }
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pending = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        Notification notification = builder
                .setSmallIcon(R.drawable.ic_stat_fall)
                .setContentTitle("Rishú Widget")
                .setContentText("পড়ার কার্ড মাঝে মাঝে ভেসে উঠবে")
                .setContentIntent(pending)
                .setOngoing(true)
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIF_ID, notification);
            }
        } catch (Exception e) {
            stopSelf();
        }
    }

    // ---------------- scheduling ----------------

    private void scheduleNext(long delayMs) {
        handler.removeCallbacks(cycle);
        handler.postDelayed(cycle, Math.max(1000L, delayMs));
    }

    private void runCycle(boolean immediate) {
        if (!ContentStore.fallEnabled(this) || !canDrawOverlays(this)) {
            stopSelf();
            return;
        }
        maybeRefetch();
        dropCards(false);
        scheduleNext(ContentStore.fallIntervalSeconds(this) * 1000L);
    }

    private void maybeRefetch() {
        if (System.currentTimeMillis() - ContentStore.lastFetchedAt(this)
                < REFETCH_MS) return;
        new Thread(new Runnable() {
            @Override public void run() { ContentStore.fetch(FallService.this); }
        }).start();
    }

    private boolean shouldSkipDrop() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null && !pm.isInteractive()) return true;
        KeyguardManager km = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        if (km != null && km.isKeyguardLocked()) return true;
        // Not inside Rishú Widget itself; every other app gets cards.
        return MainActivity.isForeground();
    }

    // ---------------- falling cards ----------------

    private void dropCards(boolean testDrop) {
        if (!canDrawOverlays(this)) return;
        if (!testDrop && shouldSkipDrop()) return;
        Rotation.Item item = pickCard();
        if (item == null) return;
        dropOne(item, 0f);
        // Occasionally a second card, staggered, when allowed.
        if (ContentStore.fallMaxCards(this) >= 2 && random.nextFloat() < 0.4f) {
            handler.postDelayed(new Runnable() {
                @Override public void run() {
                    if (!canDrawOverlays(FallService.this)) return;
                    Rotation.Item second = pickCard();
                    if (second != null) dropOne(second, 0.45f);
                }
            }, 1800L);
        }
    }

    /** Weighted random card from the current pool, avoiding repeats. */
    private Rotation.Item pickCard() {
        ContentStore.Content content = ContentStore.load(this);
        List<Rotation.Item> pool = ContentStore.eligible(this, content);
        if (pool.isEmpty()) return null;
        int total = 0;
        int[] weights = new int[pool.size()];
        for (int i = 0; i < pool.size(); i++) {
            int know = ContentStore.knowState(this, pool.get(i).id);
            weights[i] = know == ContentStore.DONT_KNOW ? 3
                    : know == ContentStore.KNOW ? 1 : 2;
            total += weights[i];
        }
        for (int attempt = 0; attempt < 4; attempt++) {
            int r = random.nextInt(total);
            int index = 0;
            while (r >= weights[index]) {
                r -= weights[index];
                index++;
            }
            Rotation.Item item = pool.get(index);
            if (pool.size() == 1 || !item.id.equals(lastCardId)) {
                lastCardId = item.id;
                return item;
            }
        }
        Rotation.Item item = pool.get(random.nextInt(pool.size()));
        lastCardId = item.id;
        return item;
    }

    private void dropOne(Rotation.Item item, float xBias) {
        String style = ContentStore.pickFallStyle(
                ContentStore.fallStyle(this), random.nextInt(4));
        final View card = buildCardView(item, style);
        DisplayMetrics metrics = getResources().getDisplayMetrics();
        int screenW = metrics.widthPixels;
        int screenH = metrics.heightPixels;
        int width = Math.min((int) (screenW * 0.70f), dp(340));
        card.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        final int height = Math.max(card.getMeasuredHeight(), dp(56));

        float margin = dp(14);
        float maxX = Math.max(margin, screenW - width - margin);
        final float baseX = xBias > 0f
                ? margin + (maxX - margin) * (0.55f + random.nextFloat() * 0.45f)
                : margin + (maxX - margin) * random.nextFloat();
        final float startY = -height - dp(16);
        final float endY = screenH * (0.55f + random.nextFloat() * 0.15f);
        final long duration = "parachute".equals(style) ? 8000L
                : "leaf".equals(style) ? 7000L
                : "bubble".equals(style) ? 6500L : 5200L;

        final WindowManager.LayoutParams params =
                new WindowManager.LayoutParams(
                        width, WindowManager.LayoutParams.WRAP_CONTENT,
                        Build.VERSION.SDK_INT >= 26
                                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                                : WindowManager.LayoutParams.TYPE_PHONE,
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                                | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                        PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = Math.round(baseX);
        params.y = Math.round(startY);
        card.setAlpha(0f);
        try {
            windowManager.addView(card, params);
        } catch (Exception e) {
            return; // permission revoked mid-flight etc.
        }
        activeViews.add(card);

        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(duration);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) {
                float t = (Float) a.getAnimatedValue();
                float x = baseX;
                float y;
                float rotation = 0f;
                float scaleX = 1f;
                float scaleY = 1f;
                if ("bubble".equals(style)) {
                    float eased = t * t * (3f - 2f * t); // smoothstep
                    y = startY + (endY - startY) * eased;
                    x += (float) Math.sin(t * Math.PI * 4) * dp(18);
                    float pulse = 1f + 0.03f
                            * (float) Math.sin(t * Math.PI * 6);
                    scaleX = pulse;
                    scaleY = pulse;
                } else if ("bounce".equals(style)) {
                    if (t < 0.55f) {
                        float f = t / 0.55f;
                        y = startY + (endY - startY) * f * f; // accelerate
                        scaleY = 1f + 0.06f * f; // stretch while falling
                    } else {
                        float f = (t - 0.55f) / 0.45f;
                        float bounce = (float) Math.abs(
                                Math.sin(f * Math.PI * 2.5));
                        y = endY - bounce * dp(46) * (1f - f);
                        // Squash at each impact (bounce near zero).
                        float squash = (1f - bounce) * (1f - f);
                        scaleY = 1f - 0.14f * squash;
                        scaleX = 1f + 0.08f * squash;
                    }
                } else if ("leaf".equals(style)) {
                    y = startY + (endY - startY) * t;
                    x += (float) Math.sin(t * Math.PI * 3) * dp(42);
                    rotation = (float) Math.sin(t * Math.PI * 3) * 8f;
                } else { // parachute
                    float eased = 1f - (1f - t) * (1f - t); // ease-out
                    y = startY + (endY - startY) * (0.25f * t + 0.75f * eased);
                    x += (float) Math.sin(t * Math.PI * 2) * dp(26);
                    rotation = (float) Math.sin(t * Math.PI * 2) * 4f;
                    scaleX = 0.97f;
                    scaleY = 0.97f;
                }
                float alpha = t < 0.08f ? t / 0.08f
                        : t > 0.85f ? Math.max(0f, (1f - t) / 0.15f) : 1f;
                params.x = Math.round(x);
                params.y = Math.round(y);
                card.setAlpha(alpha);
                card.setRotation(rotation);
                card.setScaleX(scaleX);
                card.setScaleY(scaleY);
                try {
                    windowManager.updateViewLayout(card, params);
                } catch (Exception e) {
                    a.cancel();
                }
            }
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator a) { removeCard(card, a); }
            @Override public void onAnimationCancel(Animator a) { removeCard(card, a); }
        });
        activeAnimators.add(animator);
        animator.start();
    }

    private void removeCard(View card, Animator animator) {
        activeViews.remove(card);
        if (animator instanceof ValueAnimator) {
            activeAnimators.remove(animator);
        }
        try {
            windowManager.removeView(card);
        } catch (Exception e) {
            // already removed
        }
    }

    private void clearActiveCards() {
        for (ValueAnimator animator : new ArrayList<>(activeAnimators)) {
            animator.cancel();
        }
        activeAnimators.clear();
        for (View view : new ArrayList<>(activeViews)) {
            try { windowManager.removeView(view); } catch (Exception e) { }
        }
        activeViews.clear();
    }

    /** Small liquid-glass bubble with short study text. No buttons. */
    private View buildCardView(Rotation.Item item, String style) {
        int accent = ContentStore.accentColor(this);
        boolean goldEdge = random.nextBoolean();
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{0xD9142438, 0xC70A1424, 0xCC1A1409});
        bg.setCornerRadius(dp("bubble".equals(style) ? 34 : 26));
        bg.setStroke(Math.max(1, dp(1)), goldEdge ? 0x99E8B06D : 0x998FCBF2);
        card.setBackground(bg);
        card.setPadding(dp(20), dp(14), dp(20), dp(14));
        card.setElevation(dp(6));

        String main;
        String sub = "";
        if ("vocab".equals(item.type)) {
            main = item.word;
            sub = item.meaning;
        } else if ("flashcard".equals(item.type)) {
            main = item.front;
        } else if ("mcq".equals(item.type)) {
            main = item.question;
        } else {
            main = item.title.isEmpty() ? item.body : item.title;
            sub = item.title.isEmpty() ? "" : item.body;
        }
        TextView mainView = new TextView(this);
        mainView.setText(ContentStore.truncateText(main, 90));
        mainView.setTextSize(17f);
        mainView.setTextColor(0xFFFFFFFF);
        mainView.setTypeface(Typeface.DEFAULT_BOLD);
        mainView.setGravity(Gravity.CENTER);
        mainView.setLineSpacing(0, 1.25f);
        mainView.setShadowLayer(dp(2), 0, dp(1), 0xAA000000);
        card.addView(mainView);
        if (!sub.trim().isEmpty()) {
            TextView subView = new TextView(this);
            subView.setText(ContentStore.truncateText(sub, 90));
            subView.setTextSize(15f);
            subView.setTextColor(accent);
            subView.setGravity(Gravity.CENTER);
            subView.setLineSpacing(0, 1.25f);
            subView.setPadding(0, dp(4), 0, 0);
            subView.setShadowLayer(dp(2), 0, dp(1), 0xAA000000);
            card.addView(subView);
        }
        return card;
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
