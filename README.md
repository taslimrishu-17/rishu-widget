# Rishú Widget

Online-based study app + liquid-glass home-screen widget for Rishú's phone.
Vocabulary / flashcard / MCQ / info cards rotate on the home screen at a set
interval (or at scheduled times), so study keeps catching his eye while he
uses the phone. Ayaz changes `content.json` in this repo and the widget
updates itself — **no app update needed**.

- App: `com.taslim.rishuwidget`, v1.14, native Java, minSdk 24 / targetSdk 34
- Content: `content.json` in this repo, served by GitHub Pages
  (`https://taslimrishu-17.github.io/rishu-widget/content.json`),
  raw GitHub URL as fallback, last cached copy offline
- Web view of the same cards: `index.html` (GitHub Pages root)
- App UI language: English (all settings/labels); study card content
  itself may be Bangla (e.g. word meanings)

> ⚠️ **This repository is public.** Anyone can read `content.json`.
> Never put secret or private information in the cards.

## How Ayaz updates the cards

Edit `content.json` on the `main` branch and push. Widgets refetch about
every 30 minutes, at each rotation, on ⟳ tap, and when the app opens.

```json
{
  "version": 1,
  "intervalMinutes": 15,
  "settings": { ...remote settings, see below... },
  "items": [ ...cards... ]
}
```

- `intervalMinutes` — default rotation interval.

### Remote settings (Ayaz controls everything online)

Rishú does **not** open phone/app settings. He tells Ayaz; Ayaz edits
`settings` in `content.json` and pushes; app + widget apply it on the
next fetch (about every 30 minutes, at each rotation, on ⟳, on app
open) and reschedule rotation accordingly. Every field is optional —
omit a field to leave that setting at its default. Invalid values are
ignored.

```json
"settings": {
  "intervalMinutes": 15,
  "category": "সব",
  "shuffle": true,
  "opacity": "medium",
  "accent": "wallpaper",
  "textColor": "white",
  "textSize": "medium",
  "fallEnabled": true,
  "fallIntervalSeconds": 60,
  "fallStyle": "mix",
  "fallMaxCards": 1,
  "fallSize": "small",
  "fallShape": "text",
  "fallAlpha": 0.9,
  "fallDurationSeconds": 8,
  "fallLane": "random",
  "fallTextSize": "medium",
  "widgetSymbolAlpha": 0.75,
  "rotationEnabled": true,
  "quietHours": ""
}
```

| Field | Allowed values | Meaning |
|---|---|---|
| `intervalMinutes` | positive number (e.g. 5, 10, 15, 30, 60, 180, 360, 720, 1440) | minutes between card changes; wins over top-level `intervalMinutes` |
| `category` | `"সব"` / `"all"` / `""`, or an exact card `category` name | which study set rotates |
| `shuffle` | `true` / `false` | shuffle each cycle, or সিরিয়াল order |
| `opacity` | `"transparent"` / `"light"` / `"medium"` / `"dense"` (or 0/25/50/75) | widget glass panel density; transparent = text only |
| `accent` | `"wallpaper"` (sky blue) / `"gold"` / `"mint"` / `"violet"` / `"rose"` | accent colour |
| `textColor` | `"white"` / `"black"` | widget text colour |
| `textSize` | `"small"` / `"medium"` / `"large"` (or S/M/L) | widget main-text size |
| `fallEnabled` | `true` / `false` | falling study cards over other apps on/off |
| `fallIntervalSeconds` | 20-600 (default 60) | seconds between falling cards |
| `fallStyle` | `"mix"` / `"bubble"` / `"bounce"` / `"leaf"` / `"parachute"` | falling animation style |
| `fallMaxCards` | `1` / `2` (default 1) | cards at once; 2 = sometimes a second, staggered |
| `fallSize` | `"tiny"` / `"small"` (default) / `"medium"` | falling-item size (small ≈ 98-114dp wide, tiny ≈ 80-88dp, medium ≈ 148-170dp) |
| `fallShape` | `"text"` (default) / `"mix"` / `"leaf"` / `"bubble"` / `"petal"` / `"flower"` | falling-item look; text = chat-message bubble (dark glass, one line “Word — meaning”, left-aligned, width wraps the measured text: min ~80dp, max 96% of screen width; font auto-shrinks 15sp→10sp so the full line fits on one line, then wraps to as many lines as needed — never truncated); mix = a different shape each time |
| `fallAlpha` | 0.3-1.0 (default 0.9) | falling-shape transparency |
| `fallDurationSeconds` | 4-15 (default 8) | fall speed; longer = slower |
| `fallLane` | `"random"` (default) / `"left"` / `"center"` / `"right"` | where it falls |
| `fallTextSize` | `"small"` / `"medium"` (default) / `"large"` | falling-item text scale |
| `widgetSymbolAlpha` | 0.3-1.0 (default 0.75) | widget corner-symbol transparency |
| `rotationEnabled` | `true` (default) / `false` | widget card auto-rotation on/off (manual ‹ › still works) |
| `quietHours` | `"23:00-06:00"` or `""` (default off) | no falling cards and no rotation change in this range |

If Rishú ever changes a setting manually in the app, that becomes a
local override for **that one setting only** (the app shows
"⚙ কিছু settings ফোনে বদলানো আছে"); all other settings keep following
online. Tapping **"অনলাইন settings-এ ফিরে যাও"** in the app clears
every local override and returns to fully Ayaz-controlled. When no
override exists the app shows "⚙ settings অনলাইন থেকে চলছে".
- Every card should have a stable unique `id` (জানি/জানি না marks and
  smart rotation are stored per id; without an id, a content hash is used,
  so editing the text resets its mark) and a `category` (study set —
  the app shows filter chips: সব + each category).

### Card types

**Vocabulary** — word in front, tap ⇋ for meaning:

```json
{"id": "vocab-diligent", "type": "vocab", "category": "Vocabulary",
 "word": "Diligent", "meaning": "পরিশ্রমী",
 "synonym": "Hardworking", "antonym": "Lazy",
 "example": "He is diligent in his studies."}
```

`synonym`, `antonym`, `example` are optional.

**Flashcard** — front/back:

```json
{"id": "flash-1", "type": "flashcard", "category": "Flashcard",
 "front": "Synonym মানে কী?",
 "back": "সমার্থক শব্দ — একই বা কাছাকাছি অর্থের শব্দ।"}
```

**MCQ** — options tappable in the widget, instant green/red feedback:

```json
{"id": "mcq-1", "type": "mcq", "category": "MCQ",
 "question": "Which word means ‘very happy’?",
 "options": ["Sad", "Joyful", "Tired", "Angry"],
 "answerIndex": 1,
 "explanation": "Joyful মানে খুব আনন্দিত।"}
```

`answerIndex` is 0-based. `explanation` is optional. Answering also marks
the card জানি (correct) / জানি না (wrong) for smart rotation.

**Info** — plain title/body (also the fallback when `type` is missing):

```json
{"id": "info-1", "type": "info", "category": "তথ্য",
 "title": "মনে রেখো", "body": "আজকের পড়া শেষ করে ঘুমাও।"}
```

### Scheduled-time mode

Add `"time": "HH:mm"` (24-hour) to cards and they show at fixed times of
day instead of rotating by interval — the latest card whose time has
passed shows; before the first time of the day, yesterday's last card shows:

```json
{"id": "morning", "type": "info", "category": "তথ্য", "time": "06:00",
 "title": "সকাল", "body": "ফজরের পর vocabulary revision।"}
{"id": "night", "type": "info", "category": "তথ্য", "time": "22:00",
 "title": "রাত", "body": "ঘুমানোর আগে আজকের ভুলগুলো দেখো।"}
```

If any card in the selected set has a `time`, scheduled mode applies to
that set (untimed cards in the set are skipped in rotation but still
listed in the app).

### Smart rotation

- জানি না cards repeat sooner (weight 3), unmarked cards weight 2,
  জানি cards appear less often (weight 1).
- Shuffle (default on) reshuffles each cycle; সিরিয়াল mode keeps order.
- ‹ › move manually; ✗ (জানি না) / ✓ (জানি) mark and advance.

## Widget

Dark liquid-glass panel matched to Rishú's wallpaper (near-black, sky blue
`#8FCBF2`, warm gold `#E8B06D`). Android widgets cannot do real backdrop
blur, so it is a frosted-look translucent rounded panel; opacity is
adjustable in the app from ০% (fully transparent, text only) to ঘন glass.
Accent colour presets, text colour (সাদা/কালো) and text size (ছোট/মাঝারি/বড়)
are also in the app under "Widget-এর চেহারা".

Add it: home screen long-press → **Widgets** → **Rishú Widget** → place it.
Default size is a slim **4×2 strip** — it never takes the full screen by
itself. **Resize it freely** (long-press the placed widget, drag the
handles): shrink down to about 110×70dp or grow as large as he likes,
wider or taller; the layout and font size adapt to the height — at slim
heights the chrome shrinks/hides and the main text gets smaller so 1-2
full lines always fit and scroll for more, never clipped. MCQ cards are
most comfortable taller.

**Long cards scroll inside the widget.** If a card's text is long
(vocab meaning/example, flashcard back, info body, even a long MCQ
question or its explanation), drag on the text to scroll it within the
widget; there are no header/footer/label rows — the study text fills
the whole widget, with only tiny transparent symbols overlaid in the
bottom corner on top of the text (MCQ options are a compact overlay
row), and
scrolling resets to the top when the card changes. Nothing is truncated
with "…" — in the widget, the app, or the web page. Ayaz can safely put
long paragraphs in `content.json`.

In-widget actions are tiny transparent symbols overlaid in the bottom
corner, taking no layout space: ⇋ flip, MCQ option tap, ✗ জানি না / ✓ জানি,
‹ › prev/next, ⟳ refresh; tapping the card text opens the app. The
same symbol style is used in the app and on the web page.

Phone back button/gesture works like a smart app (predictive back on
Android 13+): flipped card → unflip, answered MCQ → clear answer,
pinned card → unpin, category filter → সব, scrolled down → top,
only then exit.

## Building the APK

Manual build, no Gradle: JDK 17 + Android SDK 34 (build-tools 34.0.0).
Source is in `android/`; `android/build.sh` compiles, dexes, aligns and
signs. The signing keystore is **not** in this repo (see `.gitignore`) —
future updates must be signed with the same keystore or Android will
refuse to install them over the old version.

Permissions: `INTERNET`, `RECEIVE_BOOT_COMPLETED`,
`REQUEST_INSTALL_PACKAGES` (auto-update install screen),
`SYSTEM_ALERT_WINDOW` (falling cards), `FOREGROUND_SERVICE` +
`FOREGROUND_SERVICE_SPECIAL_USE`, `POST_NOTIFICATIONS`
(falling-card service notice) and
`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` (Samsung must not kill the
falling-card service). The app's 🔐 অনুমতি checklist shows each
one-time permission with ✓/বাকি and a button to its settings screen:
overlay, notification, unknown-app install (auto-update), battery
unrestricted, plus widget placement. Rotation and
refetch use inexact alarms (`setAndAllowWhileIdle`) — no exact-alarm
permission, so a change may land a few minutes late while the phone sleeps.

## Falling study cards

While other apps are in use, a small chat-message bubble
(`fallShape` `"text"`, the default: semi-transparent dark glass,
rounded, text left-aligned like a message in one line
(“Word — meaning”); the bubble sizes itself to the measured text
(min ~80dp, max 96% of screen width; font auto-shrinks
15sp→10sp so the full line fits, then unlimited wrap, never truncated,
no fixed width truncating the meaning); leaf /
bubble / petal / flower / mix remain available remotely) drops simply
from the top of the screen down every `fallIntervalSeconds`
(default 60), swaying/fluttering in rotating styles (bubble sway,
bounce, leaf flutter, parachute) — 1 at a time, sometimes 2 when
`fallMaxCards` is 2, never a constant rain. The item does not react
to tap at all: the overlay is touch-through
(`FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE`), so every tap goes to
the app underneath and works normally while the item falls past. It pauses with the screen off/locked and inside
Rishú Widget itself.

Needs the one-time "draw over other apps" permission (the app shows a
English prompt/button to the system setting; the service then starts
by itself). A foreground service with a minimal low-importance
notification keeps it alive; it restarts after reboot when enabled +
permitted (if Android blocks the boot start, opening the app once
starts it). If cards stop appearing, Samsung battery optimisation
may have killed the service — set the app's battery use to
Unrestricted. In-app চালু/বন্ধ toggle is a local override like other
settings; "অনলাইন settings-এ ফিরে যাও" returns control online.

## Auto-update

On app open the app checks `version.json` online (at most once per
6 hours). If `versionCode` is newer, it downloads the APK from
`apkUrl` in the background and opens Android's install screen — one
Install tap (silent install is not possible). A downloaded version is
never downloaded again; the install prompt shows at most once a day.

Release steps for Ayaz: bump versionCode/versionName, build + sign
with the same keystore, publish the GitHub Release with the APK, and
update `version.json` **last** (versionCode, versionName, apkUrl).
Release notes stay minimal.
