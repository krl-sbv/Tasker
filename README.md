# Tasker

A calm, minimal task, habit and calendar app for Android, built with Kotlin and Jetpack Compose.

<p>
  <img src="screenshots/today.png" width="260" alt="Today screen">
  <img src="screenshots/schedule.png" width="260" alt="Schedule view">
  <img src="screenshots/task-editor.png" width="260" alt="Task editor">
</p>
<p>
  <img src="screenshots/month.png" width="260" alt="Month view">
  <img src="screenshots/week.png" width="260" alt="Week view">
  <img src="screenshots/insights.png" width="260" alt="Insights">
</p>
<p>
  <img src="screenshots/today-dark.png" width="260" alt="Today screen in dark theme">
  <img src="screenshots/menu.png" width="260" alt="Side menu">
  <img src="screenshots/settings.png" width="260" alt="Settings">
</p>

## Features

- **Today screen** with a simple "How it's going" score for the day.
- **Tasks** with title, notes, time, colour, deadline and repeat rules (every N days, months or years, or chosen weekdays). Notes save themselves while you type.
- **Swipe a task** for quick actions: skip, move to tomorrow, or shift a repeating task by one day.
- **Calendar views:** Schedule, Day, 3 days, Week and Month, with search by date.
- **Events, birthdays and deadlines**, with several notifications per item.
- **Your own calendars** with names and colours; hide one to leave it out of views, the score and widgets.
- **Glass look** for menus, sheets and buttons, inspired by ColorOS, iOS, HyperOS, One UI, OriginOS, HarmonyOS or Windows, or turned off.
- **Light, dark and black themes** with a choice of accent colour.
- **Holidays for every country**, bundled with the app (works offline), with names in each country's own language.
- **Insights** for the last 7, 30 or 90 days: completion rate, streak, daily bars, tips and per-task stats.
- **Home-screen widgets** and reminders.
- **Languages:** English, Spanish, German, French, Italian, Portuguese, Polish, Russian, Ukrainian and Turkish.

All data is stored locally on the device, in a JSON file in the app's private storage. There is no account and no cloud sync. You can export and import a backup in Settings.

## Install

Download the APK from the [Releases](../../releases) page and open it on your phone (Android 8.0 or newer). You may need to allow installing apps from unknown sources.

## Tech stack

- Kotlin, Jetpack Compose, Material 3
- Gradle (Kotlin DSL), Android Studio
- Package: `com.kirillshybaiev.dailytracker`
- Min SDK 26

## Build

1. Open the project in Android Studio.
2. Let Gradle sync.
3. Run on a device or emulator, or build an APK with **Build → Generate App Bundles or APKs → Generate APKs**.

The debug APK is created at `app/build/outputs/apk/debug/app-debug.apk`.

## Project layout

```
app/src/main/java/com/kirillshybaiev/dailytracker/
  Data.kt          models, storage, translations, holidays, reminders, widgets
  Ui.kt            theme, shared components, animations
  Glass.kt         glass effect and shaders
  Home.kt          Today screen, month view, task editor
  Calendar.kt      Schedule, Day, 3 days and Week views
  Pages.kt         insights, settings, calendars, language and holiday screens
  MainActivity.kt  entry point, navigation, side menu
app/src/main/assets/
  translations.tsv UI translations
  holidays/        per-country holiday files
app/src/test/      unit tests
screenshots/       images for this README
```
