package com.taslim.rishuwidget;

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
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Falling study items: every fallIntervalSeconds (remote setting,
 * default 60s) a small translucent shape — leaf, bubble, petal or
 * flower (fallShape, default mix) — with short study text inside it
 * drops simply from the top of the screen down over whatever app is
 * in use (Facebook, video, chat), swaying/fluttering as it falls,
 * 1 at a time (sometimes 2), never a constant rain. Tapping the
 * item tosses it upward once; gravity brings it back down and it
 * keeps falling out (re-tappable, 30s lifetime cap). The window is
 * only as big as the item, so every other tap passes to the app
 * underneath. Pauses while the screen is off or the phone is
 * locked, and inside Rishú Widget itself.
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
    private final List<Item> activeItems = new ArrayList<>();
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

    /** One falling item and its simple physics state (dp units). */
    private class Item implements Runnable {
        final View view;
        final WindowManager.LayoutParams params;
        final String style;
        final int widthPx;
        final int heightPx;
        final int screenH;
        final long startMs;
        float baseX;       // px, moves only when tossed sideways
        float y;           // px (top edge)
        float vyDp;        // dp/s, + down
        float vxDp;        // dp/s
        float spin;        // deg/s after a tap, decays
        float rotation;
        boolean tossed;
        int bounces;
        long deadlineMs;
        long lastMs;
        boolean removed;

        Item(View view, WindowManager.LayoutParams params, String style,
                int widthPx, int heightPx, int screenH, float baseX,
                float startY) {
            this.view = view;
            this.params = params;
            this.style = style;
            this.widthPx = widthPx;
            this.heightPx = heightPx;
            this.screenH = screenH;
            this.baseX = baseX;
            this.y = startY;
            this.vyDp = FallPhysics.startVy(style);
            this.startMs = System.currentTimeMillis();
            this.deadlineMs = startMs + 11000L;
            this.lastMs = startMs;
        }

        void toss() {
            vyDp = FallPhysics.TOSS_VY_DP_S;
            vxDp = (random.nextFloat() - 0.5f) * 90f;
            spin = (random.nextBoolean() ? 1f : -1f)
                    * (70f + random.nextFloat() * 80f);
            tossed = true;
            deadlineMs = FallPhysics.deadlineAfterTap(
                    startMs, System.currentTimeMillis());
        }

        @Override public void run() {
            if (removed) return;
            long now = System.currentTimeMillis();
            float dt = Math.min(0.05f, (now - lastMs) / 1000f);
            lastMs = now;
            float density = getResources().getDisplayMetrics().density;

            vyDp = FallPhysics.nextVy(vyDp, dt, tossed);
            if (tossed && vyDp > FallPhysics.TERMINAL_VY_DP_S) {
                tossed = false; // back to gentle fall
            }
            y = FallPhysics.nextY(y, vyDp * density, dt);
            baseX += vxDp * density * dt;
            vxDp *= (1f - 1.6f * dt); // air drag
            spin *= (1f - 1.2f * dt);
            rotation += spin * dt;

            // Bounce style: two soft bounces near 62% height.
            float floorY = screenH * 0.62f;
            if ("bounce".equals(style) && !tossed && bounces < 2
                    && y >= floorY && vyDp > 0f) {
                y = floorY;
                vyDp = FallPhysics.bounceVy(vyDp * 2.2f);
                tossed = true;
                bounces++;
            }
            // Keep the item on screen sideways.
            int screenW = getResources().getDisplayMetrics().widthPixels;
            baseX = Math.max(0f, Math.min(baseX, screenW - widthPx));

            float ageS = (now - startMs) / 1000f;
            float swayAmp = "leaf".equals(style) ? dp(40)
                    : "parachute".equals(style) ? dp(24)
                    : "bubble".equals(style) ? dp(16) : dp(6);
            float swayFreq = "leaf".equals(style) ? 0.85f : 0.65f;
            float x = baseX + (float) Math.sin(ageS * Math.PI * 2 * swayFreq)
                    * swayAmp * (tossed ? 0.35f : 1f);
            float flutter = "leaf".equals(style)
                    ? (float) Math.sin(ageS * Math.PI * 2 * swayFreq) * 9f
                    : "parachute".equals(style)
                            ? (float) Math.sin(ageS * Math.PI * 1.3f) * 4f
                            : 0f;

            float alpha = 1f;
            if (ageS < 0.4f) alpha = ageS / 0.4f;
            float fadeStart = screenH * 0.80f;
            if (y > fadeStart) {
                alpha = Math.min(alpha, Math.max(0f,
                        1f - (y - fadeStart) / (screenH * 0.14f)));
            }
            long leftMs = deadlineMs - now;
            if (leftMs < 700L) alpha = Math.min(alpha, Math.max(0f, leftMs / 700f));

            params.x = Math.round(x);
            params.y = Math.round(y);
            view.setAlpha(alpha);
            view.setRotation(rotation + flutter);
            try {
                windowManager.updateViewLayout(view, params);
            } catch (Exception e) {
                removeItem(this);
                return;
            }
            if (y > screenH || FallPhysics.isExpired(startMs, deadlineMs, now)) {
                removeItem(this);
                return;
            }
            handler.postDelayed(this, 16L);
        }
    }

    private void dropOne(Rotation.Item item, float xBias) {
        String style = ContentStore.pickFallStyle(
                ContentStore.fallStyle(this), random.nextInt(4));
        String shape = ContentStore.pickFallShape(
                ContentStore.fallShape(this), random.nextInt(4));
        String fallSize = ContentStore.fallSize(this);
        int[] sizeDp = FallShapeView.sizeDp(shape, fallSize);
        int width = dp(sizeDp[0]);
        int height = dp(sizeDp[1]);
        final View view = buildShapeView(item, shape, fallSize);

        DisplayMetrics metrics = getResources().getDisplayMetrics();
        int screenW = metrics.widthPixels;
        int screenH = metrics.heightPixels;
        float margin = dp(20);
        float maxX = Math.max(margin, screenW - width - margin);
        float baseX = xBias > 0f
                ? margin + (maxX - margin) * (0.55f + random.nextFloat() * 0.45f)
                : margin + (maxX - margin) * random.nextFloat();
        float startY = -height - dp(12);

        final WindowManager.LayoutParams params =
                new WindowManager.LayoutParams(
                        width, height,
                        Build.VERSION.SDK_INT >= 26
                                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                                : WindowManager.LayoutParams.TYPE_PHONE,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                        PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = Math.round(baseX);
        params.y = Math.round(startY);
        view.setAlpha(0f);
        try {
            windowManager.addView(view, params);
        } catch (Exception e) {
            return; // permission revoked mid-flight etc.
        }
        final Item falling = new Item(view, params, style, width, height,
                screenH, baseX, startY);
        // Tap the item itself: toss it upward, then it falls back down.
        view.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent event) {
                if (event.getAction() == MotionEvent.ACTION_DOWN) {
                    falling.toss();
                    return true;
                }
                return true;
            }
        });
        activeItems.add(falling);
        handler.post(falling);
    }

    private void removeItem(Item item) {
        if (item.removed) return;
        item.removed = true;
        handler.removeCallbacks(item);
        activeItems.remove(item);
        try {
            windowManager.removeView(item.view);
        } catch (Exception e) {
            // already removed
        }
    }

    private void clearActiveCards() {
        for (Item item : new ArrayList<>(activeItems)) {
            removeItem(item);
        }
        activeItems.clear();
    }

    /** Translucent shaped item with short study text inside. */
    private View buildShapeView(Rotation.Item item, String shape,
            String fallSize) {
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
        int maxChars = ContentStore.fallTextMaxChars(fallSize);
        return new FallShapeView(this, shape, fallSize,
                ContentStore.truncateText(main, maxChars),
                ContentStore.truncateText(sub, maxChars));
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
