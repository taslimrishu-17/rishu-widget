package com.taslim.rishuwidget;

import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.View;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;

import java.util.ArrayList;
import java.util.List;

/**
 * Feeds the widget's scrollable text area. The current card's main
 * and sub text are split into blocks (TextSplit) sized to this
 * widget instance, so a long card scrolls inside the widget while
 * the header, MCQ options and symbol controls stay fixed.
 * Reloaded via notifyAppWidgetViewDataChanged on every card change,
 * which also resets the scroll position to the top.
 */
public class CardScrollService extends RemoteViewsService {

    @Override
    public RemoteViewsFactory onGetViewFactory(Intent intent) {
        int widgetId = intent.getIntExtra(
                AppWidgetManager.EXTRA_APPWIDGET_ID,
                AppWidgetManager.INVALID_APPWIDGET_ID);
        return new Factory(getApplicationContext(), widgetId);
    }

    private static final class Factory implements RemoteViewsFactory {
        private final Context context;
        private final int widgetId;
        private List<TextSplit.Block> blocks = new ArrayList<>();
        private int mainColor = Color.WHITE;
        private int softColor = 0xD9FFFFFF;
        private float mainSp = 24f;
        private float subSp = 15f;

        Factory(Context context, int widgetId) {
            this.context = context;
            this.widgetId = widgetId;
        }

        @Override public void onCreate() { load(); }
        @Override public void onDataSetChanged() { load(); }
        @Override public void onDestroy() { blocks = new ArrayList<>(); }
        @Override public int getCount() { return blocks.size(); }
        @Override public RemoteViews getLoadingView() { return null; }
        @Override public int getViewTypeCount() { return 1; }
        @Override public long getItemId(int position) { return position; }
        @Override public boolean hasStableIds() { return false; }

        private void load() {
            ContentStore.Now now = ContentStore.now(context);
            Rotation.Item item = now.item;
            boolean flipped = item.isFlippable()
                    && ContentStore.isFlipped(context, item.id);
            int answered = item.isMcq()
                    ? ContentStore.answeredChoice(context, item.id) : -1;

            boolean black = ContentStore.textIsBlack(context);
            mainColor = black ? 0xFF141414 : Color.WHITE;
            softColor = black ? 0xB3141414 : 0xD9FFFFFF;
            String size = ContentStore.textSize(context);
            float scale = "S".equals(size) ? 0.85f
                    : "L".equals(size) ? 1.15f : 1f;

            // Actual size of this widget instance (dp). Launchers
            // report min/max per orientation and Samsung may report
            // the declared minHeight instead of the placed height,
            // so take the SMALLER reported value: underestimating
            // only shrinks the font, overestimating clips the text
            // (the v1.2 bug: ~90dp tall, only a slice visible).
            int widthDp = 250;
            int heightDp = 110;
            if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                Bundle options = AppWidgetManager.getInstance(context)
                        .getAppWidgetOptions(widgetId);
                if (options != null) {
                    widthDp = smallerPositive(options,
                            AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,
                            AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH,
                            widthDp);
                    heightDp = smallerPositive(options,
                            AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT,
                            AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT,
                            heightDp);
                }
            }
            mainSp = mainSpFor(heightDp, scale, item.isMcq());
            subSp = subSpFor(heightDp, scale);

            // Chunk so each block is only a few lines tall and always
            // shorter than the visible scroll area.
            int mainMax = chunkChars(widthDp, heightDp, mainSp);
            int subMax = chunkChars(widthDp, heightDp, subSp);
            String main = item.mainText(flipped);
            String infoTitle = item.infoTitle();
            if (!infoTitle.isEmpty() && !main.equals(infoTitle)) {
                main = infoTitle + "\n" + main;
            }
            blocks = TextSplit.blocks(main,
                    item.subTextWithAnswer(flipped, answered),
                    mainMax, subMax);
        }

        /**
         * Approx chars per block: chars-per-line from width and font
         * size (avg glyph ~0.52em), times a target line count that
         * fits well inside the widget height.
         */
        static int smallerPositive(Bundle options, String a, String b,
                int fallback) {
            int va = options.getInt(a, 0);
            int vb = options.getInt(b, 0);
            if (va > 0 && vb > 0) return Math.min(va, vb);
            if (va > 0) return va;
            if (vb > 0) return vb;
            return fallback;
        }

        /**
         * Main font by widget height: a slim strip gets small text
         * so 1-2 FULL lines fit; a tall widget gets the big text.
         * textSize setting scales it, but never past the height cap
         * by more than 10%, so it can never clip.
         */
        static float mainSpFor(int heightDp, float scale, boolean mcq) {
            float cap = heightDp <= 80 ? 16f
                    : heightDp <= 100 ? 18f
                    : heightDp <= 120 ? 20f
                    : heightDp <= 140 ? 21f
                    : heightDp <= 170 ? 22f
                    : heightDp <= 220 ? 23f : 24f;
            float sp = Math.min(cap * scale, cap * 1.10f);
            if (mcq) sp = Math.min(sp, heightDp <= 140 ? 18f : 21f);
            return Math.max(13f, sp);
        }

        static float subSpFor(int heightDp, float scale) {
            float cap = heightDp <= 100 ? 11.5f
                    : heightDp <= 140 ? 13f
                    : heightDp <= 200 ? 14f : 15f;
            return Math.max(10.5f,
                    Math.min(cap * scale, cap * 1.10f));
        }

        /** Chrome (header+controls+padding) height estimate, dp. */
        static int chromeDp(int heightDp) {
            return 18;   // overlay symbols take no layout space
        }

        static int chunkChars(int widthDp, int heightDp, float sp) {
            double charsPerLine = Math.max(6,
                    (widthDp - 28) / (0.52 * sp));
            double lineDp = sp * 1.30;   // incl. font padding
            int textArea = Math.max(24, heightDp - chromeDp(heightDp));
            int lines = (int) Math.max(1,
                    Math.min(6, textArea / lineDp));
            return Math.max(16, (int) (charsPerLine * lines));
        }

        @Override
        public RemoteViews getViewAt(int position) {
            RemoteViews views = new RemoteViews(context.getPackageName(),
                    R.layout.widget_scroll_item);
            if (position < 0 || position >= blocks.size()) return views;
            TextSplit.Block block = blocks.get(position);
            boolean isMain = block.kind == TextSplit.MAIN;
            views.setViewVisibility(R.id.scroll_main,
                    isMain ? View.VISIBLE : View.GONE);
            views.setViewVisibility(R.id.scroll_sub,
                    isMain ? View.GONE : View.VISIBLE);
            int id = isMain ? R.id.scroll_main : R.id.scroll_sub;
            views.setTextViewText(id, block.text);
            views.setTextColor(id, isMain ? mainColor : softColor);
            views.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP,
                    isMain ? mainSp : subSp);
            // Tap (not drag-scroll) on the text opens the app, via the
            // provider's PendingIntent template.
            views.setOnClickFillInIntent(R.id.scroll_main, new Intent());
            views.setOnClickFillInIntent(R.id.scroll_sub, new Intent());
            return views;
        }
    }
}
