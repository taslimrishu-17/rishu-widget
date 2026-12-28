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
        private float mainSp = 30f;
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
            mainSp = "S".equals(size) ? 22f : "L".equals(size) ? 36f : 30f;
            subSp = "S".equals(size) ? 13f : "L".equals(size) ? 17f : 15f;
            if (item.isMcq()) mainSp = Math.min(mainSp, 23f);

            // Actual size of this widget instance (dp). Portrait uses
            // min width/height; fall back to the 4x3 default.
            int widthDp = 250;
            int heightDp = 170;
            if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                Bundle options = AppWidgetManager.getInstance(context)
                        .getAppWidgetOptions(widgetId);
                if (options != null) {
                    int w = options.getInt(
                            AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0);
                    int h = options.getInt(
                            AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0);
                    if (w > 0) widthDp = w;
                    if (h > 0) heightDp = h;
                }
            }
            if (heightDp < 140) {           // shrunk widget: keep readable
                mainSp = Math.min(mainSp, 21f);
                subSp = Math.min(subSp, 13.5f);
            }

            // Chunk so each block is only a few lines tall and always
            // shorter than the visible scroll area.
            int mainMax = chunkChars(widthDp, heightDp, mainSp);
            int subMax = chunkChars(widthDp, heightDp, subSp);
            blocks = TextSplit.blocks(item.mainText(flipped),
                    item.subTextWithAnswer(flipped, answered),
                    mainMax, subMax);
        }

        /**
         * Approx chars per block: chars-per-line from width and font
         * size (avg glyph ~0.52em), times a target line count that
         * fits well inside the widget height.
         */
        static int chunkChars(int widthDp, int heightDp, float sp) {
            double charsPerLine = Math.max(6,
                    (widthDp - 36) / (0.52 * sp));
            double lineDp = sp * 1.25;
            int lines = (int) Math.max(2,
                    Math.min(6, (heightDp * 0.55) / lineDp));
            return Math.max(24, (int) (charsPerLine * lines));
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
