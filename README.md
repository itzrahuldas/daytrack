# DayTrack

**A personal Android app that keeps a paper-diary habit honest, one photo at a time.**

---

## What it does

- **Morning plan.** From the morning start, an alarm rings every 5 minutes until you photograph today's diary page.
- **Photo check-ins.** At each slot (default 12:30, 15:00, 19:00) one photo of your progress marks it done. Ignore it and it re-notifies, then becomes missed.
- **Evening review.** At 22:00 you rate the day from 1 to 5 and note what went well and what slipped.
- **Buddy.** A small face that shows your mood from a consistency score. It sends gentle nudges and quotes, and celebrates streaks and diamonds.
- **Focus lock.** While a checkpoint is overdue, opening a locked app (Instagram, Snapchat, YouTube by default) shows DayTrack instead.

There is also a home-screen widget, a Quick Settings tile, a weekend schedule, holiday mode, streak-freeze diamonds, backup and restore, and an optional app lock.

---

## Screenshots

Design mockups with sample data (no real diary photos).

| Nudges | Today, running late | Welcome | Widgets |
|:---:|:---:|:---:|:---:|
| <img src="docs/design/mockup-notifications.png" width="200" alt="Buddy's notifications on the lock screen"> | <img src="docs/design/mockup-today-late.png" width="200" alt="Today screen while a check-in is overdue"> | <img src="docs/design/mockup-welcome.png" width="200" alt="Welcome screen with Buddy"> | <img src="docs/design/mockup-widgets.png" width="200" alt="Home-screen widgets, normal and overdue"> |

---

## A day with DayTrack

```mermaid
flowchart TD
    A["Morning plan alarm<br/>every 5 min from 09:00"] --> B{"Plan photo saved?"}
    B -- "No, before 10:30" --> A
    B -- "Yes" --> CI
    B -- "No, cut-off passed" --> M1["Plan MISSED"]
    M1 --> CI

    subgraph CI["Check-ins"]
        direction LR
        C1["Before lunch<br/>12:30"] --> C2["After lunch<br/>15:00"] --> C3["Evening snacks<br/>19:00"]
    end

    CI --> D{"Photo saved?"}
    D -- "No, snooze every 15 min, up to 3 times" --> CI
    D -- "Yes" --> E["Slot DONE"]
    D -- "No, snoozes used up" --> M2["Slot MISSED"]
    E --> F["Final review at 22:00"]
    M2 --> F
    F --> G{"Review saved?"}
    G -- "No" --> F
    G -- "Yes" --> H["Day complete"]
```

Each step repeats until its photo (or review) is saved, or until its deadline passes.

---

## Architecture

```mermaid
flowchart LR
    subgraph UI["UI"]
        Compose["Compose screens"] --> VM["ViewModels"]
    end

    VM --> Repo["DayRepository"]
    Repo --> Room[("Room database")]
    Repo --> DS[("DataStore settings")]

    subgraph Alarms["Alarms"]
        Sched["AlarmScheduler"] --> Recv["AlarmReceiver"]
        Recv --> Notif["Notifications"]
    end

    Recv --> Repo
    Sched --> Repo

    Widget["Widget (Glance)"] --> Repo
    Lock["Focus lock service"] --> Repo
```

One `DayRepository` is shared by the UI, the receivers, the workers and the widget.

---

## Tech stack

| Area | Library |
|---|---|
| Language | Kotlin 2.4 |
| UI | Jetpack Compose, Material 3, Navigation Compose |
| Architecture | MVVM, manual dependency injection (no Hilt) |
| Storage | Room (with KSP), DataStore Preferences |
| Reminders | AlarmManager (exact alarms) |
| Background work | WorkManager (midnight job, widget refresh, weekly backup, OCR) |
| Camera | CameraX |
| Widget | Jetpack Glance |
| Text recognition | ML Kit Text Recognition (bundled Latin model, parked) |
| App lock | AndroidX Biometric |
| Build | Gradle with a version catalog, Android Gradle Plugin 9.5 |

---

## How to build

**Requirements**

- Android Studio, with its bundled JDK
- Android SDK platform 37 (`compileSdk` and `targetSdk` are 37; `minSdk` is 34)
- A phone or emulator running Android 14 or newer

**Commands** (on Windows use `gradlew.bat`)

```bash
./gradlew assembleDebug     # build the app
./gradlew test              # run the unit tests
```

Install the debug build from Android Studio over USB. The app is never published on Google Play.

---

## Project structure

```text
app/src/main/java/com/example/daytrack/
├── data/      entities, DAOs, database, settings, DayRepository
├── alarm/     AlarmScheduler, receivers, notifications, morning alarm service
├── ui/        screens: today, camera, review, history, stats, settings, debug, theme, components
├── widget/    Glance home-screen widget
├── focus/     focus lock rules, accessibility service, lock screen
├── stats/     pure statistics, consistency score, Buddy mood
├── nudge/     random nudges from Buddy
├── quotes/    offline quotes
├── backup/    ZIP backup and restore, weekly backup job
├── lock/      optional app lock
├── tile/      Quick Settings tile
├── ocr/       diary text recognition (parked)
├── work/      WorkManager jobs
└── util/      photo storage, time helpers, clock safety
```

---

## Phases done

- [x] 1 to 7. Alarm engine, morning plan, check-ins, evening review, widget, skip today, streak
- [x] 8. Schedule data class and settings
- [x] 9. Focus lock
- [x] 10. Backup, restore and app lock
- [x] 11. Weekend schedule, holiday mode and the tile
- [x] 12. Streak-freeze diamonds
- [x] 13. On-device OCR (parked, behind a "Labs" switch)
- [x] 14. Insights and plan vs actual
- [x] 15. Design system and Buddy
- [x] 16. Redesigned screens
- [x] 17. Buddy's mood, nudges and quotes
- [x] Clock safety, focus lock restart card and widget polish

---

## Privacy

- Works fully offline. The app has **no INTERNET permission**.
- No account, no backend, no analytics.
- Photos and data stay in the app's private storage on the phone.
- Android's own cloud backup is off. Backups are ZIP files you save yourself.

---

## Daily routine

After each phase:

```bash
git add -A
git commit -m "<what changed>"
git push
```

Never commit keystores, tokens or diary photos.

---

## Licence

© 2026 Rahul ([itzrahuldas](https://github.com/itzrahuldas)). **All rights reserved.**

The code is public so you can read it. It is **not open source**: you may not copy, modify, redistribute or publish it, or use the DayTrack name, Buddy or the icon, without my written permission. See [LICENSE](LICENSE). Third-party parts (the Plus Jakarta Sans font and the libraries) keep their own licences.
