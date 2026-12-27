# Contributing to CloudVault

Thanks for helping improve **CloudVault**! Contributions of all sizes are welcome — bug fixes, UI tweaks, docs, and tests.

## Issue Response Plan
- **Goal:** Triage and reply to every new issue or PR within **24 hours** (typically evenings IST).
- **Notifications:** GitHub watch notifications are enabled for issues, PRs, and Discussions.
- For general questions, setup help, or feature ideas, please use **[GitHub Discussions](https://github.com/worriedwolf629-sudo/cloudvault/discussions)**.
- Look for issues labeled **`good first issue`** if you're making your first contribution.

## Development Setup

### Android App (`app/`)
Prerequisites: **JDK 17+**, **Android SDK (API 36)**.

```bash
git clone https://github.com/worriedwolf629-sudo/cloudvault.git
cd cloudvault
./gradlew testDebugUnitTest assembleDebug
```

No API keys are required to build or run tests — every user enters their own Telegram or Google Drive keys inside the app.

### Local Web Companion (`web-companion/`)
Prerequisites: **Node.js 22.5+**.

```bash
cd web-companion
npm install
npm test
npm start
```

## Pull Request Guidelines
1. Keep PRs small and focused on one change.
2. Never commit secrets, API keys, `local.properties`, `.keystore` files, or `web-companion/data/`.
3. Run the relevant tests (`./gradlew testDebugUnitTest` and/or `npm test`) before opening a PR.
4. For UI changes, attach a screenshot or short clip.

## Reporting Bugs
Use the **Bug report** issue template and include your Android version (or Node.js version), steps to reproduce, and any relevant redacted log output (never paste tokens, phone numbers, or API keys).
