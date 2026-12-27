# Relevance for Android

Shows the apps of a store, installs them, keeps them up to date, starts builds and follows them.
Native Kotlin and Jetpack Compose. The app talks only to GitHub, and to relevance.digga.pw for the sign-in.

| Folder | What it does |
| --- | --- |
| `data/` | store files (the parts of `shared/types.ts` it needs), GitHub, settings; the token is encrypted with a key in the phone's key store |
| `install/` | download, checks, Android's installer, the check every 4 hours, notifications |
| `ui/` | the screens; `Grow.kt` draws the plant and the vine |

**Checks before an install:** the address belongs to the store's releases, the checksum matches, the package is the expected
one, and rebuilt apps carry the store's key. If one fails, nothing is installed and the app says why.

**Updates without a question** need Android 12 and an app that was installed by Relevance. They run on Wi-Fi.

**Sign-in:** the app makes a secret and sends only its hash to `/api/auth/login?challenge=`. The server returns GitHub's code
with a seal over code and hash; `/api/auth/app` gives out the token only for the secret itself, so another app that
catches the link can't use it.

```sh
nix develop ..#android                      # in this folder
gradle testDebugUnitTest assembleDebug
```

A debug build can use a test server: `am start … --es api http://10.0.2.2:8099 --es signin <token>`, and `--es check 1`
runs the periodic check at once.

**Release:** raise `versionName` in `app/build.gradle.kts`, then push the tag `android-v<version>`. GitHub builds, signs and
publishes it (secrets `RELEVANCE_ANDROID_KEYSTORE_BASE64` and `RELEVANCE_ANDROID_KEYSTORE_PASSWORD`), and installed apps
offer the update. `relevance.digga.pw/android` always leads to the newest version.

Font: Figtree, SIL Open Font License ([FIGTREE-LICENSE.txt](FIGTREE-LICENSE.txt)).
