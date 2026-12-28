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
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Falling study items: every fallIntervalSeconds (remote setting,
 * default 60s) a chat-message bubble (fallShape "text", the
 * default: semi-transparent dark glass, one line "Word — meaning",
 * left-aligned like a message, sized to the measured text — min
 * ~80dp, max 96% of screen width; the font auto-shrinks (15sp
 * down to 10sp) so the whole line fits on one line, and only
 * text still wider at 10sp wraps, to as many lines as needed —
 * never truncated;
 * leaf/bubble/petal/flower/mix
 * remain available remotely) with short study text inside it
 * drops simply from the top of the screen down over whatever app is
 * in use (Facebook, video, chat), swaying/fluttering as it falls,
 * 1 at a time (sometimes 2), never a constant rain. The item does
 * not react to tap at all: the overlay window is touch-through
 * (FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE), so every tap reaches
 * the app underneath and works normally while it falls past. Pauses while the screen is off or the phone is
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

    /** One immediate falling card (in-app "Show now" test button). */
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
                    CHANNEL_ID, "Falling Cards",
                    NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Study cards float up from time to time");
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
                .setContentText("Study cards will float up from time to time")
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
        if (ContentStore.inQuietHoursNow(this)) return true;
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
        final int screenW;
        final int screenH;
        final long startMs;
        final float baseX; // px
        final float baseAlpha;
        final float speedScale;
        float y;           // px (top edge)
        float vyDp;        // dp/s, + down
        int bounces;
        long deadlineMs;
        long lastMs;
        boolean removed;

        Item(View view, WindowManager.LayoutParams params, String style,
                int widthPx, int heightPx, int screenW, int screenH,
                float baseX, float startY, float baseAlpha,
                int durationSeconds) {
            this.view = view;
            this.params = params;
            this.style = style;
            this.widthPx = widthPx;
            this.heightPx = heightPx;
            this.screenW = screenW;
            this.screenH = screenH;
            this.baseX = baseX;
            this.y = startY;
            this.vyDp = FallPhysics.startVy(style);
            this.startMs = System.currentTimeMillis();
            this.baseAlpha = baseAlpha;
            this.speedScale = 8f / Math.max(4, Math.min(15, durationSeconds));
            this.deadlineMs = startMs + (durationSeconds + 3) * 1000L;
            this.lastMs = startMs;
        }


        @Override public void run() {
            if (removed) return;
            long now = System.currentTimeMillis();
            float dt = Math.min(0.05f, (now - lastMs) / 1000f);
            lastMs = now;
            float density = getResources().getDisplayMetrics().density;

            vyDp = FallPhysics.nextVy(vyDp, dt);
            y = FallPhysics.nextY(y, vyDp * speedScale * density, dt);

            // Bounce style: two soft bounces near 62% height.
            float floorY = screenH * 0.62f;
            if ("bounce".equals(style) && bounces < 2
                    && y >= floorY && vyDp > 0f) {
                y = floorY;
                vyDp = FallPhysics.bounceVy(vyDp * 2.2f);
                bounces++;
            }

            float ageS = (now - startMs) / 1000f;
            float swayAmp = "leaf".equals(style) ? dp(40)
                    : "parachute".equals(style) ? dp(24)
                    : "bubble".equals(style) ? dp(16) : dp(6);
            float swayFreq = "leaf".equals(style) ? 0.85f : 0.65f;
            float x = baseX + (float) Math.sin(ageS * Math.PI * 2 * swayFreq)
                    * swayAmp;
            // A text-sized bubble can be almost screen-wide; sway must
            // never push it off either edge and hide the meaning.
            if (widthPx <= screenW) {
                x = Math.max(0f, Math.min(x, screenW - widthPx));
            }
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
            view.setAlpha(alpha * baseAlpha);
            view.setRotation(flutter);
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
        DisplayMetrics metrics = getResources().getDisplayMetrics();
        int screenW = metrics.widthPixels;
        int screenH = metrics.heightPixels;
        final View view = buildShapeView(item, shape, fallSize);
        int width;
        int height;
        if ("text".equals(shape)) {
            // Wrap-content: the bubble takes exactly the size its
            // measured text needs (min ~80dp, max 96% of the screen
            // width) instead of a fixed width that cut the meaning.
            // The FULL line is always visible: shrink the font from
            // 15sp (scaled by the remote text-size setting) down to
            // 10sp until the whole line fits on one line; if it is
            // still wider at 10sp, the TextView wraps to as many
            // lines as needed — no line cap, no truncation anywhere.
            int maxWidth = Math.round(screenW * 0.96f);
            fitBubbleText(view, maxWidth);
            view.measure(
                    View.MeasureSpec.makeMeasureSpec(
                            maxWidth, View.MeasureSpec.AT_MOST),
                    View.MeasureSpec.makeMeasureSpec(
                            0, View.MeasureSpec.UNSPECIFIED));
            width = Math.max(dp(80),
                    Math.min(view.getMeasuredWidth(), maxWidth));
            height = view.getMeasuredHeight();
        } else {
            int[] sizeDp = FallShapeView.sizeDp(shape, fallSize);
            width = dp(sizeDp[0]);
            height = dp(sizeDp[1]);
        }
        float margin = Math.min(dp(20),
                Math.max(0f, (screenW - width) / 2f));
        float maxX = Math.max(margin, screenW - width - margin);
        float laneFrac = ContentStore.fallLaneFraction(
                ContentStore.fallLane(this), random.nextFloat());
        if (xBias > 0f) laneFrac = Math.min(0.95f, laneFrac + 0.35f);
        float baseX = margin + (maxX - margin) * laneFrac;
        float startY = -height - dp(12);

        final WindowManager.LayoutParams params =
                new WindowManager.LayoutParams(
                        width, height,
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
        view.setAlpha(0f);
        try {
            windowManager.addView(view, params);
        } catch (Exception e) {
            return; // permission revoked mid-flight etc.
        }
        Item falling = new Item(view, params, style, width, height,
                screenW, screenH, baseX, startY,
                ContentStore.fallAlpha(this),
                ContentStore.fallDurationSeconds(this));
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


    private String firstSynonym(Rotation.Item item) {
        if (item.synonym == null || item.synonym.trim().isEmpty()) return "";
        String syn = item.synonym.split(",")[0].trim();
        return syn;
    }

    private TextView bubbleLine(String text, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sp * ContentStore.fallTextScale(
                ContentStore.fallTextSize(this)));
        t.setTextColor(color);
        t.setGravity(Gravity.START);
        // Full text always: no line cap and no truncation. The
        // font is shrunk in dropOne so it fits one line when it
        // can; otherwise it wraps to as many lines as needed.
        t.setSingleLine(false);
        t.setShadowLayer(dp(3), 0, dp(1), 0x99000000);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }


    /** Shrinks the bubble font (15sp scaled, down to 10sp) until
     *  the whole line fits within maxWidth on one line. At 10sp
     *  it stops; any remaining overflow wraps without limit. */
    private void fitBubbleText(View bubble, int maxWidth) {
        if (!(bubble instanceof LinearLayout)) return;
        LinearLayout layout = (LinearLayout) bubble;
        if (layout.getChildCount() == 0) return;
        View child = layout.getChildAt(0);
        if (!(child instanceof TextView)) return;
        TextView t = (TextView) child;
        CharSequence text = t.getText();
        if (text == null || text.length() == 0) return;
        float scale = ContentStore.fallTextScale(
                ContentStore.fallTextSize(this));
        float sp = 15f * scale;
        float minSp = Math.min(sp, 10f);
        int avail = maxWidth - layout.getPaddingLeft()
                - layout.getPaddingRight();
        if (avail <= 0) return;
        while (sp > minSp) {
            t.setTextSize(sp);
            if (t.getPaint().measureText(text.toString()) <= avail) {
                return;
            }
            sp = Math.max(minSp, sp - 0.5f);
        }
        t.setTextSize(minSp);
    }

    /** Simple chat-message bubble: semi-transparent dark glass,
     *  rounded, left-aligned text. No shape, no pill design.
     *  Wrap-content: no fixed width and no character truncation —
     *  dropOne measures this view (min ~80dp, max 96% of screen
     *  width, font auto-shrunk 15sp→10sp, then unlimited wrap) so
     *  the bubble is exactly as wide as its text needs and the
     *  full line is always visible.
     *  One line: "Word — meaning" (current content already stores
     *  it that way in word, with meaning/synonym empty). */
    private View buildBubbleView(Rotation.Item item, String fallSize) {
        LinearLayout bubble = new LinearLayout(this);
        bubble.setOrientation(LinearLayout.VERTICAL);
        bubble.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        bubble.setMinimumWidth(dp(80));
        bubble.setMinimumHeight(dp(42));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xB314263F);
        bg.setCornerRadius(dp(18));
        bg.setStroke(Math.max(1, dp(1)), 0x408FCBF2);
        bubble.setBackground(bg);
        bubble.setPadding(dp(13), dp(9), dp(13), dp(9));
        if (Build.VERSION.SDK_INT >= 21) bubble.setElevation(dp(6));
        String text;
        if ("vocab".equals(item.type)) {
            text = item.word == null ? "" : item.word.trim();
            String meaning = item.meaning == null
                    ? "" : item.meaning.trim();
            // Append the meaning only when it is not already part of
            // the one-line "Word — meaning" stored in word.
            if (!meaning.isEmpty() && !text.contains(meaning)) {
                text = text.isEmpty() ? meaning : text + " — " + meaning;
            }
            String syn = firstSynonym(item);
            if (!syn.isEmpty() && !text.contains(syn)) {
                text = text.isEmpty() ? syn : text + " · " + syn;
            }
        } else {
            String main;
            String sub = "";
            if ("flashcard".equals(item.type)) {
                main = item.front;
                sub = item.back;
            } else if ("mcq".equals(item.type)) {
                main = item.question;
            } else {
                main = item.title.isEmpty() ? item.body : item.title;
                sub = item.title.isEmpty() ? "" : item.body;
            }
            text = main == null ? "" : main.trim();
            if (sub != null && !sub.trim().isEmpty()
                    && !text.contains(sub.trim())) {
                text = text.isEmpty() ? sub.trim()
                        : text + " — " + sub.trim();
            }
        }
        bubble.addView(bubbleLine(text, 15f, 0xFFFFFFFF, true));
        return bubble;
    }

    /** Translucent shaped item with short study text inside. */
    private View buildShapeView(Rotation.Item item, String shape,
            String fallSize) {
        if ("text".equals(shape)) return buildBubbleView(item, fallSize);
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
                ContentStore.truncateText(sub, maxChars),
                ContentStore.fallTextScale(ContentStore.fallTextSize(this)));
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
