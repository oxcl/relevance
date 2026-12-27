# Later

Things the owner asked to be reminded of. Remove an entry when it is done.

## Start here (handoff, 2026-12-27)

The owner is at their PC and wants this work done by a Claude Code session running **on that PC**, not from the
cloud. The entries below are therefore ready to start. The owner has little time: short answers, few questions.

**State:** the site is live at https://relevance.digga.pw (`bun run deploy`), `main` is up to date, and the
owner has fixed the GitHub OAuth callback and signed in. Nothing has been tested with a real repository yet.

**Order**

1. Android emulator with Google Play and KVM. On NixOS, Google's emulator binary doesn't run as is: add it to
   `flake.nix` (nixpkgs `androidenv`).
2. Run YouTube with the patch in `docs/examples/youtube-hide-voice-search.kt`: original first, then patched.
3. A separate test repository. **Ask the owner before creating it**, unless they already agreed in this session:
   it is public (GitHub Pages needs that on free plans), and it gets its own signing key. Never use their real
   store for tests. The website sends an account that already has a repository from /setup to the dashboard, so
   create it with `gh` and follow the steps in `run()` in `app/src/pages/Setup.svelte`.
4. Publish the YouTube patch there with `publish_patch`, and follow the build until the app is in the store.
5. The time-travel test. Suggested: YouTube, Reddit and Binary Eye, starting about 6 months back.

**Useful**

- MCP from a terminal: `bun run build:mcp`, then `bun scripts/mcp-call.ts <tool> '<json>'`. `REPO=owner/name`
  connects a repository, `ANDROID_HOME` finds adb, `OUT` is the folder for screenshots.
- APKPure had no YouTube 21.35.448 or 21.28.208, which Morphe supports; 21.23.492 and 20.26.46 were there.
- A build signed with another key can't replace an installed app: uninstall it first (test device only).

## Time-travel test of automatic updates

**Asked:** 2026-12-26. **Ready to start**, see above.

**Goal:** find out whether automatic updating and patching would really have worked over time. Start as if
we were in the past, with the app version and patch bundle of that day, then move forward release by release
and let Relevance update by itself. Once it is set up, it should run without the owner.

**Idea**

1. Pick 2 or 3 apps with a long public version history, and a start date some months back. Include one
   ReVanced app, one Morphe app, and one with a patch written through the MCP.
2. Build a timeline from release dates: app versions and patch bundle versions.
3. For each date on the timeline, show the engine only what existed then, and run the real code:
   `checkUpdates` (`engine/check.ts`), then plan, fetch, patch, sign and publish (`engine/build.ts`).
   Keep `.relevance/state` between steps, as a real repository would.
4. After each step, record: was the update noticed, which version was chosen, did the patches apply, was the
   signature the same, does the app start on the emulator, does it install over the previous build.
5. Report a timeline of what updated by itself, what stopped and asked for attention (and whether that was
   right), and what broke silently. The last kind matters most.

**What has to be made replayable**

- App versions: a source that keeps old APKs, filtered by date.
- Patch bundles: `resolveBundle` and `fetchCli` always take the newest release. They need a "not after this
  date" setting. The patch CLI has to match the bundle's age as well.
- Patch lists: the engine reads the current list, so old ones must be regenerated from the old bundles
  (or taken from the history of the `index` branch, if it is kept).

**To set up with the owner**

- A separate test repository, so their real store is not touched, with GitHub access for the agent.
- A place where the emulator runs with hardware acceleration (their PC). In the cloud container it only runs
  in slow software mode.
- Which apps and which start date.

## Agent tools against a real repository

**Asked:** 2026-12-26. **Ready to start**, see above. Use the test repository.

**Goal:** set up the MCP on the agent's own machine with `--repo owner/name`, write a YouTube patch, publish it
with `publish_patch`, and follow the build in GitHub Actions until the app is in the store. Judge whether the
tools are comfortable enough for other people's agents in a public product.

Everything before publishing can be tested without a repository; only this last part is open.

**Also on the PC:** run YouTube with the "Hide voice search button" patch on an emulator with Google Play, or a
phone, and look at the search box. The patch applies and changes one instruction on 21.23.492 and 21.51.370, but
it was never seen running: the cloud emulator has no Google Play and is too slow for YouTube, even unpatched.
The patch is in docs/examples/youtube-hide-voice-search.kt.
