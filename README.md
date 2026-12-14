<h1 align="center">Tasker</h1>

<p align="center"><b>Tasks, habits and your calendar in one calm app.</b><br>Free, offline first, no account needed.</p>

<p align="center"><a href="../../releases/latest"><b>⬇ Download the latest APK</b></a></p>

<table align="center">
  <tr><th colspan="3">White theme</th></tr>
  <tr>
    <td><img src="screenshots/today.png" width="220" alt="Today"></td>
    <td><img src="screenshots/task-editor.png" width="220" alt="Task editor"></td>
    <td><img src="screenshots/month.png" width="220" alt="Month view"></td>
  </tr>
</table>

<table align="center">
  <tr><th colspan="3">Black theme</th><th>Dark theme</th></tr>
  <tr>
    <td><img src="screenshots/schedule.png" width="170" alt="Schedule"></td>
    <td><img src="screenshots/three-days.png" width="170" alt="3-day view"></td>
    <td><img src="screenshots/insights.png" width="170" alt="Insights"></td>
    <td><img src="screenshots/menu.png" width="170" alt="Side menu"></td>
  </tr>
</table>

<p align="center">
  ✅ Habits and to-dos &nbsp;·&nbsp; 📅 Day, week and month views &nbsp;·&nbsp; 🔄 Google Calendar sync<br>
  ☁️ Backup to Google Drive or Git &nbsp;·&nbsp; 📈 Insights &nbsp;·&nbsp; 🌍 10 languages
</p>

---

## Full details

### Features

- **Today** shows what is left for the day and how it is going.
- **Tasks** with notes, time, colour, deadline and repeats (every N days, months or years, or chosen weekdays). Notes save themselves.
- **Swipe a task** to skip it, move it to tomorrow, or shift a repeating task by a day.
- **Calendar views:** Schedule, Day, 3 days, Week and Month, with search by date. Busy all-day rows fold into "+N"; tap it to see everything.
- **Events, birthdays and deadlines**, with several notifications each.
- **Your own calendars** with names and colours. Hide one to leave it out of views, the score and widgets.
- **Insights** for 7, 30 or 90 days: completion, streak, daily bars, tips and per-task stats.
- **Look:** white, dark and black themes, accent colours (blue by default) and an optional glass style for menus and sheets.
- **Holidays for every country**, built in and offline, named in each country's language.
- **Home-screen widgets** and reminders.
- **Languages:** English, Spanish, German, French, Italian, Portuguese, Polish, Russian, Ukrainian and Turkish.

Your data stays on the phone in the app's private storage. Sync is optional and goes only to places you choose.

### Sync

Settings → **Sync** has two parts.

**Google Calendar (live, both ways).** Turn it on and pick your Google calendars. Their events show up in Tasker, and events you add or change there show up in Google Calendar. It uses the calendar accounts already on your phone, so there is nothing to log into. Notes:
- Tasker does not notify for Google events (Google Calendar already does).
- Simple repeats (daily, weekly on days, monthly, yearly) sync both ways; changes to a single occurrence of a repeating Google event are not shown.
- Turning a calendar off removes it from Tasker only. Nothing is deleted in Google.

**Backup & sync (tasks, habits and history between phones).** Pick one:

| Option | What you need |
| --- | --- |
| **Drive** | A Google account. Data goes to a hidden app folder in your Drive. |
| **GitHub** | A private repository (`user/name`) and a [fine-grained token](https://github.com/settings/personal-access-tokens) with *Contents: read and write* for that repository. |
| **Git** | Any Git server over HTTPS (GitLab, Codeberg, Gitea, your own…): the repository URL, user name and a token or password. |

Sync runs when you open the app and a few seconds after each change. Edits, deletes and unticks from every phone are merged; when the same task was changed on two phones, the newer change wins. The data is one `tasker.json` file.

<details>
<summary><b>One-time Google Drive setup for your own build</b></summary>

Google only lets apps use Drive after they are registered. This is free.

1. Open [Google Cloud Console](https://console.cloud.google.com/), create a project.
2. **APIs & Services → Library**: enable **Google Drive API**.
3. **OAuth consent screen**: choose *External*, fill in the app name and your email, add the scope `.../auth/drive.appdata`, and add your Google account under *Test users*.
4. **Credentials → Create credentials → OAuth client ID → Android**: package name `com.kirillshybaiev.dailytracker` and the SHA-1 of the key that signs your APK. For debug builds:
   `keytool -list -v -keystore ~/.android/debug.keystore -storepass android`
5. Install the APK signed with that key, then Settings → Backup & sync → Drive → Done.

</details>

### Install

Download the APK from [Releases](../../releases) and open it on your phone (Android 8.0 or newer). You may need to allow installing apps from unknown sources.

**Updating from 0.4.6 or older:** 0.5.2 is signed with a new key, so it can't install over the old app. In the old app go to Settings → Export, uninstall it, install 0.5.2, then Settings → Import.

### Build

1. Open the project in Android Studio and let Gradle sync.
2. **Build → Generate App Bundles or APKs → Generate APKs**. The APK is at `app/build/outputs/apk/debug/app-debug.apk`.
3. For a signed release, put a `keystore.properties` file in the project folder (it is ignored by Git):
   ```
   storeFile=C:/path/to/your-key.jks
   storePassword=...
   keyAlias=...
   keyPassword=...
   ```
   then run `./gradlew assembleRelease`. The APK is at `app/build/outputs/apk/release/app-release.apk`.

Tech: Kotlin, Jetpack Compose, Material 3, Gradle 9.4 (Kotlin DSL), min SDK 26. Package `com.kirillshybaiev.dailytracker`.

### Project layout

```
app/src/main/java/com/kirillshybaiev/dailytracker/
  MainActivity.kt      entry point, navigation, side menu
  Data.kt              models and repeat rules
  Store.kt             saving, import and export
  TrackerViewModel.kt  app state and actions
  Reminders.kt         notifications and alarms
  Widgets.kt           home screen widgets
  Strings.kt           translations, quotes, holidays
  Sync.kt              Google Calendar link, Drive / GitHub / Git backup and the merge rules
  Home.kt              Today screen
  TaskSheet.kt         task editor
  CalendarScreen.kt    month view
  Calendar.kt          Schedule, Day, 3 days and Week views
  SwipeRow.kt, TaskActions.kt, Pickers.kt, Onboarding.kt, RepeatingScreen.kt
  Pages.kt             insights, settings, calendars, language and holiday screens
  Ui.kt                theme, shared components, animations
  Glass.kt             glass effect and shaders
app/src/main/assets/
  translations.tsv     UI translations
  holidays/            per-country holiday files
app/src/test/          unit tests
app/src/androidTest/   UI tests (run on a phone: ./gradlew connectedDebugAndroidTest)
screenshots/           images for this README
```

### License

[MIT](LICENSE): free to use, change, share and sell, in any way. Keep the license notice.
