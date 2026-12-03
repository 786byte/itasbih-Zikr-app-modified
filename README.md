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
  **Tap a zikr card to adjust it by hand**: +1 / −1, **Set count to…**, **Reset to 0**. Each change is saved as a `manual_adjust` event with the old and new value.
  The ring itself can't be reset from the phone, so the app keeps the ring's count as the reference and still credits only the next delta.
- **Today**: the five prayers, each with one status: Not prayed (grey), Prayed alone (green), Jamaat (blue), Jamaat in mosque (gold).
  A Quran checkbox with optional pages and minutes. Your own to-do items (tap **Edit** to add, rename, reorder or delete; defaults are given on first start).
  The duas due today are listed too. Use the date arrows or the calendar to fill in or fix past days.
  Optional evening reminder (Settings → Today reminder) when the day is not complete.
- **Duas** (Today → **My duas**): save a dua you heard at a mahfil or anywhere else, with its title, text (Arabic/Bangla/English), source and a note.
  Schedule it as **No schedule**, **Daily** or **Weekly on chosen days**. Example given on first start: Surah Al-Mulk every Friday. Due duas show on Today with a checkbox. Search by any word.
- **Debt (Qaza)**: per zikr, today's done / target / remaining, the total debt and the days it came from.
  **Pay** (type an amount), **Pay with ring** (ring counts go to that debt until it is 0), **Edit** (set the total), **Forgive** (asks first). Rules: **Count extra to debt** and **Debt start date**.
- **Analysis** (range 7 / 30 / 90 days / all): prayer %, jamaat %, mosque %, missed prayers, streaks of days with all five prayers; Quran days, pages and minutes;
  zikr bars per day with average and best day; the debt trend; and a month calendar coloured by how complete each day was.
- **Settings**: Today reminder, **Backup**, Edit zikr plan, Lab, the ring (scan / forget), vibrations at a target, brightness, advanced, About (version).
- **Plan**: add, rename, change the target of, reorder and delete zikr. The defaults are the three zikr with target 1000.
- **Lab**: raw commands with the ring's hex reply, a custom command box, a live hex log and **Share log**. Zikr counting is paused while Lab is open. When you leave Lab, the ring is set back to the current zikr.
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
- Every payment, edit and forgive is its own row, and is also written to the count log as a `debt` event, so nothing is lost.

## Backup (Google Drive, without internet permission)

The app never goes online. It writes the backup through Android's file picker (Storage Access Framework); the Google Drive app does the upload.

1. Install the **Google Drive** app on the phone and sign in there (not in Zikr Ring).
2. Open **Settings → Backup → Choose folder** and pick (or create) a folder in Drive, for example `Zikr Ring`. Tap **Use this folder / Allow**.
   If Drive does not offer folders on your phone, use **Choose file** instead and create `zikr-ring-backup.json` in Drive.
3. That's all. The permission is kept, so it works after a restart. The card shows the last backup time and whether it worked.

What is written:
- `zikr-ring-backup.json`: everything (plan, today's state, zikr per day, debt rows, prayers, Quran, to-dos, duas, the count/event log and settings). The ring's Bluetooth address is not included.
- `zikr-ring-count-log.csv` (folder mode only): `time, day, kind, ring_count, zikr, amount, note`.

When it runs: after a change (at most once a minute) and at day end. A copy is always kept on the phone first (app storage, `backup/`); if writing to Drive fails, it retries later.
**Back up now**, **Export CSV** (save anywhere), **Share backup** (send the JSON with any app) and **Restore…** (pick a backup JSON; it asks first and saves the current data as `before-restore.json` in the phone copy before replacing it).

## Permissions

Bluetooth (scan/connect), foreground service (connected device), notifications, and **RECEIVE_BOOT_COMPLETED** (to set the evening reminder again after a restart).
`WAKE_LOCK` comes from WorkManager (the backup job). There is **no INTERNET** and no network-state permission; they are removed in the manifest.

## How counting works

The app never assumes the ring goes back to 0 after a `0x39` write. It keeps `lastRingCount`, the last count the ring itself reported.

- Each `0x33` credits `count − lastRingCount` to the current zikr. If that fills the zikr, the remainder flows into the next ones, and after the last zikr it is kept as "extra".
- If `count < lastRingCount`, the ring was reset, so `count` is credited.
- A `0x39` write does not change `lastRingCount`. The app only remembers what it wrote (`writtenCount`). On the next tap, both are tried: `count − lastRingCount` (the ring ignored the write) and `count − writtenCount` (the ring took it). The smaller one that is not negative wins.
  So when the app switches zikr, neither the old ring count nor the remainder it wrote is credited again. The log says which case happened: "ring TOOK the 0x39 count" or "ring KEPT its own count".

- **Connected (A)**: when a target is reached, the app sends find-ring (N vibrations). Then it writes `0x39` with `currentCount = remainder` and the next zikr's target. Whether the ring really took that count is decided by the next tap, as described above. After the last zikr it vibrates and stays finished for the day.
- **Phone away (B)**: the ring keeps counting alone (1000, 1001, …). On reconnect, the app does **not** write `0x39` until it has seen the ring's count, so the offline counts are not wiped.
  The count arrives with the next tap. Example: from the start of the day, 2300 becomes 1000 + 1000 + 300. The ring is then set to `300 / 1000`.
- **Ring long-press reset (`0x3B`/`0x3C`)**: the count before the reset is credited and logged. The app then follows the ring from 0 and adds to what was already counted. It does not rewrite the ring.
- A ring count lower than the last one with no reset event (for example after a reboot) is treated as new counts from 0. A jump of more than 100,000 is treated as a bad read and ignored.
- **New day** at local midnight, Asia/Dhaka: back to zikr 1 and all counts 0. The ring is set to `0 / target` right away if it is connected, otherwise at the next sync.
  If the ring was away at midnight, taps made after the last sync are counted for the new day.
- **First use with a ring**: the ring's existing count is unknown. The first report counts as one tap and becomes the reference.
- Every credited count is saved in the local log with its time, zikr and ring count. **Share log** in Lab exports it as `count-log.csv` together with the hex log.

## Protocol notes (what is confirmed and what still needs Lab)

| Item | Status |
|---|---|
| Service 0x56FF, write 0x33F3 (with response), notify 0x33F4, frame `FE FC cmd 01 00 01 00 len payload` | From the HCI log. Implemented, with characteristics found by UUID. |
| `0x33` tap: count = u32 at payload offset 6 | From the HCI log. Used for everything. |
| Reading the count right after connect | **Not found yet.** The app waits for the next tap. Lab can show whether any reply to 0x25/0x35/0x37/0x2F holds the count. |
| Connect commands | Sent: 0x25, 0x45, 0x01 (time, epoch seconds), 0x03, 0x31, 0x35, 0x37, 0x2F, 0x3D. Not sent: 0x39 (it would overwrite the count) and 0x1A (bind token). Turn on 0x1A in Lab only if the ring ignores writes. |
| `0x3B` count-before layout | GUESS: same layout as 0x33, else a bare u32. Check in the hex log. |
| Vib byte of 0x39 | GUESS. The app sends 0 by default (Settings → Advanced). Lab test 3 shows what 10 does. |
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
  logic/ZikrEngine.kt     applies ring events to the plan, writes the ring, midnight rollover
  logic/DebtLogic.kt      pure debt rules (unit-tested); DebtRepo.kt saves and logs them
  logic/Stats.kt          numbers for Analysis (unit-tested); Checklist.kt for to-dos and duas
  data/                   Room (plan, day state, count log, prayers, to-dos, duas, debt), settings, hex log file
  data/Backup*.kt         backup JSON/CSV, WorkManager job, restore
  service/RingService.kt  foreground service (connectedDevice); Reminder.kt evening reminder
  ui/                     Compose screens
```
