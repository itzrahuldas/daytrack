# DayTrack test script (Phase 7)

The main risk is an alarm that silently does not fire. Every test below ends the same way: **open the app, go to
Settings > Debug, tap "Copy log", and read the log.** A fired alarm shows `fired ... (on time)` or `(late Ns)`;
an alarm that did not fire shows `NOT FIRED`. If anything fails, paste the copied log to Claude with the fix-it prompt.

## Before you start

- Phone connected by USB (or Wi-Fi debugging) and unlocked. `adb devices` must list it. With two devices add
  `-s <name>` after `adb`. All commands below run in PowerShell on the PC.
- App package name: `com.example.daytrack`.
- Finished Setup first (all rows "Done", including the Samsung "Never sleeping apps" box).
- Handy commands you will use in several tests:

```powershell
adb shell "dumpsys alarm | grep com.example.daytrack"
```
Lists DayTrack's alarms that Android is holding (you should see several lines containing `com.example.daytrack`).

```powershell
adb shell "dumpsys notification --noredact | grep 'pkg=com.example.daytrack'"
```
Lists DayTrack notifications that are showing right now.

```powershell
adb logcat -d -s DayTrackAlarm DayTrackBoot DayTrackAction DayTrackRollover DayTrackWidget AndroidRuntime:E
```
Prints errors the app logged (empty output is good). Run `adb logcat -c` first to clear old lines.

**The test alarm:** Settings > Debug > "Test check-in" sets a real alarm for 1 minute from now. It ignores the
database, so it never changes your day. Its AlarmLog row is `TEST_CHECK_IN test`.

---

## 1. App swiped away, screen locked

**Why:** the alarm must wake a dead app process.

1. Open Settings > Debug and tap **Test check-in**. Note the time it shows ("Test alarm set for ...").
2. Press the Home button. Open recent apps and swipe DayTrack away.
3. Make sure the process is really gone (on the PC):
   ```powershell
   adb shell pidof com.example.daytrack
   ```
   If it prints a number, kill it hard:
   ```powershell
   adb shell run-as com.example.daytrack kill -9 (adb shell pidof com.example.daytrack)
   ```
   Run `adb shell pidof com.example.daytrack` again: it must print nothing.
4. Lock the phone (press the side button). Wait until 1 minute after the time from step 1.

**You should see:** the "Test check-in" notification appears on the lock screen within 1 minute of the set time, and
the phone turns the screen on or shows it. `Copy log` then shows `TEST_CHECK_IN test | set for ... | fired ... (on time) | notified`.

**Also check (the dangerous case, on purpose):** `adb shell am force-stop com.example.daytrack` is what a battery
manager does when it puts an app "to sleep". After it, `adb shell "dumpsys alarm | grep -c com.example.daytrack"`
prints `0` and nothing fires until you open the app once. Open DayTrack, then run the command again: the alarms are back,
and the log has a `RESCHEDULE | app start` row. This is why the Samsung "Never sleeping apps" step matters.

## 2. Doze (deep idle)

**Why:** Android delays ordinary work in Doze. Exact alarms must still fire.

1. Settings > Debug > **Test check-in**. Note the time.
2. Pretend the phone is on battery and idle:
   ```powershell
   adb shell dumpsys battery unplug
   adb shell dumpsys deviceidle force-idle
   adb shell input keyevent 223
   ```
   (`223` turns the screen off.) Check it worked:
   ```powershell
   adb shell dumpsys deviceidle get deep
   ```
   It must print `IDLE`.
3. Wait until 1 minute past the time from step 1.

**You should see:** the notification still arrives (on the S23 test run it was on the second), and the log says `on time`
or `late` by only a few seconds. Android limits "while idle" alarms in deep Doze (for an ordinary app roughly one every 9 minutes), so a
check-in could in theory be a little late; write down any lateness the log shows. The morning alarm uses a stronger
alarm-clock alarm.

**Undo both (always do this):**
```powershell
adb shell dumpsys deviceidle unforce
adb shell dumpsys battery reset
adb shell dumpsys deviceidle get deep
```
The last line must print `ACTIVE`. Wake the screen with `adb shell input keyevent 224`.

## 3. Phone reboot

**Why:** reboot erases every alarm. `BootReceiver` must set them again.

1. Note the next alarm in Settings > Debug (newest `RESCHEDULE` row says "next ... at ...").
2. Reboot: `adb reboot`.
3. **Unlock the phone with your PIN.** The app's database is locked until the first unlock, so alarms are only
   restored after you unlock. (An alarm that was due before you unlocked cannot fire until then.)
4. Wait about 30 seconds, then check:
   ```powershell
   adb shell "dumpsys alarm | grep -c com.example.daytrack"
   ```
   It must print a number above 0 (about 90 lines on the S23 test run).

**You should see:** a `RESCHEDULE | BootReceiver: BOOT_COMPLETED | 7 alarms, next ...` row at the unlock time (7 alarms
with the default settings: morning, cut-off, 4 check-ins, review). The widget shows the correct state without opening the app.
Then send a **Test check-in** (test 1 step 1) to prove alarms fire after the reboot.

## 4. Manual time change and time-zone change

**Why:** alarms are stored as exact moments, so a clock or zone change must re-plan them.

Turn automatic time off first, then change the zone to one 15 minutes ahead (a harmless test):
```powershell
adb shell settings put global auto_time_zone 0
adb shell service call alarm 3 s16 Asia/Kathmandu
```
**You should see:** within a second a `RESCHEDULE | BootReceiver: TIMEZONE_CHANGED` row, and every alarm in the log is now
set 15 minutes earlier in real time but at the same clock time (for example `CHECK_IN 19:00` set for 19:00 Kathmandu time).
`adb shell date` shows the new time.

**Undo:**
```powershell
adb shell service call alarm 3 s16 Asia/Kolkata
adb shell settings put global auto_time_zone 1
```

Now the clock itself (this sets the phone 5 minutes ahead of the PC's clock; keep the PC clock right):
```powershell
adb shell settings put global auto_time 0
$ms = [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds() + 300000
adb shell cmd alarm set-time $ms
```
**You should see:** a `RESCHEDULE | BootReceiver: TIME_SET` row.

**Undo:**
```powershell
$ms = [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()
adb shell cmd alarm set-time $ms
adb shell settings put global auto_time 1
```
Do not move the clock across one of your slot times unless you want that slot to become MISSED.

## 5. Power saving mode on

1. Turn it on: Settings > Battery > Power saving, or
   ```powershell
   adb shell settings put global low_power 1
   ```
2. Do test 1 (Test check-in, app swiped away, screen locked) with power saving on.

**You should see:** the notification still arrives. Power saving may delay it; write down how many seconds late the log says.
The Debug > Copy log header line `Power saving mode on: YES` confirms the mode was on when you copied.

**Undo:** `adb shell settings put global low_power 0` (or switch it off in Settings).

## 6. Not opening the app for 3-4 days

No adb needed. This is the real-life test.

1. Open DayTrack once, check Debug > Copy log header: all four lines `yes`. Then **do not open the app** for 3 to 4 days.
   Answer notifications with their buttons ("Take photo" opens the camera and is fine; do not browse to Debug).
2. Every day note: did the morning alarm come on time? Did each check-in come at its slot? Did the review come at the review time?
3. On day 4 (or any day something is missing) open Settings > Debug > **Copy log** and paste it to Claude.

**You should see:** every day `MORNING`, each `CHECK_IN`, `MORNING_CUTOFF` and `REVIEW` shows `fired ... (on time)` or small
lateness. After midnight there is a `RESCHEDULE | MidnightRolloverWorker` row around 00:05. The widget shows today's date.
If a whole day of alarms is `NOT FIRED` with no `RESCHEDULE` rows between them, the phone put DayTrack to sleep:
re-check the Samsung settings in `docs/SAMSUNG-DEPENDENCIES.md`.

---

## Phase 8 checks (morning alarm volume, labels, gallery photos)

**A. Alarm volume.** Turn the *alarm* volume low (Settings > Sounds > Volume > Alarm). Open Settings > Debug > **Test morning alarm**.
After one minute the alarm rings at full volume (this is only the alarm stream; media/ring volume do not change) and a notification
shows. It stops when you open the plan camera and save a photo, when you tap **Later**, or after the "Ring for" time (default 2 min).
Open the Alarm volume slider again: it is back at the low level you set.

**B. Killed service.** While the test alarm rings, force-stop DayTrack in Settings > Apps. The volume stays high only until you next
open DayTrack (or any DayTrack alarm fires); then it returns to the low level.

**C. Labels.** Today, History, notifications and the widget show "Before lunch (12:30)", "After lunch (15:00)", "Evening snacks (19:00)".
Rename a label in Settings: today's pending row changes at once, finished past days keep what they had.

**D. Gallery photo.** On the camera screen tap **Choose from gallery**. A photo taken today after the previous checkpoint is saved and
shows a small "Gallery" tag in Today and History. A photo from yesterday, or taken before the previous checkpoint, shows
"This photo is too old for this checkpoint" and nothing is saved. (Morning plan: the photo must be taken today after 05:00.)

**E. Upgrade.** Installing this version over the old one keeps all days, check-ins and reviews (database migration 1 to 2).
The same migration is checked by the instrumented test: `gradlew.bat connectedDebugAndroidTest` with the phone connected.

---

## After every test

```powershell
adb shell dumpsys deviceidle get deep
adb shell settings get global low_power
adb shell settings get global auto_time
adb shell settings get global auto_time_zone
```
Expected: `ACTIVE`, `0`, `1`, `1`. If not, undo the matching test above.

## Reading the log

| Row | Meaning |
| --- | --- |
| `CHECK_IN 13:00 \| set for ... \| fired ... (on time)` | The alarm fired and the app handled it. The note says what it did (`notified`, `ignored: already DONE`, ...). |
| `... \| NOT FIRED` | The alarm was set but never came. The newest rows above it say why (a later `RESCHEDULE` replaced it, or the app was asleep). |
| `RESCHEDULE \| <reason> \| N alarms, next ...` | Every alarm was set again. The reason is who asked (`app start`, `BootReceiver: TIME_SET`, `alarm fired: ...`, `photo saved: ...`). |
| `ACTION \| ...` | Something you did or time did: photo saved, skipped, ran out of time (MISSED). |
| `ERROR \| ...` | A receiver failed or timed out. Always paste these to Claude. |
