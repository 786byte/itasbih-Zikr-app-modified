# Zikr Ring

A small offline Android app for the iTasbeeh Salam smart tasbih ring. It uses Bluetooth LE only.
It has no internet permission, no login, no ads and no analytics. Backups go only to a file you choose (for example in Google Drive). Everything is stored on the phone (Room database).

## Build

You need JDK 17+ and the Android SDK (platform 35). The easiest way is Android Studio: open the folder and press Run.

From the command line:

```bash
echo "sdk.dir=/path/to/Android/Sdk" > local.properties   # Android Studio writes this for you
./gradlew testDebugUnitTest      # unit tests for the distribution logic and the protocol
./gradlew assembleDebug          # -> app/build/outputs/apk/debug/app-debug.apk
```

## Sideload

1. Copy `app-debug.apk` to the phone, open it, and allow "install unknown apps" for the file manager.
   Or use USB: `adb install -r app/build/outputs/apk/debug/app-debug.apk`.
2. Open **Zikr Ring** and allow Bluetooth and notifications.
3. **Unpair the ring from the original iTasbeeh app** (or close that app), so the ring is free.
4. Go to **Settings → Scan** and tap your ring. A ring that advertises service 0x56FF is marked and listed first.
5. Tap the ring once. The Home screen shows the count.

Keep the "Ring connection" notification. It is the foreground service that keeps the link alive and reconnects when the ring comes back in range.
If your phone kills background apps (Xiaomi, Oppo, Samsung and others), set Zikr Ring's battery use to **Unrestricted**.
The service does not start by itself after a phone restart. Open the app once after a reboot.

## Screens

Tabs at the bottom: **Home | Today | Debt | Analysis | Settings**.

- **Home**: big count for the current zikr, `x / target`, progress for every zikr and the connection status.
  **Ring battery x%** shows once the ring reports it. At 25% or less a card warns: "Low battery: the ring vibration may stop".
  The ring itself can't be reset from the phone, so the app keeps the ring's count as the reference and still credits only the next delta.
- **Today**: the five prayers, each with one status: Not prayed (grey), Prayed alone (green), Jamaat (blue), Jamaat in mosque (gold).
  A Quran checkbox with optional pages and minutes. Your own to-do items (tap **Edit** to add, rename, reorder or delete; defaults are given on first start).
  The duas due today are listed too. Use the date arrows or the calendar to fill in or fix past days.
  Optional evening reminder (Settings → Today reminder) when the day is not complete.
- **Duas** (Today → **My duas**): save a dua you heard at a mahfil or anywhere else, with its title, text (Arabic/Bangla/English), source and a note.
  Schedule it as **No schedule**, **Daily** or **Weekly on chosen days**. Example given on first start: Surah Al-Mulk every Friday. Due duas show on Today with a checkbox. Search by any word.
- **Debt (Qaza)**: the total debt of all zikr at the top. Below, one card per zikr (any zikr you add too) with today's done / left, its own total and its debt by day ("3 Dec: 100", "4 Dec: 250", with "paid" or "40 left").
  Tap a dated row to change its number or delete it. Tap the total to set the debt to a number. **Add debt** (pick a day and an amount), **Clear debt** (asks first), **Pay**, **Pay with ring**.
  Every change is saved as a `debt` event with the old and new value and the time.
- **Analysis** (range 7 / 30 / 90 days / all): prayer %, jamaat %, mosque %, missed prayers, streaks of days with all five prayers; Quran days, pages and minutes;
  zikr bars per day with average and best day; the debt trend; and a month calendar coloured by how complete each day was.
- **Hijri calendar**: dates are shown as Hijri everywhere (Home, Today, Debt, Analysis), with the Gregorian date small. Debt rows and the Analysis calendar and monthly totals are grouped by Hijri month (Muharram … Dhul Hijjah). Offline: java.time's HijrahChronology (Umm al-Qura), with the arithmetic calendar as a fallback.
  **Settings → Hijri date adjustment**: −2 to +2 days, or tap "Today is 1 Rajab" (etc.) when the local moon sighting differs. Saved, and in the backup. The day itself still changes at local midnight (Asia/Dhaka). The CSV has a `hijri_date` column and keeps the Gregorian `day` column.
- **Start fresh from today** (Settings, asks first): saves a backup file (in the app and to your backup location, with a **Share that backup file** button), then deletes ALL history: counts, the count log, debt, prayers, to-do and dua ticks and daily totals. Kept: the zikr list and targets, settings, to-do item names and saved duas. The ring's current reading becomes the starting point (or its next reading, if it is not connected), so old ring numbers are never credited. Nothing is written to the ring.
- **Settings**: Today reminder, **Backup**, Edit zikr plan, Lab, the ring (scan / forget), vibrations at a target, brightness, advanced, About (version).
- **Set 0 / Set complete**: every zikr has exactly these two buttons (Home and the widget). Set 0 makes today's count of that zikr 0; Set complete makes it the zikr's target and the next zikr starts. Both ask first and offer **Undo** for 5 seconds. **Tap the big count** (or a zikr card) to type a number.
  They change only the app's count (saved as `manual_set` events with the old and new value): never `lastRingCount`, never a count written into the ring, never a vibration. If the active zikr changes, the ring gets one `0x39` with its own latest reading.
- **Widget** (long-press the home screen → Widgets → Zikr Ring): **Zikr (small)** 2x2 and **Zikr (wide)** 4x2. Shows the current zikr, count / target, a progress bar and the ring battery last seen, with **Set 0** and **Set complete** (a small confirm dialog, then Undo for 5 seconds). Works when the app is closed; a ring count refreshes it. Tap the title to open the app.
- **Play (▶)**: on Home, tap ▶ on any unfinished zikr to recite it now, for example switch from Durood to Astaghfirullah half way. Durood keeps its count. Ring counts go to the chosen zikr until its target (it vibrates there as usual), then plan order continues with the first unfinished zikr. The ring gets the new task (`0x39`, no vibration). The choice is saved and ends at midnight.
- **Reorder**: on Home and in Plan, long-press a zikr (≡ handle) and drag it up or down; the phone gives a small vibration when it is picked up. The order is saved and is the order of auto-switching. No count is lost; if the active zikr changes, the ring gets its task (`0x39`, no vibration).
- **Plan**: add, rename, change the target of, reorder (drag) and delete zikr. The defaults are the three zikr with target 1000.
- **Lab** (Home → **Lab / log**, or Settings → Zikr and ring tools → Lab): raw commands with the ring's hex reply, a custom command box, a live hex log and **Share log**. Counting goes on while Lab is open; the tests pause it while they run, or use the **Counting** switch.
  **Vibration test**: find-ring with 1, 5 or 10 vibrations; the reply is in the log.
  The **"Does the count go back to 0?"** tests each send one command, wait for your next tap, and log the count before and after (`LAB RESULT: … → count WENT BACK TO 0 / count KEPT going`):
  1. `0x39` with taskId 1, then 2, then 3 (current 0, target 20). Use **Run 1 → 2 → 3** or one id at a time.
  2. `0x38` with taskId 0 (same payload shape).
  3. `0x3C` with payload `<time u32> 00 00 00 00 00 00 07 00 00 00 00 00` (the shape the ring sends after a hand reset).
  4. `0x39` with taskId 7 (the original app's), for comparison.
- The app version is shown on every screen header and in **Settings → About**.

## Look

Calm Islamic design: emerald green and warm gold on cream (light), midnight blue and gold (dark), with a very faint eight-point-star pattern drawn in vector. The current zikr sits under a mihrab arch, its Arabic text in Amiri (Naskh) with the transliteration below, and progress is a ring of 33 tasbih beads that light up in gold around the count. Titles use Reem Kufi; body text uses Hind Siliguri, so Bangla shows properly. Quiet animations only (the next bead glows, the number slides, a gentle gold pulse when a zikr is complete), light haptics, no sounds.
Each zikr can have its Arabic text (Plan → edit → Arabic); common zikr are filled in automatically. Fonts are bundled (SIL Open Font License, `app/src/main/assets/licenses`); nothing is downloaded.

## Debt (Qaza) rules

- At midnight (or the next time the app runs, if the phone was off), each zikr's shortfall for that day becomes a debt row for that day. Days the app never ran count as 0 done, so the full target becomes debt.
- **Count extra to debt** (default on): once all of today's targets are done, extra ring counts pay the **oldest** debt first, across all zikr.
- **Debt start date** (default: the day you install v0.3): days before it never create debt. Moving it earlier creates debt for those days now.
- Every payment, edit, add and clear is its own row (or a changed row), and is also written to the count log as a `debt` event ("debt of 2026-12-03 100 -> 80"), so nothing is lost.
- A deleted dated row is kept with amount 0, so that day never creates debt again.

## Backup (Google Drive, without internet permission)

The app never goes online. It writes the backup through Android's file picker (Storage Access Framework); the Google Drive app does the upload.

1. Install the **Google Drive** app on the phone and sign in there (not in Zikr Ring).
2. Open **Settings → Backup → Choose folder** and pick (or create) a folder in Drive, for example `Zikr Ring`. Tap **Use this folder / Allow**.
   If Drive does not offer folders on your phone, use **Choose file** instead and create `zikr-ring-backup.json` in Drive.
3. That's all. The permission is kept, so it works after a restart. The card shows the last backup time and whether it worked.

What is written:
- `zikr-ring-backup.json`: everything (plan, today's state, zikr per day, debt rows, prayers, Quran, to-dos, duas, the count/event log and settings). The ring's Bluetooth address is not included.
- `zikr-ring-count-log.csv` (folder mode only, also **Export CSV**): `time, day, kind, ring_count, zikr, amount, note`. All events first, then every dated debt row (kind `debt_shortfall`, `debt_payment`, `debt_added`, …, with the day it is for).

When it runs: after a change (at most once a minute) and at day end. A copy is always kept on the phone first (app storage, `backup/`); if writing to Drive fails, it retries later.
**Back up now**, **Export CSV** (save anywhere), **Share backup** (send the JSON with any app) and **Restore…** (pick a backup JSON; it asks first and saves the current data as `before-restore.json` in the phone copy before replacing it).

## Permissions

Bluetooth (scan/connect), foreground service (connected device), notifications, and **RECEIVE_BOOT_COMPLETED** (to set the evening reminder again after a restart).
`WAKE_LOCK` comes from WorkManager (the backup job). There is **no INTERNET** and no network-state permission; they are removed in the manifest.

## How counting works

One rule, in `logic/Counter.kt` (pure code, unit-tested). The app saves `lastRingCount` in Room after every change.

For every ring count reading R (`0x33`, including the first one after a connect):

- **R > lastRingCount**: credit exactly `R − lastRingCount` to the active zikr (the rest flows into the next ones, then "extra"); `lastRingCount = R`.
- **R = lastRingCount**: nothing.
- **R < lastRingCount**: the ring was reset by hand while away: credit R; `lastRingCount = R`.
- `lastRingCount` unknown (a new ring, or right after **Start fresh**): R becomes the baseline, nothing is credited.

Every reading logs one line: `R=<x> last=<y> delta=<d> credited=<n> reason=<live|connect|reset>`.

- **Hand reset while connected**: ONLY a `0x3C` frame whose count is 0 (then `lastRingCount = 0`). A `0x3B` alone is never a reset. Every `0x3B`/`0x3C` within 5 seconds after our own `0x39` is the ring's reply and is ignored (the ring answers each `0x39` with a `0x3B` about 30 ms later; in v0.8 and earlier that reply could look like a reset and the next tap credited the whole ring count again).
- **`0x39` (task)** is written ONLY when the active zikr or its target changes: a zikr is finished, Play, Set complete / Set 0, a target edit, reorder, a new day. Never after a plain tap, never just because the ring connected. It always carries `currentCount` = the ring's latest real reading in this connection (the ring adopts that number, so it never changes the ring's count) and vibration byte 0. A change made while the ring is away is written once, after the ring's first reading. Every write logs `0x39 SENT currentCount=…`.
- Manual changes (Set 0, Set complete, typing a number) change only the app's count, never `lastRingCount`.
- **New day** at local midnight, Asia/Dhaka: back to zikr 1, counts 0, `lastRingCount` kept. A shortfall becomes debt.
- Choosing the same ring again in Settings keeps the saved count. Only a different ring starts from "unknown".

### When the ring vibrates

- Find-ring (`0x04`) is sent ONLY for a **live tap** (delta exactly 1, while connected, not the first reading after a connect) that makes the active zikr reach its target.
- Everything else is silent: offline counts, reconnects, manual changes, debt, day change, Lab, app start.
- `0x39` always has vibration byte 0. Every `0x04` is logged with its reason (`VIBRATE: live tap reached 1000/1000 for Durood`). If the ring vibrates with no `VIBRATE:` line at that time, the ring did it by itself.

## Protocol notes (what is confirmed and what still needs Lab)

| Item | Status |
|---|---|
| Service 0x56FF, write 0x33F3 (with response), notify 0x33F4, frame `FE FC cmd 01 00 01 00 len payload` | From the HCI log. Implemented, with characteristics found by UUID. |
| `0x33` tap: count = u32 at payload offset 6 | From the HCI log. Used for everything. |
| Reading the count right after connect | **Not found yet.** The app waits for the next tap. Lab can show whether any reply to 0x25/0x35/0x37/0x2F holds the count. |
| Connect commands | Sent: 0x25, 0x45, 0x01 (time, epoch seconds), 0x03, 0x31, 0x35, 0x37, 0x2F, 0x3D. Not sent: 0x39 (it would overwrite the count) and 0x1A (bind token). Turn on 0x1A in Lab only if the ring ignores writes. |
| `0x3B` count-before layout | GUESS: same layout as 0x33, else a bare u32. Check in the hex log. |
| Vib byte of 0x39 | GUESS that non-zero makes the ring vibrate every N counts. The app always sends 0. |
| Brightness level 0 | GUESS. Use "Try minimum" and watch the LED. |
| Battery | From the `0x06` frame: first payload byte = percent (GUESS, e.g. `55 00` = 85%). Also the standard 0x180F service if the ring has it. |
| Service 0xFEF5 (firmware update) | Never touched. |

Every TX and RX frame is written to the log file in hex, `0x1D` health frames included. Each file is up to 8 MB, and one older file is kept. The only thing masked is the payload of the `0x1A` bind token. The Lab view can hide `0x1D` on screen, but the file keeps it.

## Code layout

```
app/src/main/java/com/zikr/ring/
  ble/Protocol.kt         frames, commands, parsing, multi-part reassembly
  ble/RingConnection.kt   scan, GATT connect/auto-reconnect, serialized writes, notifications
  logic/ZikrLogic.kt      pure distribution logic (unit-tested)
  logic/RingCore.kt       counting and vibration rules as a state machine (tested with a fake ring)
  logic/ZikrEngine.kt     applies ring events to the plan, writes the ring, midnight rollover
  logic/DebtLogic.kt      pure debt rules (unit-tested); DebtRepo.kt saves and logs them
  logic/Stats.kt          numbers for Analysis (unit-tested); Checklist.kt for to-dos and duas
  data/                   Room (plan, day state, count log, prayers, to-dos, duas, debt), settings, hex log file
  data/Backup*.kt         backup JSON/CSV, WorkManager job, restore
  service/RingService.kt  foreground service (connectedDevice); Reminder.kt evening reminder
  ui/                     Compose screens
```
