# Contributing to Scout

Thank you for your interest in contributing to **Scout**!

## Getting Started

1. **Fork** the repository on GitHub.
2. **Clone** your fork:
   ```bash
   git clone https://github.com/<your-username>/Scout.git
   ```
3. Open the project in **Android Studio** (or build from the command line with JDK 17):
   ```bash
   ./gradlew assembleDebug
   ```
4. Create a new branch for your change:
   ```bash
   git checkout -b fix/my-change
   ```

## Guidelines

- **Offline-first**: Never add `android.permission.INTERNET` or any network/telemetry SDK.
- **Keep PRs focused**: One feature or bug fix per pull request.
- **Test before submitting**: Run `./gradlew testDebugUnitTest` and verify on an Android device or emulator.
- **Respect the Code of Conduct**: Be welcoming and constructive in issues and reviews.
