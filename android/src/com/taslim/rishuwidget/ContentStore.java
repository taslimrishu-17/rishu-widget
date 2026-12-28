package com.taslim.rishuwidget;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Online study content + local study state.
 *
 * Content is fetched from GitHub Pages (cache-busted), falling back to
 * the raw GitHub URL, then the last cached copy, then a bundled sample
 * set. Ayaz edits content.json in the repo; widgets pick it up with no
 * app update. ALL settings (interval, category, shuffle, widget
 * opacity/accent/text colour/text size) are controlled remotely by
 * Ayaz through content.json "settings" — Rishú just tells Ayaz, he
 * never has to open settings himself. A manual change in the app
 * becomes a local override for that one setting only, until he taps
 * "অনলাইন settings-এ ফিরে যাও". জানি/জানি না marks and flip/MCQ
 * state live in SharedPreferences.
 */
public final class ContentStore {

    public static final String PAGES_URL =
            "https://taslimrishu-17.github.io/rishu-widget/content.json";
    public static final String RAW_URL =
            "https://raw.githubusercontent.com/taslimrishu-17/rishu-widget/main/content.json";

    private static final String PREFS = "rishu_widget";
    private static final String KEY_JSON = "cached_json";
    private static final String KEY_FETCHED_AT = "fetched_at_ms";
    private static final String KEY_OFFSET = "manual_offset";
    private static final String KEY_OFFSET_SET = "manual_offset_set_ms";
    private static final String KEY_INTERVAL_OVERRIDE = "interval_override_min";
    private static final String KEY_TEXT_COLOR = "widget_text_color";
    private static final String KEY_TEXT_SIZE = "widget_text_size";
    private static final String KEY_ACCENT = "accent";
    private static final String KEY_OPACITY = "panel_opacity";
    private static final String KEY_CATEGORY = "category_filter";
    private static final String KEY_SHUFFLE = "shuffle";
    private static final String KEY_KNOW = "know_map";
    private static final String KEY_FLIPPED_ID = "flipped_card_id";
    private static final String KEY_ANSWERED_ID = "answered_card_id";
    private static final String KEY_ANSWERED_CHOICE = "answered_choice";
    private static final String KEY_PINNED_ID = "pinned_card_id";
    private static final String KEY_PINNED_UNTIL = "pinned_until_ms";
    private static final String KEY_MCQ_ATTEMPTS = "mcq_attempts";
    private static final String KEY_MCQ_CORRECT = "mcq_correct";
    private static final String KEY_SCORED_KEY = "mcq_scored_key";
    private static final String KEY_LOCAL_OVERRIDES = "local_overrides";
    private static final String KEY_FALL_ENABLED = "fall_enabled_override";

    // Setting names used for local-override tracking.
    public static final String SET_INTERVAL = "interval";
    public static final String SET_CATEGORY = "category";
    public static final String SET_SHUFFLE = "shuffle";
    public static final String SET_OPACITY = "opacity";
    public static final String SET_ACCENT = "accent";
    public static final String SET_TEXT_COLOR = "textColor";
    public static final String SET_TEXT_SIZE = "textSize";
    public static final String SET_FALL = "fallEnabled";

    public static final int KNOW = 1;
    public static final int DONT_KNOW = -1;

    /** Bundled sample set (mirrors the repo content.json). */
    public static final String DEFAULT_JSON =
            "{\"version\":1,\"intervalMinutes\":15,"
            + "\"settings\":{\"intervalMinutes\":15,\"category\":\"সব\",\"shuffle\":true,"
            + "\"opacity\":\"medium\",\"accent\":\"wallpaper\",\"textColor\":\"white\","
            + "\"textSize\":\"medium\",\"fallEnabled\":true,"
            + "\"fallIntervalSeconds\":60,\"fallStyle\":\"mix\","
            + "\"fallMaxCards\":1,\"fallSize\":\"small\",\"fallShape\":\"text\","
            + "\"fallAlpha\":0.9,\"fallDurationSeconds\":8,\"fallLane\":\"random\","
            + "\"fallTextSize\":\"medium\",\"widgetSymbolAlpha\":0.75,"
            + "\"rotationEnabled\":true,\"quietHours\":\"\"},\"items\":["
            + "{\"id\":\"sample-info\",\"type\":\"info\",\"category\":\"তথ্য\","
            + "\"title\":\"আসসালামু আলাইকুম\","
            + "\"body\":\"এগুলো নমুনা কার্ড। আয়াজকে শব্দ বা তথ্য বললেই আসল সেট এখানে বসে যাবে।\"},"
            + "{\"id\":\"sample-vocab-diligent\",\"type\":\"vocab\",\"category\":\"Vocabulary\","
            + "\"word\":\"Diligent\",\"meaning\":\"পরিশ্রমী\","
            + "\"synonym\":\"Hardworking\",\"antonym\":\"Lazy\","
            + "\"example\":\"He is diligent in his studies.\"},"
            + "{\"id\":\"sample-vocab-abundant\",\"type\":\"vocab\",\"category\":\"Vocabulary\","
            + "\"word\":\"Abundant\",\"meaning\":\"প্রচুর\","
            + "\"synonym\":\"Plentiful\",\"antonym\":\"Scarce\","
            + "\"example\":\"The river has abundant water.\"},"
            + "{\"id\":\"sample-vocab-candid\",\"type\":\"vocab\",\"category\":\"Vocabulary\","
            + "\"word\":\"Candid\",\"meaning\":\"অকপট, স্পষ্টবাদী\","
            + "\"synonym\":\"Frank\",\"antonym\":\"Dishonest\","
            + "\"example\":\"She gave a candid answer.\"},"
            + "{\"id\":\"sample-flash-synonym\",\"type\":\"flashcard\",\"category\":\"Flashcard\","
            + "\"front\":\"Synonym মানে কী?\","
            + "\"back\":\"সমার্থক শব্দ — একই বা কাছাকাছি অর্থের শব্দ।\"},"
            + "{\"id\":\"sample-flash-antonym\",\"type\":\"flashcard\",\"category\":\"Flashcard\","
            + "\"front\":\"Antonym মানে কী?\","
            + "\"back\":\"বিপরীতার্থক শব্দ — উল্টো অর্থের শব্দ।\"},"
            + "{\"id\":\"sample-mcq-joyful\",\"type\":\"mcq\",\"category\":\"MCQ\","
            + "\"question\":\"Which word means ‘very happy’?\","
            + "\"options\":[\"Sad\",\"Joyful\",\"Tired\",\"Angry\"],\"answerIndex\":1,"
            + "\"explanation\":\"Joyful মানে খুব আনন্দিত।\"},"
            + "{\"id\":\"sample-mcq-rapid\",\"type\":\"mcq\",\"category\":\"MCQ\","
            + "\"question\":\"‘Rapid’ শব্দের অর্থ কোনটি?\","
            + "\"options\":[\"ধীর\",\"দ্রুত\",\"নরম\",\"ভারী\"],\"answerIndex\":1,"
            + "\"explanation\":\"Rapid মানে দ্রুত।\"}"
            + "]}";

    /** Remote settings from content.json "settings" (null field = unset). */
    public static final class Settings {
        public Integer intervalMinutes;
        public String category;
        public Boolean shuffle;
        public String opacity;
        public String accent;
        public String textColor;
        public String textSize;
        public Boolean fallEnabled;
        public Integer fallIntervalSeconds;
        public String fallStyle;
        public Integer fallMaxCards;
        public String fallSize;
        public String fallShape;
        public Double fallAlpha;
        public Integer fallDurationSeconds;
        public String fallLane;
        public String fallTextSize;
        public Double widgetSymbolAlpha;
        public Boolean rotationEnabled;
        public String quietHours;
    }

    public static final class Content {
        public final int intervalMinutes;
        public final List<Rotation.Item> items;
        public final Settings settings;

        Content(int intervalMinutes, List<Rotation.Item> items, Settings settings) {
            this.intervalMinutes = intervalMinutes;
            this.items = items;
            this.settings = settings;
        }

        public List<String> categories() {
            Set<String> set = new LinkedHashSet<>();
            for (Rotation.Item item : items) {
                if (!item.category.isEmpty()) set.add(item.category);
            }
            return new ArrayList<>(set);
        }
    }

    /** A resolved "what is showing now" snapshot. */
    public static final class Now {
        public final Content content;
        public final List<Rotation.Item> eligible;
        public final Rotation.Result result;
        public final Rotation.Item item;

        Now(Content content, List<Rotation.Item> eligible,
            Rotation.Result result, Rotation.Item item) {
            this.content = content;
            this.eligible = eligible;
            this.result = result;
            this.item = item;
        }
    }

    private ContentStore() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ---------------- content load / fetch ----------------

    public static Content load(Context ctx) {
        String cached = prefs(ctx).getString(KEY_JSON, null);
        Content c = cached == null ? null : parse(cached);
        if (c == null) c = parse(DEFAULT_JSON);
        return c;
    }

    public static long lastFetchedAt(Context ctx) {
        return prefs(ctx).getLong(KEY_FETCHED_AT, 0L);
    }

    /** Blocking fetch — background thread only. */
    public static boolean fetch(Context ctx) {
        String bust = "?t=" + System.currentTimeMillis();
        String json = download(PAGES_URL + bust);
        if (json == null || parse(json) == null) json = download(RAW_URL + bust);
        if (json == null || parse(json) == null) return false;
        prefs(ctx).edit()
                .putString(KEY_JSON, json)
                .putLong(KEY_FETCHED_AT, System.currentTimeMillis())
                .apply();
        return true;
    }

    private static String download(String urlStr) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("Cache-Control", "no-cache");
            conn.setRequestProperty("User-Agent", "RishuWidget/1.1");
            if (conn.getResponseCode() != 200) return null;
            InputStream in = conn.getInputStream();
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            char[] buf = new char[4096];
            int n;
            while ((n = reader.read(buf)) > 0) {
                b.append(buf, 0, n);
                if (b.length() > 1024 * 1024) return null;
            }
            reader.close();
            return b.toString();
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** Parses content.json; null when invalid or empty. */
    public static Content parse(String json) {
        try {
            JSONObject root = new JSONObject(json);
            int interval = root.optInt("intervalMinutes", 15);
            JSONArray arr = root.getJSONArray("items");
            List<Rotation.Item> items = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Rotation.Item item = new Rotation.Item();
                item.type = o.optString("type", "info").trim().toLowerCase();
                if (!item.type.equals("vocab") && !item.type.equals("flashcard")
                        && !item.type.equals("mcq")) {
                    item.type = "info";
                }
                item.category = o.optString("category", "").trim();
                item.title = o.optString("title", "").trim();
                item.body = o.optString("body", "").trim();
                item.word = o.optString("word", "").trim();
                item.meaning = o.optString("meaning", "").trim();
                item.synonym = o.optString("synonym", "").trim();
                item.antonym = o.optString("antonym", "").trim();
                item.example = o.optString("example", "").trim();
                item.front = o.optString("front", "").trim();
                item.back = o.optString("back", "").trim();
                item.question = o.optString("question", "").trim();
                item.explanation = o.optString("explanation", "").trim();
                item.answerIndex = o.optInt("answerIndex", -1);
                JSONArray opts = o.optJSONArray("options");
                if (opts != null) {
                    for (int j = 0; j < opts.length(); j++) {
                        item.options.add(opts.optString(j, "").trim());
                    }
                }
                item.timeMinutes = parseTime(o.optString("time", ""));
                // Fallbacks so a half-filled card still shows something.
                if (item.type.equals("vocab") && item.word.isEmpty()) item.word = item.title;
                if (item.type.equals("vocab") && item.meaning.isEmpty()) item.meaning = item.body;
                if (item.type.equals("flashcard") && item.front.isEmpty()) item.front = item.title;
                if (item.type.equals("flashcard") && item.back.isEmpty()) item.back = item.body;
                if (item.type.equals("mcq") && item.question.isEmpty()) item.question = item.title;
                if (item.mainText(false).isEmpty() && item.title.isEmpty()) continue;
                String id = o.optString("id", "").trim();
                item.id = id.isEmpty() ? "h" + Integer.toHexString(
                        (item.type + "|" + item.mainText(false) + "|" + item.mainText(true))
                                .hashCode()) : id;
                items.add(item);
            }
            if (items.isEmpty()) return null;
            return new Content(interval, items, parseSettings(root.optJSONObject("settings")));
        } catch (Exception e) {
            return null;
        }
    }

    /** Validates content.json "settings"; invalid values are ignored. */
    static Settings parseSettings(JSONObject o) {
        Settings st = new Settings();
        if (o == null) return st;
        if (o.has("intervalMinutes")) {
            int v = o.optInt("intervalMinutes", 0);
            if (v > 0) st.intervalMinutes = v;
        }
        if (o.has("category")) st.category = normalizeCategory(o.optString("category", ""));
        if (o.has("shuffle")) st.shuffle = o.optBoolean("shuffle", true);
        if (o.has("opacity") && normalizeOpacity(o.optString("opacity", "")) >= 0) {
            st.opacity = o.optString("opacity", "").trim().toLowerCase();
        }
        if (o.has("accent") && normalizeAccent(o.optString("accent", "")) != null) {
            st.accent = normalizeAccent(o.optString("accent", ""));
        }
        if (o.has("textColor")) {
            String v = o.optString("textColor", "").trim().toLowerCase();
            if (v.equals("white") || v.equals("black")) st.textColor = v;
        }
        if (o.has("textSize") && normalizeTextSize(o.optString("textSize", "")) != null) {
            st.textSize = normalizeTextSize(o.optString("textSize", ""));
        }
        if (o.has("fallEnabled")) st.fallEnabled = o.optBoolean("fallEnabled", true);
        if (o.has("fallIntervalSeconds")) {
            st.fallIntervalSeconds = clampFallInterval(
                    o.optInt("fallIntervalSeconds", 60));
        }
        if (o.has("fallStyle") && normalizeFallStyle(o.optString("fallStyle", "")) != null) {
            st.fallStyle = normalizeFallStyle(o.optString("fallStyle", ""));
        }
        if (o.has("fallMaxCards")) {
            st.fallMaxCards = clampFallMaxCards(o.optInt("fallMaxCards", 1));
        }
        if (o.has("fallSize") && normalizeFallSize(o.optString("fallSize", "")) != null) {
            st.fallSize = normalizeFallSize(o.optString("fallSize", ""));
        }
        if (o.has("fallShape") && normalizeFallShape(o.optString("fallShape", "")) != null) {
            st.fallShape = normalizeFallShape(o.optString("fallShape", ""));
        }
        if (o.has("fallAlpha")) st.fallAlpha = clampAlpha(o.optDouble("fallAlpha", 0.9), 0.3);
        if (o.has("fallDurationSeconds")) {
            st.fallDurationSeconds = clampFallDuration(o.optInt("fallDurationSeconds", 8));
        }
        if (o.has("fallLane") && normalizeFallLane(o.optString("fallLane", "")) != null) {
            st.fallLane = normalizeFallLane(o.optString("fallLane", ""));
        }
        if (o.has("fallTextSize") && normalizeTextSize(o.optString("fallTextSize", "")) != null) {
            st.fallTextSize = normalizeTextSize(o.optString("fallTextSize", ""));
        }
        if (o.has("widgetSymbolAlpha")) {
            st.widgetSymbolAlpha = clampAlpha(o.optDouble("widgetSymbolAlpha", 0.75), 0.3);
        }
        if (o.has("rotationEnabled")) st.rotationEnabled = o.optBoolean("rotationEnabled", true);
        if (o.has("quietHours")) st.quietHours = normalizeQuietHours(o.optString("quietHours", ""));
        return st;
    }

    /** "সব" / "all" / "" all mean: no category filter. */
    public static String normalizeCategory(String v) {
        if (v == null) return "";
        v = v.trim();
        return (v.equals("সব") || v.equalsIgnoreCase("all")) ? "" : v;
    }

    /** transparent/light/medium/dense (or 0/25/50/75) -> opacity step, -1 invalid. */
    public static int normalizeOpacity(String v) {
        if (v == null) return -1;
        v = v.trim().toLowerCase();
        if (v.equals("transparent") || v.equals("0")) return 0;
        if (v.equals("light") || v.equals("25")) return 25;
        if (v.equals("medium") || v.equals("50")) return 50;
        if (v.equals("dense") || v.equals("75")) return 75;
        return -1;
    }

    /** Accent preset name or null when invalid. */
    public static String normalizeAccent(String v) {
        if (v == null) return null;
        v = v.trim().toLowerCase();
        if (v.equals("wallpaper") || v.equals("gold") || v.equals("mint")
                || v.equals("violet") || v.equals("rose")) return v;
        return null;
    }

    /** small/medium/large (or S/M/L) -> S/M/L, null when invalid. */
    public static String normalizeTextSize(String v) {
        if (v == null) return null;
        v = v.trim().toLowerCase();
        if (v.equals("small") || v.equals("s")) return "S";
        if (v.equals("medium") || v.equals("m")) return "M";
        if (v.equals("large") || v.equals("l")) return "L";
        return null;
    }

    /** Falling-card interval seconds, clamped to 20-600. */
    public static int clampFallInterval(int seconds) {
        if (seconds < 20) return 20;
        if (seconds > 600) return 600;
        return seconds;
    }

    /** Falling cards at once: 1 or 2. */
    public static int clampFallMaxCards(int n) {
        return n >= 2 ? 2 : 1;
    }

    /** mix/bubble/bounce/leaf/parachute, null when invalid. */
    public static String normalizeFallStyle(String v) {
        if (v == null) return null;
        v = v.trim().toLowerCase();
        if (v.equals("mix") || v.equals("bubble") || v.equals("bounce")
                || v.equals("leaf") || v.equals("parachute")) return v;
        return null;
    }

    /** small/medium (or S/M) falling-bubble size, null when invalid. */
    public static String normalizeFallSize(String v) {
        if (v == null) return null;
        v = v.trim().toLowerCase();
        if (v.equals("tiny") || v.equals("t")) return "tiny";
        if (v.equals("small") || v.equals("s")) return "small";
        if (v.equals("medium") || v.equals("m")) return "medium";
        return null;
    }

    /** Falling-item max width in dp for a size (default small). */
    public static int fallBubbleMaxWidthDp(String size) {
        String s = normalizeFallSize(size);
        if ("tiny".equals(s)) return 88;
        return "medium".equals(s) ? 170 : 114;
    }

    /** Falling-item width as a fraction of screen width. */
    public static float fallBubbleWidthFraction(String size) {
        String s = normalizeFallSize(size);
        if ("tiny".equals(s)) return 0.24f;
        return "medium".equals(s) ? 0.46f : 0.31f;
    }

    /** Max chars of falling-item text for a size (default small). */
    public static int fallTextMaxChars(String size) {
        String s = normalizeFallSize(size);
        if ("tiny".equals(s)) return 28;
        return "medium".equals(s) ? 50 : 36;
    }

    /** text (default chat-bubble) / mix / leaf/bubble/petal/flower
     *  shape (blob = flower), null invalid. */
    public static String normalizeFallShape(String v) {
        if (v == null) return null;
        v = v.trim().toLowerCase();
        if (v.equals("text") || v.equals("mix") || v.equals("leaf") || v.equals("bubble")
                || v.equals("petal") || v.equals("flower")) return v;
        if (v.equals("blob")) return "flower";
        return null;
    }

    /** Resolves "mix" to one concrete shape by index 0-3. */
    public static String pickFallShape(String shape, int index) {
        String[] shapes = {"leaf", "bubble", "petal", "flower"};
        String s = normalizeFallShape(shape);
        if (s == null) return "text";
        if (s.equals("mix")) {
            return shapes[Math.abs(index) % shapes.length];
        }
        return s;
    }

    /** Resolves "mix" to one concrete style by index 0-3. */
    public static String pickFallStyle(String style, int index) {
        String[] styles = {"bubble", "bounce", "leaf", "parachute"};
        String s = normalizeFallStyle(style);
        if (s == null || s.equals("mix")) {
            return styles[Math.abs(index) % styles.length];
        }
        return s;
    }

    /** Alpha  min..1.0 (NaN -> default-ish min..1 handled by caller values). */
    public static double clampAlpha(double v, double min) {
        if (Double.isNaN(v)) return Math.max(min, 0.9);
        if (v < min) return min;
        if (v > 1.0) return 1.0;
        return v;
    }

    /** Falling duration seconds, clamped 4-15. */
    public static int clampFallDuration(int seconds) {
        if (seconds < 4) return 4;
        if (seconds > 15) return 15;
        return seconds;
    }

    /** random/left/center/right, null when invalid. */
    public static String normalizeFallLane(String v) {
        if (v == null) return null;
        v = v.trim().toLowerCase();
        if (v.equals("random") || v.equals("left") || v.equals("center")
                || v.equals("right")) return v;
        return null;
    }

    /** Lane centre as fraction of usable width; random uses given 0..1. */
    public static float fallLaneFraction(String lane, float random01) {
        String l = normalizeFallLane(lane);
        if ("left".equals(l)) return 0.08f;
        if ("center".equals(l)) return 0.5f;
        if ("right".equals(l)) return 0.92f;
        float r = random01 < 0f ? 0f : random01 > 1f ? 1f : random01;
        return r;
    }

    /** fallTextSize scale: S=0.85 M=1 L=1.18. */
    public static float fallTextScale(String size) {
        String s = normalizeTextSize(size);
        if ("S".equals(s)) return 0.85f;
        if ("L".equals(s)) return 1.18f;
        return 1f;
    }

    /** "23:00-06:00" valid range, "" when off/invalid/equal. */
    public static String normalizeQuietHours(String v) {
        if (v == null) return "";
        v = v.trim();
        if (v.isEmpty()) return "";
        String[] parts = v.split("-");
        if (parts.length != 2) return "";
        int a = parseTime(parts[0]), b = parseTime(parts[1]);
        if (a < 0 || b < 0 || a == b) return "";
        return String.format(java.util.Locale.US, "%02d:%02d-%02d:%02d",
                a / 60, a % 60, b / 60, b % 60);
    }

    /** True when minuteOfDay is inside quiet range (wraps midnight). */
    public static boolean inQuietHours(int minuteOfDay, String quietHours) {
        String q = normalizeQuietHours(quietHours);
        if (q.isEmpty()) return false;
        int a = parseTime(q.substring(0, 5)), b = parseTime(q.substring(6, 11));
        int m = ((minuteOfDay % 1440) + 1440) % 1440;
        if (a < b) return m >= a && m < b;
        return m >= a || m < b;
    }

    /** Shortens falling-card text with an ellipsis. */
    public static String truncateText(String text, int maxChars) {
        if (text == null) return "";
        String t = text.trim().replaceAll("\\s+", " ");
        if (t.length() <= maxChars) return t;
        return t.substring(0, Math.max(1, maxChars - 1)).trim() + "…";
    }

    static int parseTime(String t) {
        if (t == null) return -1;
        t = t.trim();
        int colon = t.indexOf(':');
        if (colon < 0) return -1;
        try {
            int h = Integer.parseInt(t.substring(0, colon).trim());
            int m = Integer.parseInt(t.substring(colon + 1).trim());
            if (h < 0 || h > 23 || m < 0 || m > 59) return -1;
            return h * 60 + m;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    // ---------------- current card ----------------

    /** Items after the category filter (falls back to all when empty). */
    public static List<Rotation.Item> eligible(Context ctx, Content content) {
        String filter = categoryFilter(ctx);
        if (filter.isEmpty()) return content.items;
        List<Rotation.Item> out = new ArrayList<>();
        for (Rotation.Item item : content.items) {
            if (filter.equals(item.category)) out.add(item);
        }
        return out.isEmpty() ? content.items : out;
    }

    public static Now now(Context ctx) {
        Content content = load(ctx);
        List<Rotation.Item> eligible = eligible(ctx, content);
        List<Integer> weights = new ArrayList<>();
        for (Rotation.Item item : eligible) {
            int k = knowState(ctx, item.id);
            weights.add(k == DONT_KNOW ? 3 : k == KNOW ? 1 : 2);
        }
        int interval = Rotation.effectiveInterval(
                content.intervalMinutes, intervalOverride(ctx));
        long nowMs = System.currentTimeMillis();
        // rotationEnabled=false or quiet hours: card stays put
        // (manual ‹ › / ✓ ✗ offset still works from the frozen slot).
        long computeMs = nowMs;
        if (!rotationEnabled(ctx) || inQuietHoursNow(ctx)) {
            long frozen = manualOffsetSetAt(ctx);
            computeMs = frozen > 0 ? frozen : 0L;
            // Scheduled sets: freeze at a fixed daytime instant.
            boolean timed = false;
            for (Rotation.Item it : eligible) if (it.timeMinutes >= 0) timed = true;
            if (timed) {
                java.util.Calendar cal = java.util.Calendar.getInstance();
                cal.setTimeInMillis(nowMs);
                cal.set(java.util.Calendar.HOUR_OF_DAY, 12);
                cal.set(java.util.Calendar.MINUTE, 0);
                cal.set(java.util.Calendar.SECOND, 0);
                computeMs = cal.getTimeInMillis();
            }
        }
        Rotation.Result result = Rotation.compute(eligible, weights, shuffle(ctx),
                interval, manualOffset(ctx), manualOffsetSetAt(ctx), computeMs);

        // A pinned card (tapped in the app list) wins until it expires.
        String pinnedId = prefs(ctx).getString(KEY_PINNED_ID, "");
        long pinnedUntil = prefs(ctx).getLong(KEY_PINNED_UNTIL, 0L);
        if (!pinnedId.isEmpty() && System.currentTimeMillis() < pinnedUntil) {
            for (int i = 0; i < eligible.size(); i++) {
                if (pinnedId.equals(eligible.get(i).id)) {
                    result = new Rotation.Result(i, i + 1, eligible.size(),
                            result.nextChangeMs, result.scheduled, result.slot);
                    break;
                }
            }
        }
        return new Now(content, eligible, result, eligible.get(result.index));
    }

    public static void pin(Context ctx, String cardId, long untilMs) {
        prefs(ctx).edit().putString(KEY_PINNED_ID, cardId)
                .putLong(KEY_PINNED_UNTIL, untilMs).apply();
    }

    /** True while a list-tapped pinned card is still winning. */
    public static boolean isPinnedActive(Context ctx) {
        String id = prefs(ctx).getString(KEY_PINNED_ID, "");
        return !id.isEmpty()
                && System.currentTimeMillis() < prefs(ctx).getLong(KEY_PINNED_UNTIL, 0L);
    }

    public static void clearPin(Context ctx) {
        prefs(ctx).edit().remove(KEY_PINNED_ID).remove(KEY_PINNED_UNTIL).apply();
    }

    // ---------------- study state ----------------

    public static int knowState(Context ctx, String cardId) {
        try {
            JSONObject map = new JSONObject(prefs(ctx).getString(KEY_KNOW, "{}"));
            return map.optInt(cardId, 0);
        } catch (Exception e) {
            return 0;
        }
    }

    public static void setKnowState(Context ctx, String cardId, int state) {
        try {
            JSONObject map = new JSONObject(prefs(ctx).getString(KEY_KNOW, "{}"));
            if (state == 0) map.remove(cardId);
            else map.put(cardId, state);
            prefs(ctx).edit().putString(KEY_KNOW, map.toString()).apply();
        } catch (Exception e) {
            // ignore: a lost mark is not fatal
        }
    }

    /** counts = {জানি, জানি না, বাকি} over the given items. */
    public static int[] progress(Context ctx, List<Rotation.Item> items) {
        int know = 0, dont = 0;
        for (Rotation.Item item : items) {
            int s = knowState(ctx, item.id);
            if (s == KNOW) know++;
            else if (s == DONT_KNOW) dont++;
        }
        return new int[]{know, dont, items.size() - know - dont};
    }

    public static boolean isFlipped(Context ctx, String cardId) {
        return cardId.equals(prefs(ctx).getString(KEY_FLIPPED_ID, ""));
    }

    public static void toggleFlip(Context ctx, String cardId) {
        prefs(ctx).edit().putString(KEY_FLIPPED_ID,
                isFlipped(ctx, cardId) ? "" : cardId).apply();
    }

    public static void clearFlip(Context ctx) {
        prefs(ctx).edit().remove(KEY_FLIPPED_ID).apply();
    }

    /** Chosen MCQ option for this card, or -1 when unanswered. */
    public static int answeredChoice(Context ctx, String cardId) {
        if (!cardId.equals(prefs(ctx).getString(KEY_ANSWERED_ID, ""))) return -1;
        return prefs(ctx).getInt(KEY_ANSWERED_CHOICE, -1);
    }

    /** Forgets the shown MCQ answer (score/mark already recorded stay). */
    public static void clearAnswered(Context ctx) {
        prefs(ctx).edit().remove(KEY_ANSWERED_ID).remove(KEY_ANSWERED_CHOICE).apply();
    }

    public static void answerMcq(Context ctx, Rotation.Item item, int choice, long slot) {
        SharedPreferences p = prefs(ctx);
        String scoreKey = item.id + "@" + slot;
        SharedPreferences.Editor e = p.edit()
                .putString(KEY_ANSWERED_ID, item.id)
                .putInt(KEY_ANSWERED_CHOICE, choice);
        if (!scoreKey.equals(p.getString(KEY_SCORED_KEY, ""))) {
            e.putString(KEY_SCORED_KEY, scoreKey)
                    .putInt(KEY_MCQ_ATTEMPTS, p.getInt(KEY_MCQ_ATTEMPTS, 0) + 1)
                    .putInt(KEY_MCQ_CORRECT, p.getInt(KEY_MCQ_CORRECT, 0)
                            + (choice == item.answerIndex ? 1 : 0));
        }
        e.apply();
        // Answering also teaches the rotation: right = জানি, wrong = জানি না.
        setKnowState(ctx, item.id, choice == item.answerIndex ? KNOW : DONT_KNOW);
    }

    public static int mcqAttempts(Context ctx) {
        return prefs(ctx).getInt(KEY_MCQ_ATTEMPTS, 0);
    }

    public static int mcqCorrect(Context ctx) {
        return prefs(ctx).getInt(KEY_MCQ_CORRECT, 0);
    }

    // ---------------- settings ----------------

    /**
     * Settings precedence: a manual change in the app is a local
     * override for that one setting; everything else follows the
     * online content.json "settings" (Ayaz-controlled), then defaults.
     */
    public static Settings remoteSettings(Context ctx) {
        Settings st = load(ctx).settings;
        return st == null ? new Settings() : st;
    }

    public static boolean isLocalOverride(Context ctx, String setting) {
        String all = prefs(ctx).getString(KEY_LOCAL_OVERRIDES, "");
        for (String part : all.split(",")) {
            if (part.equals(setting)) return true;
        }
        return false;
    }

    public static boolean hasLocalOverrides(Context ctx) {
        return !prefs(ctx).getString(KEY_LOCAL_OVERRIDES, "").isEmpty();
    }

    private static void markLocalOverride(Context ctx, String setting) {
        if (isLocalOverride(ctx, setting)) return;
        String all = prefs(ctx).getString(KEY_LOCAL_OVERRIDES, "");
        prefs(ctx).edit().putString(KEY_LOCAL_OVERRIDES,
                all.isEmpty() ? setting : all + "," + setting).apply();
    }

    /** Clears every local override: back to fully online/Ayaz-controlled. */
    public static void clearLocalOverrides(Context ctx) {
        clearPin(ctx);
        clearFlip(ctx);
        prefs(ctx).edit()
                .remove(KEY_LOCAL_OVERRIDES)
                .remove(KEY_INTERVAL_OVERRIDE)
                .remove(KEY_CATEGORY)
                .remove(KEY_SHUFFLE)
                .remove(KEY_TEXT_COLOR)
                .remove(KEY_TEXT_SIZE)
                .remove(KEY_ACCENT)
                .remove(KEY_OPACITY)
                .remove(KEY_FALL_ENABLED)
                .apply();
    }

    public static int manualOffset(Context ctx) {
        return prefs(ctx).getInt(KEY_OFFSET, 0);
    }

    public static long manualOffsetSetAt(Context ctx) {
        return prefs(ctx).getLong(KEY_OFFSET_SET, 0L);
    }

    public static void bumpManualOffset(Context ctx, int delta) {
        clearPin(ctx);
        clearFlip(ctx);
        prefs(ctx).edit()
                .putInt(KEY_OFFSET, manualOffset(ctx) + delta)
                .putLong(KEY_OFFSET_SET, System.currentTimeMillis())
                .apply();
    }

    /**
     * Effective interval override in minutes (0 = content intervalMinutes).
     * Local override wins; otherwise remote settings.intervalMinutes.
     */
    public static int intervalOverride(Context ctx) {
        if (isLocalOverride(ctx, SET_INTERVAL)) {
            return prefs(ctx).getInt(KEY_INTERVAL_OVERRIDE, 0);
        }
        Integer remote = remoteSettings(ctx).intervalMinutes;
        return remote == null ? 0 : remote;
    }

    public static void setIntervalOverride(Context ctx, int minutes) {
        markLocalOverride(ctx, SET_INTERVAL);
        prefs(ctx).edit().putInt(KEY_INTERVAL_OVERRIDE, minutes).apply();
    }

    public static String categoryFilter(Context ctx) {
        if (isLocalOverride(ctx, SET_CATEGORY)) {
            return prefs(ctx).getString(KEY_CATEGORY, "");
        }
        String remote = remoteSettings(ctx).category;
        return remote == null ? "" : remote;
    }

    public static void setCategoryFilter(Context ctx, String category) {
        clearPin(ctx);
        clearFlip(ctx);
        markLocalOverride(ctx, SET_CATEGORY);
        prefs(ctx).edit().putString(KEY_CATEGORY,
                normalizeCategory(category)).apply();
    }

    public static boolean shuffle(Context ctx) {
        if (isLocalOverride(ctx, SET_SHUFFLE)) {
            return prefs(ctx).getBoolean(KEY_SHUFFLE, true);
        }
        Boolean remote = remoteSettings(ctx).shuffle;
        return remote == null ? true : remote;
    }

    public static void setShuffle(Context ctx, boolean on) {
        markLocalOverride(ctx, SET_SHUFFLE);
        prefs(ctx).edit().putBoolean(KEY_SHUFFLE, on).apply();
    }

    public static boolean textIsBlack(Context ctx) {
        if (isLocalOverride(ctx, SET_TEXT_COLOR)) {
            return "black".equals(prefs(ctx).getString(KEY_TEXT_COLOR, "white"));
        }
        return "black".equals(remoteSettings(ctx).textColor);
    }

    public static void setTextBlack(Context ctx, boolean black) {
        markLocalOverride(ctx, SET_TEXT_COLOR);
        prefs(ctx).edit().putString(KEY_TEXT_COLOR, black ? "black" : "white").apply();
    }

    public static String textSize(Context ctx) {
        if (isLocalOverride(ctx, SET_TEXT_SIZE)) {
            return prefs(ctx).getString(KEY_TEXT_SIZE, "M");
        }
        String remote = remoteSettings(ctx).textSize;
        return remote == null ? "M" : remote;
    }

    public static void setTextSize(Context ctx, String size) {
        markLocalOverride(ctx, SET_TEXT_SIZE);
        prefs(ctx).edit().putString(KEY_TEXT_SIZE, size).apply();
    }

    /** Accent preset name: wallpaper (sky), gold, mint, violet, rose. */
    public static String accent(Context ctx) {
        if (isLocalOverride(ctx, SET_ACCENT)) {
            return prefs(ctx).getString(KEY_ACCENT, "wallpaper");
        }
        String remote = remoteSettings(ctx).accent;
        return remote == null ? "wallpaper" : remote;
    }

    public static void setAccent(Context ctx, String accent) {
        markLocalOverride(ctx, SET_ACCENT);
        prefs(ctx).edit().putString(KEY_ACCENT, accent).apply();
    }

    public static int accentColor(Context ctx) {
        String a = accent(ctx);
        if ("gold".equals(a)) return 0xFFE8B06D;
        if ("mint".equals(a)) return 0xFF7FE0C3;
        if ("violet".equals(a)) return 0xFFB79CFF;
        if ("rose".equals(a)) return 0xFFFF9DB4;
        return 0xFF8FCBF2; // wallpaper sky blue
    }

    /** Panel opacity step: 0, 25, 50 or 75 (percent glass). */
    public static int panelOpacity(Context ctx) {
        if (isLocalOverride(ctx, SET_OPACITY)) {
            return prefs(ctx).getInt(KEY_OPACITY, 50);
        }
        String remote = remoteSettings(ctx).opacity;
        int v = remote == null ? -1 : normalizeOpacity(remote);
        return v < 0 ? 50 : v;
    }

    public static void setPanelOpacity(Context ctx, int opacity) {
        markLocalOverride(ctx, SET_OPACITY);
        prefs(ctx).edit().putInt(KEY_OPACITY, opacity).apply();
    }

    // ---------------- falling overlay settings ----------------

    /** Falling study cards on/off (local toggle wins, else online, else on). */
    public static boolean fallEnabled(Context ctx) {
        if (isLocalOverride(ctx, SET_FALL)) {
            return prefs(ctx).getBoolean(KEY_FALL_ENABLED, true);
        }
        Boolean remote = remoteSettings(ctx).fallEnabled;
        return remote == null ? true : remote;
    }

    public static void setFallEnabled(Context ctx, boolean on) {
        markLocalOverride(ctx, SET_FALL);
        prefs(ctx).edit().putBoolean(KEY_FALL_ENABLED, on).apply();
    }

    /** Seconds between falling cards (20-600, default 60). */
    public static int fallIntervalSeconds(Context ctx) {
        Integer remote = remoteSettings(ctx).fallIntervalSeconds;
        return clampFallInterval(remote == null ? 60 : remote);
    }

    /** mix/bubble/bounce/leaf/parachute (default mix). */
    public static String fallStyle(Context ctx) {
        String remote = remoteSettings(ctx).fallStyle;
        return remote == null ? "mix" : remote;
    }

    /** 1 or 2 falling cards at once (default 1). */
    public static int fallMaxCards(Context ctx) {
        Integer remote = remoteSettings(ctx).fallMaxCards;
        return clampFallMaxCards(remote == null ? 1 : remote);
    }

    /** Falling shape: text (default chat-bubble), mix, or
     *  leaf/bubble/petal/flower. */
    public static String fallShape(Context ctx) {
        String remote = remoteSettings(ctx).fallShape;
        String shape = normalizeFallShape(remote);
        return shape == null ? "text" : shape;
    }

    /** Falling-item size: tiny, small (default) or medium. */
    public static String fallSize(Context ctx) {
        String remote = remoteSettings(ctx).fallSize;
        String size = normalizeFallSize(remote);
        return size == null ? "small" : size;
    }

    /** Falling shape transparency multiplier 0.3-1.0 (default 0.9). */
    public static float fallAlpha(Context ctx) {
        Double remote = remoteSettings(ctx).fallAlpha;
        return (float) clampAlpha(remote == null ? 0.9 : remote, 0.3);
    }

    /** Falling duration seconds 4-15 (default 8; longer = slower). */
    public static int fallDurationSeconds(Context ctx) {
        Integer remote = remoteSettings(ctx).fallDurationSeconds;
        return clampFallDuration(remote == null ? 8 : remote);
    }

    /** random (default) / left / center / right. */
    public static String fallLane(Context ctx) {
        String lane = normalizeFallLane(remoteSettings(ctx).fallLane);
        return lane == null ? "random" : lane;
    }

    /** Falling text size S/M/L (default M). */
    public static String fallTextSize(Context ctx) {
        String size = normalizeTextSize(remoteSettings(ctx).fallTextSize);
        return size == null ? "M" : size;
    }

    /** Widget corner-symbol alpha 0.3-1.0 (default 0.75). */
    public static float widgetSymbolAlpha(Context ctx) {
        Double remote = remoteSettings(ctx).widgetSymbolAlpha;
        return (float) clampAlpha(remote == null ? 0.75 : remote, 0.3);
    }

    /** Widget card auto-rotation on/off (default on). */
    public static boolean rotationEnabled(Context ctx) {
        Boolean remote = remoteSettings(ctx).rotationEnabled;
        return remote == null ? true : remote;
    }

    /** Quiet range "23:00-06:00" or "" (default off). */
    public static String quietHours(Context ctx) {
        return normalizeQuietHours(remoteSettings(ctx).quietHours);
    }

    public static boolean inQuietHoursNow(Context ctx) {
        java.util.Calendar cal = java.util.Calendar.getInstance();
        int minute = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60
                + cal.get(java.util.Calendar.MINUTE);
        return inQuietHours(minute, quietHours(ctx));
    }
}
