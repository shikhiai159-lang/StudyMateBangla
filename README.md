# StudyMate বাংলা

Offline-first Kotlin Android study planner with Room persistence, task and note management, focus timer, progress, daily goal, reminders, bilingual UI, theme switch, and JSON backup/restore.

## Build
- Android Studio: open this folder, allow Gradle sync, then Build > Build APK(s). The GitHub Actions workflow provisions Gradle 8.9 automatically. This ZIP does not include the binary Gradle wrapper JAR.
- JDK: 17
- Android Gradle Plugin: 8.7.3
- Compile/target SDK: 35; minimum SDK: 24

No API key or network access is required at runtime. Data is stored locally in Room. Reminder scheduling uses WorkManager.

## GitHub Actions
Push this project to GitHub. The workflow `Android CI` installs Gradle 8.9, builds a debug APK, and uploads it as an artifact.

## Backup
Settings > Export backup creates a JSON file using Android's document picker. Restore imports that JSON file. Keep backups somewhere safe; app data is local to the device.
