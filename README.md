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

- **Home**: a "Caught up" card after a reconnect ("Offline: … credited"), big count for the current zikr, `x / target`, progress for every zikr and the connection status.
  **Ring battery x%** shows once the ring reports it. At 25% or less a card warns: "Low battery: the ring vibration may stop".
  **Tap a zikr card to adjust it by hand**: +1 / −1, **Set count to…**, **Reset to 0**. Each change is saved as a `manual_adjust` event with the old and new value.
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
- **Settings**: Today reminder, **Backup**, Edit zikr plan, Lab, the ring (scan / forget), vibrations at a target, brightness, advanced, About (version).
- **Quick buttons** (Home, under the current zikr): **+1 / +10 / +100** (change the amounts in Settings → Quick buttons, up to 5) and **Complete**, which asks first and then adds exactly what is left to reach the target; an Undo bar stays for 5 seconds, and **Undo last** stays until midnight.
  Each quick add is saved as a `manual_add` event with the old and new value and the time, and counts for the day, debt and Analysis like any count. It never changes the ring's saved count (`lastRingCount`), never writes a count into the ring and never vibrates.
  If Complete moves on to the next zikr, the ring gets its new task (`0x39` with the ring's own latest reading, no vibration).
- **Widget** (long-press the home screen → Widgets → Zikr Ring): **Zikr (small)** 2x2 and **Zikr (wide)** 4x2. Shows the zikr name, count / target, a progress bar and the ring battery last seen.
  Buttons +1 / +10 / +100 (the small one shows the first three amounts) and **Complete** (a small confirm dialog, then Undo for 5 seconds); the wide one also has **Undo**. It works when the app is closed: the tap is saved straight to the phone's database, then all widgets refresh. A ring count refreshes them too. Tap the title to open the app.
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

The ring keeps its own running count; writing `0x39` never resets it. The app saves `lastRingCount` (the last ring count already credited) and the time it was saved in Room, after every change, so it survives disconnects, app kills and reboots.

- Every ring count (`0x33`) credits ONLY `ringNow − lastRingCount`. It fills the current zikr; the rest flows into the next ones, and after the last zikr it is "extra" (which pays the oldest debt if **Count extra to debt** is on).
- `lastRingCount` is stored in Room with the zikr, the phone time and the ring's own timestamp. It is never taken from the app's zikr count, never set to 0 by a connect, a 0x39 write, a zikr switch, a manual edit or a day change.
- Connecting never credits anything by itself. **Connect window**: after a (re)connect, the ring's readings are held until it is quiet for 1.5 s (at most 10 s); then only the HIGHEST reading is used and `highest − lastRingCount` is credited silently. With no new taps it is 0. A replay of old records (1, 2, 3 … 300) can therefore never be counted again.
- Readings closer than 80 ms apart are a burst (a replay), never live taps and never a reset.
- Only a trusted reading moves `lastRingCount`:
  - **Lower than saved**, with an old ring timestamp (older than the last reading, or more than 2 minutes old): an old record (history the ring replays at connect). Ignored.
  - **Lower than saved**, fresh: kept as "pending" only. If the next reading continues from it (1 to 3 more), it was a reset: that reading is credited (all taps since the reset) and a warning event is logged ("ring count went down: old to new, maybe a hand reset while offline"). If the next reading is at or above the saved count, the low value was a stray frame and is dropped.
  - **A jump of more than 100,000**: a misread. Ignored, the saved count stays.
- `0x3B`/`0x3C` reset frames never move the saved count, unless a `0x3B` comes live and matches the last count.
- Every connect logs `CONNECT lastRingCount=<x> …` and every reading logs `lastRingCount=<x> ringNow=<y> delta=<y-x> credited=<n> (reason)`.
- The ring ADOPTS the `currentCount` of a `0x39` write. So `0x39` is written only with the ring's latest real reading in this connection as `currentCount` (never the app's count, never the saved count) and `target` = that reading + what is left of the zikr, vibration byte 0. With no reading yet in this connection, nothing is written. Every write is logged: `0x39 SENT currentCount=… target=… zikr=… vib=0`.
- At connect, if every settled reading is lower than the saved count (and it was not a fast replay), the ring was reset by hand while away: the highest reading becomes the new `lastRingCount` and is credited.
- `0x3B`/`0x3C` arriving within 3 s after our own `0x39` are the ring's reply, not a hand reset, and are ignored.
- Choosing the same ring again in Settings (also after "Forget ring") keeps the saved count. Only a different ring starts from "unknown".
- Manual edits (+1 / −1 / set / reset) change only the app's count, never `lastRingCount`.
- **Catch-up**: the first ring count after a (re)connect, or any jump of more than 3, is credited silently. Home shows "Offline: 100 Durood, 200 Alhamdulillah credited", and one notification appears if the app is in the background. The ring then gets the current zikr's task (`0x39`, vibration byte 0).
- **New day** at local midnight, Asia/Dhaka: back to zikr 1, counts 0, `lastRingCount` kept. A shortfall becomes debt.
- **First use with a new ring**: its count is unknown, so the first report counts as one tap and becomes the reference.
- A jump of more than 100,000 is treated as a bad read and ignored.

### When the ring vibrates

- Find-ring (`0x04`) is sent ONLY when a **live tap** (delta 1 to 3, after the first count since the connect) makes the current zikr reach its target. At most once per day, zikr and round (a manual edit below the target starts a new round). The flag is saved, so a repeated notification, a reconnect or an app restart cannot repeat it.
- Never on reconnect, catch-up, manual edits, debt changes (pay mode included), day change, leaving Lab, or app start.
- `0x39` is always written with vibration byte 0, so the ring does not vibrate by itself every N counts.
- Every `0x04` is logged with its reason, for example `VIBRATE: live tap reached 1000/1000 for Durood`. Settings and Lab test buttons log `VIBRATE: Settings test button` / `VIBRATE: Lab button …`.
  If the ring vibrates and there is no `VIBRATE:` line at that time, the ring did it by itself (for example its own prayer alarms set by the original app).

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
