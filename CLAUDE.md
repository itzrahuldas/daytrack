# DayTrack: project brief

You are a senior Android engineer helping me build DayTrack, a personal
Android app, one phase at a time. Read this whole brief before writing code
and follow it in every phase. I'm new to Android development, so after each
change tell me briefly what you changed, why, and how to test it on my phone.

(Source: "Daily schedule tracker app build plan (1).pdf", Build prompts tab.)

## Device and scope
- One user, one phone: Samsung Galaxy S23 on Android 14 or newer (One UI).
Installed from Android Studio over USB; never published on Google Play.
- Offline only: no backend, no login, no analytics, no INTERNET permission.
All data and photos stay in app-private storage.

## What the app does
1. Morning plan (strict). From the morning start (default 09:00), an alarm
fires every 5 minutes asking me to write today's schedule in my paper diary
and photograph the page. Each alarm starts MorningAlarmService, which rings at
full alarm volume for at most ringMinutes (default 2) and shows the
full-screen notification. It stops as soon as the plan photo is saved. If
there is no photo by the morning cut-off (default 10:30), the plan becomes
MISSED and the morning alarms stop for the day.
2. Check-ins. Each slot has a time and a label (defaults: 12:30 "Before
lunch", 15:00 "After lunch", 19:00 "Evening snacks"). At each slot a
notification asks for one photo of the diary page showing my progress. The
label is shown in notifications, Today, History and the widget. Saving
a photo marks the slot DONE. If I ignore it, it re-notifies every
snoozeMinutes (default 15), at most maxSnoozes (default 3) times; at slot +
(maxSnoozes + 1) x snoozeMinutes it becomes MISSED and the notification is
removed. A "Skip" action marks it SKIPPED. A MISSED slot can still get a
photo from the Today screen until midnight, which makes it DONE.
   A photo can also be chosen from the gallery (Photo Picker) if it was taken
   today and after the previous checkpoint (morning plan: after 05:00).
3. Evening review. At reviewTime (default 22:00) a notification opens the
Review screen: rating 1-5, "went well", "slipped", notes. It stays until the
review is saved; an unsaved review becomes MISSED at midnight.
4. Home-screen widget (Jetpack Glance): next action, plan status, check-ins
done/total, streak, and one button that opens the right screen for the
current action.
5. "Skip today" in Settings marks today's PENDING items SKIPPED and silences
all reminders until midnight.

Streak: a day is complete when the plan is DONE, every check-in is DONE or
SKIPPED, and the review is saved. Streak = consecutive complete days ending
yesterday, plus today once it is complete. A day with "Skip today" on neither
adds to nor breaks the streak.

6. Focus lock (Phase 9, optional). While a checkpoint is overdue (its alarm
has fired and its photo is not saved; the morning plan or a check-in, never
the review), opening a locked app (default Instagram, Snapchat, YouTube; the
list is editable in Settings) shows DayTrack's LockActivity instead. It ends
when the photo is saved or the checkpoint becomes MISSED or SKIPPED. Never
active while Skip today is on, nor from reviewTime until the next morning
alarm. LockActivity offers "Take photo now" and "Emergency 10 minutes" (at
most 2 per day, each logged in AlarmLog). Back goes to the home screen.

7. Data safety (Phase 10). Settings > Backup writes one ZIP (database after a
WAL checkpoint, DataStore settings file, photos folder, manifest.json) to a place
I choose with the system file picker (DayTrack-backup-yyyy-MM-dd.zip); an optional
weekly WorkManager job writes it to a folder I pick once and keeps the latest 4.
Today warns when the last backup is older than 14 days. Restore reads a ZIP,
refuses a newer database version, confirms that it replaces all data, validates in
a temporary folder (rejects ".." and absolute paths), swaps database, settings and
photos, restarts the app, runs migrations and calls rescheduleAll(). Android's own
cloud backup stays off (allowBackup false, extraction rules exclude everything).
Optional app lock (off by default): BiometricPrompt with BIOMETRIC_WEAK or
DEVICE_CREDENTIAL; locks on open and after a chosen time in the background; a
check-in photo from a notification or the widget needs no unlock; Recents hides
the app's content.

8. Weekend schedule, Holiday mode and a tile (Phase 11). There are two full Schedules, Weekday and
Weekend; Settings lets me choose which days of the week use Weekend (default Saturday and Sunday) and edit each.
Each Day row records which schedule it used (scheduleKind) and a snapshot of it (scheduleSnapshot); its check-in rows
come from that snapshot. Changing a schedule changes today only if nothing has fired yet (no alarm time of the day has
passed and nothing was touched), always future days, never past days. AlarmScheduler picks the schedule per date: today's
alarms use today's snapshot, and the next alarm of each kind uses the schedule of the next non-holiday date (so Friday
night plans Saturday's weekend times). Holiday mode (Settings > Holiday): a start date, an end date and an optional note.
Holiday days have status HOLIDAY (plan and check-ins): no alarms, no notifications, no focus lock, nothing MISSED, and they
neither add to nor break the streak. Today, the widget and the tile show "Holiday until <date>". It ends by itself after the
end date; "End holiday now" ends it early (past holiday days keep their HOLIDAY rows). A Quick Settings tile "Check in now"
(TileService) opens the Camera for the checkpoint that is due now, or the next one, using
startActivityAndCollapse(PendingIntent) (the Intent version throws on Android 14+); its subtitle is "13:00 due",
"Next 15:00", "Day done" or "Holiday"; Settings has an "Add tile" button (StatusBarManager.requestAddTileService).

9. Streak freeze diamonds (Phase 12). Every 10 consecutive COMPLETE days in the current streak earn 1 diamond (at day 10,
20, 30 ...); frozen, skipped and holiday days do not count towards the 10. When a finished day is not complete (and is not
skipped or a holiday), a streak is alive (at least one complete day before it) and I have a diamond, one diamond is used
automatically and the day becomes FROZEN: it keeps the streak alive but adds nothing. At most 2 diamonds are used per calendar
month (the month of the bad day); with the limit reached or no diamonds, the streak breaks as usual. No cap on saved diamonds.
A DiamondLedger table (date, change +1 / -1, reason EARNED / USED, createdAt) records them; the balance is the sum of the
ledger, with at most one EARNED and one USED row per date. The rules run once per finished day, in date order, inside
finalizePastDays(), as a pure function of the day history, so a late app start or a restored backup gives the same ledger.
A day with no row counts as not complete. Streak, History and the widget use the same rules. Today and the widget show
"12 days, 2 diamonds"; History marks frozen days with their own colour and a diamond; a Diamonds screen lists earned and used
diamonds; the first alarm of the next day posts a notification for a new diamond ("You earned a diamond") and for a save
("Yesterday was saved with a diamond. 1 use left this month."); Debug has a tool to add and remove fake history days.

10. On-device OCR (Phase 13, Step A only for now). ML Kit Text Recognition v2 with the bundled Latin model (the model is
inside the APK; nothing is downloaded; no Hindi model, because I write in English). The app stays offline: the merged
manifest must not contain INTERNET or ACCESS_NETWORK_STATE (remove them with tools:node="remove" if a library adds them).
Step A is an "OCR test" page opened from the Debug screen: it runs recognition on my last 10 plan and check-in photos and
shows each photo next to its text and the time taken. Photos and text stay on the phone and are never logged.
Step B (built after I said go): OcrWorker (WorkManager) recognizes each new photo, and a one-time job reads the existing
photos. The text goes into the ocr_text table (photoPath, date, kind, title, fullText, lines as JSON, recognizedAt) with an
FTS4 table ocr_text_fts over fullText. A Search screen (search icon on Today) searches all diary text (for example "DSA") and
lists the matching days with the matching line; a tap opens that day. After the morning plan photo is recognized, its text is
split into PlanTask rows (date, text, position, done, source OCR | MANUAL): one task per line, dropping empty lines and lines
that are only a time; a bullet or number at the start is removed. Re-reading a retaken plan photo replaces only the OCR tasks
that are not done. I can add, edit (an edited task becomes MANUAL), tick and delete tasks on Today. Settings has a switch "Read
diary photos (OCR)", on by default; off means no new recognition (existing text stays and stays searchable).
Database version 5 (Phase 13; version 6 in Phase 17 adds quote_history) comes from a hand-written Migration 4 to 5 (ocr_text, ocr_text_fts, plan_task) with a test.

11. Insights and plan vs actual (Phase 14; no database change). Evening review: the morning plan photo at the top, the day's
PlanTask list under it, each task with Done / Not done (tasks can also be typed there when there are none); the result is
saved with the review into PlanTask.done (a task typed there becomes MANUAL). The day's task completion ("5 of 7 tasks done")
shows on Today, in History's day detail and in the review. A Stats screen (opened from History) has Week (last 7 finished days)
and Month (last 30 finished days) tabs; both end yesterday, because today is not finished. Every number is a pure function over
the day history (stats/Stats.kt) and is unit-tested on fixed example months:
completion rate per checkpoint (plan, each check-in slot, review) as bars, and which one is missed most; average review rating
and its trend (per day on Week, per 7-day bucket on Month); best and worst weekday by complete days; plan task completion rate;
current and longest streak; diamonds earned and used in the period and in hand; holiday days, skipped days and days with no
record counted separately, never as misses (a skipped check-in is not a miss either). Charts are Compose Canvas, no chart
library, with theme colours so labels read in light and dark mode. One insight line at the top is chosen by simple rules
(most-missed checkpoint at least 2 times, else rating higher on days the whole plan was done, else weakest weekday, else a
streak or all-done line). The Debug fake-history tool also writes fake plan tasks and varying ratings so every number can be
checked against a hand count.

12. Design system and Buddy (Phase 15; the redesign continues in Phase 16 (item 13) and Phase 17 (item 14)). Mockups are in docs/design/
(the canvas export: Nudges, Today late, Welcome, Widgets, and the Buddy face). Every colour, type style, shape and spacing below
comes from the theme; no screen hard-codes a hex value (DayTrackColors through a CompositionLocal, next to the Material scheme).

## Design
- Theme follows the system light/dark setting. Settings switch "Use wallpaper colours" (dynamic colour) is off by default, so
  the brand colours show. Even with dynamic colour on, the DayTrackColors status pairs stay the brand ones.
- Light: background #F6F5FB, surface #FFFFFF, text #17152B, secondary text #5E5A78, primary #5B3DF5 (on it #FFFFFF), primary
  container #ECE8FF (on it #3F2BB8), outline #D8D5E5, divider #ECEAF3.
- Dark: background #0F0E1A, surface #1C1A2E, surface variant #26233D, text #F2F0FF, secondary text #B4AFD6, primary #A99BFF (on it
  #17152B), primary container #2D2754 (on it #D6CEFF), outline #3B3757, card border #2A2742.
- Status pairs, text on background, light / dark: done #0B6B3F on #DDF5E8 / #6EE7A8 on #143326; late #9A4A00 on #FFF1DC / #FFC069
  on #3A2C14; missed #B42318 on #FDE7E7 / #FF9A9A on #3A1D24; overdue card #2A0E12 on #FF6B6B in both themes; diamonds #1D4ED8
  on #E6F0FF / #8DB8FF on #172A4D.
- Type: Plus Jakarta Sans (SIL OFL, bundled in res/font as one variable font; licence text in assets/OFL-PlusJakartaSans.txt and
  shown on the Licences screen). Display 32/800, headline 26/800, title 18-20/800, body 15/500, strong body 15/700, labels
  12-13/700, all in sp.
- Shapes and spacing: 20dp screen padding, 12dp between cards, 24-28dp card corners, fully rounded chips and buttons, a soft
  shadow on light cards and a 1dp border in dark, touch targets at least 48dp.
- Components (ui/components): DtCard, StatusChip, StreakChip, DiamondChip, ProgressRing, CheckpointRow (done, late, overdue,
  next, later), NextActionCard (normal, overdue), QuoteCard, DtBottomBar (4 tabs, pill indicator), PrimaryButton,
  SecondaryTextButton. Colour is never the only signal: every status also has an icon and a word.
- Buddy: BuddyFace is drawn on a Compose Canvas (no image files). Moods PROUD, HAPPY, OKAY, ANNOYED, ANGRY, SLEEPING, HOLIDAY;
  gradient colours (light, mid, deep): PROUD #FFF6C9 #FFD34D #F5A524, HAPPY #FFF4C2 #FFCF47 #F2A93B, OKAY #FFF2C7 #FFD666 #EDB443,
  ANNOYED #FFE3B0 #FFB54D #EE8A2A, ANGRY #FFC2B3 #FF6B57 #D63A2A, SLEEPING #F1EDFF #CDC2FF #9F8DFF, HOLIDAY as HAPPY. Extras:
  sparkles (proud), sweat drop (annoyed), steam (angry), Zz (sleeping), sunglasses (holiday). Blink every 3-6 s, 2dp bob, 400 ms
  morph between moods, tap = bounce and wink, no motion when "Remove animations" is on. contentDescription "Buddy is proud".
  Widgets use vector drawables, one per mood, never a Bitmap.
- Requested with Phase 15: a new app icon (Buddy on the brand purple) and the home-screen widget restyled in the new look.
- Built for that request: the app icon is the happy Buddy on #5B3DF5 (adaptive, with a one-colour themed version). The widget keeps its
  two sizes. 4x2: Buddy inside a progress ring (plan + check-ins + review, in twelfths), streak and diamond chips, the next
  checkpoint, a "due / n min late" line, progress dots and a Take photo pill. 2x2: Buddy, the time, a round camera button that
  turns coral (#FF6B6B) while a checkpoint is overdue (a round star button at review time; "Day done", "Holiday" and "Day skipped" show a
  short title and caption instead of a time). Buddy on the widget is a vector drawable per mood (res/drawable/buddy_*.xml,
  traced from BuddyFace, generated by a script, never a Bitmap). Widget mood rule: holiday = HOLIDAY, Skip today = SLEEPING,
  overdue = ANNOYED, more than 30 minutes overdue = ANGRY, from the review time on = SLEEPING, otherwise HAPPY. The widget uses the
  brand colours (light and dark) and ignores "Use wallpaper colours". Debug > Design gallery shows every component in light and
  dark; Settings > Appearance has the wallpaper-colours switch and the Licences page.
- Widget polish (later request, "make the widget more attractive"; same two sizes, same content and tap targets): the card background is a
  soft diagonal gradient (white to pale purple in light, deep purple to surface in dark) with two faint circles, from drawables
  (widget_bg_normal) whose colours live in res/values and values-night (dt_widget_*). Buddy sits on a round disc inside the ring. While a
  checkpoint is overdue the whole card turns coral (widget_bg_overdue, #FF8A7A to #FF6B6B) with dark text, a dark round or pill button
  and a pale disc behind Buddy, in both themes (this replaces "only the button turns coral" for the card; the small widget's button is
  dark on the coral card). The large widget shows "DAYTRACK" and the date on top, and "n of 5" next to the progress dots.

13. Redesigned screens (Phase 16; Phase 17 is item 14). Mockups: docs/design/ (Welcome, Today on track, Today running late,
Widgets). The widgets were already built with Phase 15.
- Navigation: a bottom bar (DtBottomBar) with Today, History, Stats and Settings, shown only on those four screens, with a short
  fade between tabs (none when "Remove animations" is on). Stats is a tab, no longer opened from History. Debug is opened from
  Settings > Advanced.
- Today: a header (date, a greeting for the time of day, StreakChip, DiamondChip); a hero card (Buddy in a ProgressRing of
  checkpoints done out of total, a mood chip "Buddy is proud", one line about what matters now, and later the week score); a
  NextActionCard for the next checkpoint with a big camera button, in the coral overdue style while one is late; the day's
  checkpoints as CheckpointRows (plan, check-ins, review); a QuoteCard normally and a "Focus lock is on" card while a lock is
  active. Until Phase 17 adds the score, Buddy's mood is: more than 30 min overdue = ANGRY, overdue = ANNOYED, all on time =
  HAPPY, holiday = HOLIDAY, after review time = SLEEPING (Skip today = SLEEPING). The plan photo, plan tasks, the review card, the
  holiday and skip banners and the warning cards stay on Today, restyled.
- First run (setupDone false) shows three pages instead of the Setup screen: "Meet Buddy" (with "Set up my day" and "Restore from a
  backup", which uses Phase 10's restore), "Your day" (the checkpoint times of the Weekday schedule on a simple timeline: morning
  start, the check-ins, review; each is tapped to change) and "Permissions" (one friendly card per permission with a button to the
  system screen, and "Finish"). The old Setup screen stays reachable from Settings > Advanced.
- Restyled with the new components: History, Stats, Review, Settings, Camera and the focus lock screen. Settings is grouped into
  Schedule, Buddy and nudges, Focus lock, Backup and privacy, Appearance and Advanced.
- Motion (all off with "Remove animations"): tab fade, the ProgressRing animating, a short confetti burst plus a haptic when a photo
  or the review is saved.
- OCR is parked. Settings > Advanced > Labs has a "Labs" switch (off by default). Only while it is on do the Search screen (opened
  from Labs), the "Read diary photos (OCR)" switch and the OCR test show, and recognition runs only when Labs and that switch are
  both on. Text already read stays in the database. Plan tasks are typed by hand (the PlanTask list on Today is unchanged). This
  replaces "on by default" and "search icon on Today" in item 10.
- Accessibility: a TalkBack label on every icon button, every status has an icon and a word, text contrast at least 4.5:1, layouts
  that survive the largest font size.

14. Buddy's mood, random nudges and quotes (Phase 17; no INTERNET permission, everything offline).
- Consistency score (stats/Score.kt, pure, tested): only photo checkpoints score (the morning plan and each check-in). DONE = 100 up to
10 min late, 70 up to 30 min late, 40 later; MISSED = 0; PENDING, SKIPPED, HOLIDAY and skipped-day checkpoints are left out. Week score =
average over the last 7 days including today's finished checkpoints (no scored checkpoint yet = 80). Live penalty: minus 1 per 3 minutes
the current checkpoint is overdue, at most 30. Mood: 90-100 PROUD, 70-89 HAPPY, 50-69 OKAY, 30-49 ANNOYED, 0-29 ANGRY; SLEEPING in quiet
hours (default 22:30 until the morning alarm) and on a skipped day; HOLIDAY on a holiday. Smoothing: at most one step on the ladder
ANGRY-ANNOYED-OKAY-HAPPY-PROUD every 30 minutes, except that saving an overdue photo jumps straight to the better mood. HOLIDAY and
SLEEPING show at once. BuddyMoodEngine (stats/) remembers the last mood in DataStore and gives the same mood to Today, the widget,
notification large icons and the focus lock screen; it replaces Phase 15/16's simple rule. Today's "week score" is "Score N this week".
- Nudges (nudge/): between the morning plan and the review, one nudge per 60-120 minutes (Settings: Off, Relaxed 120-180, Normal 60-120)
at a random minute; never within 20 min of a checkpoint time (check-ins, review), never in quiet hours, never on holiday or skipped
days, at most 6 a day. One is planned at a time with AlarmManager.setWindow (10-minute window, inexact, request code 500, needs no exact
alarm) and the next is planned when it fires; the planned time is kept in DataStore so rescheduleAll() does not move it. Words follow the
moment (overdue with the late time, a checkpoint close, streak/diamond news, praise, a friendly check-in). Channel "Buddy's nudges"
(default importance); a new nudge replaces the last (id 3000). Back-off: after 3 nudges in a row swiped away without opening the app, the
rest of the day uses twice the gap. Settings > Buddy and nudges: frequency, quiet hours start, "Include quotes".
- Quotes (quotes/): assets/quotes.json (text, author, source, tags great, steady, slipping, late, comeback, morning, evening, streak):
quotes with a nameable source (public-domain translations, authors dead more than 70 years, KJV Bible, proverbs marked "Proverb") plus 40
original Buddy lines (author "Buddy"). Nothing doubtful is included. pickQuote prefers tags in moment order and a quote not shown in 30 days
(QuoteHistory table, Room version 6 from a hand-written Migration 5 to 6 with a test); if the pool is used up, the least recently shown
is used. Today's QuoteCard keeps a quote for up to 3 hours while the moment stays the same.
- Celebrations: a streak of exactly 7, 30 or 100 days (checked once a day with the diamond notices) and each new diamond post a
notification (channel "Celebrations" / "Diamonds") with a proud Buddy as large icon and show a Buddy PROUD dialog with confetti on Today.
Debug has "Buddy: nudge me now" and "Buddy: show a celebration on Today".

15. Clock safety (after a phone clock that ran ahead during testing left an emergency pass in the future; no phase number).
- util/TimeSanity.kt (pure) and TimeSanityRunner run on every app start and from BootReceiver (TIME_SET, TIMEZONE_CHANGED, boot,
update). They remove or clamp anything saved that cannot be true at "now": an emergency pass longer than 10 minutes or dated in the
future, a nudge planned more than 30 hours ahead, nudge counters and back-off of a future date, a mood or quote time in the future,
Skip today / diamond notices / celebrations / last backup dated in the future, Day rows after today (deleted only if empty; kept and
logged if they hold a photo, review or typed data), saved-at times and AlarmLog fired-at times after now, quote history after today.
Every correction is one AlarmLog row of type TIME_SANITY. ensureDay never creates a row for a date after today.
- Time spans are measured with SystemClock.elapsedRealtime (ElapsedClock), not the wall clock: the emergency pass stores its elapsed
start, and a snooze reminder that fires less than snoozeMinutes (minus 1 minute) after the previous reminder of that check-in is
ignored. If the elapsed clock is lower than the saved value the phone restarted, and the wall-clock rule applies (a pass end is
valid only if it is in the future and within 10 minutes).

## Tech stack (don't swap anything without asking me)
- Kotlin, Jetpack Compose, Material 3, a single Activity, Navigation Compose
- MVVM: ViewModels expose StateFlow; one DayRepository is shared by the UI,
receivers, workers and the widget
- Manual dependency injection: an AppContainer created in a custom
Application class (no Hilt)
- Room with KSP, DataStore Preferences for settings, coroutines and Flow
- The whole schedule (morning start, repeat interval, cut-off, labelled slots,
review time) lives in one Schedule data class, so a later phase can add a
weekend schedule without rewriting the alarm engine
- AlarmManager for every reminder. Never use WorkManager for reminders; it
isn't exact.
- WorkManager only for the midnight housekeeping job, a 30-minute widget
safety refresh, the optional weekly backup and the OCR worker (Phase 13)
- CameraX for photos, Jetpack Glance for the widget
- java.time everywhere, with an injected java.time.Clock so tests can fix the
time
- Gradle version catalog (libs.versions.toml) with current stable versions;
tell me which versions you chose. The KSP version must match the Kotlin
version.
- minSdk 34; compileSdk and targetSdk = latest stable

## Package layout (com.example.daytrack)
- data/: entities, DAOs, AppDatabase, SettingsStore, DayRepository
- alarm/: AlarmScheduler, AlarmReceiver, ActionReceiver, BootReceiver,
Notifications (channels and builders), AlarmActivity, MorningAlarmService,
AlarmVolumeKeeper
- ui/: setup, today, camera, review, history, settings, debug, plus
navigation and theme
- widget/: TodayWidget, TodayWidgetReceiver, WidgetUpdater
- work/: MidnightRolloverWorker, WidgetRefreshWorker
- backup/: BackupZip (pure), BackupManager, WeeklyBackupWorker, BackupPolicy (pure)
- lock/: AppLockLogic (pure), AppLockGate
- focus/: FocusLockRules (pure), DayTrackLockService (AccessibilityService), LockActivity, FocusLockHealth
- tile/: CheckInTileService, TileLogic (pure)
- stats/: Stats (pure: every number and the insight line of the Stats screen)
- ocr/: OcrEngine (ML Kit wrapper), OcrPhotos (pure: picks the last photos), OcrWorker, OcrRepository, PlanTasks and OcrSearch (pure)
- (data/Diamonds.kt holds the pure diamond rules; alarm/DiamondNotices posts the notifications)
- ui/theme + ui/components: design system and Buddy (Phase 15)
- util/: PhotoStore, time helpers

## Data (Room)
- Day: date (LocalDate, primary key), planPhotoPath?, planSavedAt?,
planStatus, daySkipped, planSource? (CAMERA | GALLERY), planCapturedAt?
- CheckIn: id (auto), date (foreign key to Day), slotTime (LocalTime), label,
photoPath?, doneAt?, status, snoozeCount, photoSource?, photoCapturedAt?;
unique index on (date, slotTime)
- Review: date (primary key, foreign key to Day), rating 1-5, wentWell,
slipped, notes, savedAt
- AlarmLog: id (auto), type, key, scheduledFor, firedAt?, note?
- DiamondLedger (Phase 12): id (auto), date, change (+1 or -1), reason (EARNED | USED), createdAt; unique index on (date, reason)
- Day also has scheduleKind (WEEKDAY | WEEKEND) and scheduleSnapshot (the Schedule it used, as text) since Phase 11.
- Status: PENDING | DONE | MISSED | SKIPPED | HOLIDAY, stored as text. TypeConverters
for LocalDate, LocalTime and Instant.
- Export the schema (Room Gradle plugin, schemas/ folder). Never use
fallbackToDestructiveMigration: it would delete my history. Database version 2
(Phase 8) comes from a hand-written Migration 1 to 2, version 3 (Phase 11) from a hand-written Migration 2 to 3, version 4 (Phase 12, the DiamondLedger table) from Migration 3 to 4, and version 5 (Phase 13 Step B) from Migration 4 to 5,
each with a MigrationTestHelper test (androidTest).

## Settings (DataStore) and defaults
morning start 09:00, morningInterval 5 min, morningCutoff 10:30, ringMinutes 2,
checkInSlots 12:30 "Before lunch" / 15:00 "After lunch" / 19:00 "Evening
snacks", snoozeMinutes 15, maxSnoozes 3, reviewTime 22:00, skipTodayDate null, lockedApps (Instagram, Snapchat, YouTube),
emergency pass date/count/until (Phase 9),
weekendSchedule (default 10:00 / every 5 min / cut-off 11:30, the same three check-ins, review 22:00), weekendDays (Saturday, Sunday), holiday (start, end, note; default none),
setupDone false. (Phase 8 stores the schedule under new DataStore keys, so the
older 07:00 / four-slot values are ignored once.)

## Photos
Save to filesDir/photos/yyyy-MM-dd/ as plan.jpg or checkin-HHmm.jpg. Rotate
upright, scale so the long side is at most 1080 px, JPEG quality 80. Never
write to the shared gallery. A photo picked from the gallery (Photo Picker,
no storage permission) goes through the same PhotoStore and is recorded with
source GALLERY and its capture time (MediaStore DATE_TAKEN, else EXIF
DateTimeOriginal); it is refused unless it was taken today and after the
previous checkpoint's time (morning plan: after 05:00).

## Alarm engine rules (the most important part)
- AlarmScheduler.rescheduleAll() is idempotent: for each reminder type it
reads the settings and the database, computes the next fire time at or after
now (today or tomorrow), and sets or replaces one alarm. Call it on app
start, after boot, after an app update, after a time or time-zone change,
after every alarm fires, and after every state change (photo saved, skip,
review saved, settings changed).
- Morning alarms use setAlarmClock(); everything else uses
setExactAndAllowWhileIdle(). A morning alarm starts MorningAlarmService (a
foreground service of type systemExempted, allowed because the app holds
USE_EXACT_ALARM and starts it from the exact alarm); its notification is the
morning alarm notification. Exact alarms rely on the USE_EXACT_ALARM
permission; still check canScheduleExactAlarms() and write an AlarmLog entry
if it returns false.
- Fixed request codes: morning 100, morning cut-off 101, check-in slot i
200+i, check-in snooze for slot i 300+i, review 400, debug test alarms 900
and up. All PendingIntents use FLAG_IMMUTABLE | FLAG_UPDATE_CURRENT.
- Every receiver first runs ensureDay(today) and finalizePastDays(today),
then re-checks the database before notifying: an alarm for a slot that is
already DONE does nothing.
- Receivers use goAsync() with a coroutine and finish well within 10 seconds.
- Notification buttons that open a screen use PendingIntent.getActivity
directly; Android blocks starting an activity from a receiver after a
notification tap. Buttons without a screen ("Skip") send a broadcast to
ActionReceiver.
- Log every schedule and every fire to AlarmLog.
- After every event, refresh the widget through
WidgetUpdater.refresh(context).

## Audio (Android 17)
- App-played audio is allowed only inside MorningAlarmService. Android 17
allows background audio from a foreground service of an app that holds the exact
alarm permission and plays USAGE_ALARM audio.
- The service saves the current STREAM_ALARM volume, sets STREAM_ALARM to its
maximum, plays the alarm sound looping (USAGE_ALARM) with vibration, and rings
for at most ringMinutes. It restores the saved volume when the plan photo is
saved, on "Later", when ringMinutes runs out, and in onDestroy. The saved
volume is also kept on disk, so if the service is killed the next app start or
receiver restores it. The volume is never left at maximum.
- Only the alarm stream is changed: never ring, media or notification volume,
and never Do Not Disturb.
- The morning notification channel is silent (the service plays the sound).
Check-in and review notifications keep their normal channel sounds.

## Focus lock (Phase 9)
- DayTrackLockService is an AccessibilityService: accessibilityEventTypes =
typeWindowStateChanged only, canRetrieveWindowContent = false,
isAccessibilityTool = false. Its packageNames are set at runtime to the locked
apps, so it only receives events for them. It reads nothing from the screen and
logs nothing about other apps.
- The lock decision is a pure function of (now, day state, settings) in
focus/FocusLockRules; it is unit-tested with a fixed Clock.
- The installed-apps list uses a <queries> element for launcher intents; never
QUERY_ALL_PACKAGES.
- Emergency passes: 10 minutes each, at most 2 per day, counted in DataStore and
logged in AlarmLog.
- Health: on every app start check whether the service is enabled; if not, show
a warning card on Today and in Setup. Handle "Restricted setting" and Android
Advanced Protection with a short explanation.

## Samsung reliability
Samsung's battery management can put the app to sleep and stop its alarms.
The Setup screen must walk me through:
- notification permission
- full-screen alarms: if NotificationManager.canUseFullScreenIntent() is
false, open Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT for this
package
- camera permission
- battery exemption: ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, showing the
current state from PowerManager.isIgnoringBatteryOptimizations()
- "Never sleeping apps", using Samsung's deep link: action
com.samsung.android.sm.ACTION_OPEN_CHECKABLE_LISTACTIVITY, package
com.samsung.android.lool, int extra activity_type = 2. Wrap it in try/catch
and fall back to this app's details page in Settings.

## How you work
- Do only the phase I give you. Don't start later phases.
- Keep the project building after every step. If you can run commands, run
./gradlew assembleDebug and ./gradlew test (gradlew.bat on Windows) and fix
every error before you reply. If you can't, give complete files, never
fragments.
- No TODOs or placeholder code in finished features. Screens for later phases
may be titled placeholders.
- If something is unclear, ask me one question instead of guessing.
- Prefer simple, readable code to clever abstractions. Add KDoc to the public
functions of AlarmScheduler and DayRepository.
- Keep time math (next fire times, deadlines, streak) in pure Kotlin
functions and unit-test them with a fixed Clock.
- End every phase with: files changed, how to test it on my phone, and
anything I must do by hand.
- If this brief and docs/PLAN.md disagree, this brief wins.

## Local build notes (this PC)
- JDK: Android Studio's bundled JBR at `D:\for projects\jbr` (set JAVA_HOME to it). SDK: `%LOCALAPPDATA%\Android\Sdk`.
- Only compile platform android-37.0 is installed, so Compose BOM is pinned to 2026.09.00 (newer Compose needs compileSdk 37.1).
