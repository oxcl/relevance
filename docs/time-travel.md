# Time-travel test of automatic updates

Run on 2026-12-27, replaying 2026-06-27 to 2026-12-26 day by day with the real engine, the real patch bundles and
command-line tools of each day, and an Android 14 emulator. Apps: YouTube (Morphe, plus the agent-written patch from
`docs/examples`), Reddit (Morphe), Binary Eye (ReVanced).

## Result with engine 1.6.0

| App | Builds | Installed over the last one | Started | Versions |
| --- | --- | --- | --- | --- |
| YouTube | 23 | 23 | 23 | 20.51.39 → 21.04.223 → 21.13.164 → 21.23.492 |
| Reddit | 23 | 23 | 23 | 2026.14.0 → 2026.24.0 → 2026.37.0 |
| Binary Eye | 14 | 14 | 14 | 1.75.0 → 1.77.4, every release |

No build failed. Every update kept the signature and raised the version code.

It stopped eight times and told the owner each time:

| Day | App | Why | Right? |
| --- | --- | --- | --- |
| 07-03 | Reddit | Morphe dropped "Hide Trending Today shelf" and "Hide recommended communities shelf" | yes |
| 07-11 | YouTube | dropped "Video ads" | yes |
| 09-02 | YouTube | "Save to watch later" became "Save to Watch later" | **no**, fixed: capitals no longer matter |
| 10-07 | YouTube | dropped "Alternative thumbnails" | yes |
| 10-12 | YouTube | only an older version fitted (20.51.39 instead of 21.13.164); went on by itself on 10-31 | yes |
| 10-23 | Reddit | dropped "Show view count" | yes |
| 12-15 | Reddit | only an older version fits (2026.24.0 instead of 2026.37.0); still waiting at the end | yes |
| 12-26 | YouTube | "GmsCore support" became "MicroG support" and needs another MicroG app | yes, now explained, with a button to switch |

For dropped patches the replay played an owner who removes them after three days.

## What broke silently before, and is fixed

1. An app with a patch of its own lost all community patches: 1 of 144 was applied and the build was "successful".
2. When the patch index couldn't be loaded, the newest app version was built, which the patches don't support.
3. Reddit updates never reached phones: a Morphe patch gives every build the highest possible version code, so
   F-Droid saw nothing new. The same happened to every app when only its patches were updated.
4. APKPure has several files per version and the first was taken. For Reddit that was a 32-bit build that recent
   phones can't install; for YouTube 20.51.39 a file signed with another key, which stopped the update on day one.
5. An older app version could be published as an update. Android refuses to install it.
6. A failed build was never tried again until the app had a new version, even when new patches came.
7. When the patches had no app version in common, or looking for updates kept failing, nobody was told.
8. The website no longer suggested MicroG for YouTube after Morphe renamed the patch.

Points 1, 2 and 8 were found on GitHub and the website, 3 and 4 in the first replay, 5 to 7 in the data and code.

**Reddit apps built before 1.6.0 have to be uninstalled once**, because no version code is higher than theirs. The
owner gets a message when the first new build is published.

## Limits

- APKPure's list is today's list with later uploads hidden. Files it has deleted since are missing.
- ReVanced has had one patch bundle in this period, so only the app side moved there.
- "Started" means the process ran without a crash after 25 seconds and the screenshot shows the app. Signing in and
  playing videos were not tested.
- YouTube ran with a MicroG installed by hand; its updates were not replayed.

## Running it again

```sh
nix develop .#emulator   # emulator with Google Play, adb, build tools
bun run build:engine
DEVICE=emulator-5554 bun scripts/time-travel/run.ts <folder> <config.json> 2026-06-27 2026-12-26
```

The config is a `relevance.json`; `"patches": "recommended"` picks the recommended patches of the first day. It
continues where it stopped. Results are in `timeline.jsonl`, `logs/` and `screens/` of the folder. Three apps over
six months took about 2.5 hours. Test builds on GitHub go to a repository on a throwaway account, never to a real store.
