# Relevance for Android

Does what the website does, and installs the apps and keeps them up to date on top: create a store, add apps, choose
patches, versions, icons and texts, build and follow the log live, share recipes, manage patch lists, the signing key and
the notifications.
Native Kotlin and Jetpack Compose. The app talks to GitHub, to relevance.digga.pw (sign-in, app sources, build engine, live
logs) and to the hosts that app icons and linked APKs come from.

| Folder | What it does |
| --- | --- |
| `data/` | store files (`Patches.kt` changes the raw JSON, so fields the app doesn't know survive), GitHub, live logs, signing keys, settings; the token is encrypted with a key in the phone's key store |
| `install/` | download, checks, Android's installer, the check every 4 hours, notifications |
| `ui/` | the screens; `Grow.kt` draws the plant and the vine, `Art.kt` the app icons |

**Checks before an install:** the address belongs to the store's releases, the checksum matches, the package is the expected
one, and rebuilt apps carry the store's key. If one fails, nothing is installed and the app says why.

**Downloads are kept** (`Downloads.kt`): the same version is never loaded twice, and a download that broke off goes on where it
stopped. The checksum is checked again before every install. At most 1 GB, the files unused for longest go first.

**Updates without a question** need Android 12 and an app that was installed by Relevance. They run on Wi-Fi.

**Sign-in:** the app makes a secret and sends only its hash to `/api/auth/login?challenge=`. The server returns GitHub's code
with a seal over code and hash; `/api/auth/app` gives out the token only for the secret itself, so another app that
catches the link can't use it.

```sh
nix develop ..#android                      # in this folder
gradle testGithubDebugUnitTest assembleGithubDebug
```

A debug build can use a test server: `am start … --es api http://10.0.2.2:8099 --es raw … --es site … --es uploads …
--es signin <token>`, and `--es check 1` runs the periodic check at once.

Links to `relevance.digga.pw/recipe` open in the app. `app/public/.well-known/assetlinks.json` holds the fingerprint of the
release key for that.

**Release:** raise `versionName` and `versionCode` in `app/build.gradle.kts`, and push to main. GitHub builds, signs and
publishes it as `android-v<version>` (secrets `RELEVANCE_ANDROID_KEYSTORE_BASE64` and `RELEVANCE_ANDROID_KEYSTORE_PASSWORD`), and installed apps
offer the update. `relevance.digga.pw/android` always leads to the newest version.

**F-Droid:** the flavor `fdroid` has no updates of its own, asks before the first install, updates apps by itself only when
that is switched on, and shows letters instead of the logos of other projects. Its texts and pictures are in
`fastlane/metadata/android` at the top of the repository (with a new version, add `changelogs/<versionCode>.txt`), and
[fdroid/pw.digga.relevance.yml](fdroid/pw.digga.relevance.yml) is the recipe for F-Droid's own repository. The build is
reproducible: `relevance-fdroid.apk` of a release and F-Droid's own build are the same file apart from the signature.

Font: Figtree, SIL Open Font License ([FIGTREE-LICENSE.txt](FIGTREE-LICENSE.txt)).
