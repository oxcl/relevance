# Later

Things the owner asked to be reminded of. Remove an entry when it is done.

- **Android app, once it runs on the owner's phone**: ask whether the GitHub sign-in works there. The emulator has no
  account, so only the server side of it was tested. Remind them to back up the signing key in
  `~/.local/share/relevance-android`.
- **History filter, once it runs on the owner's phone**: ask whether the videos left out are really missing from the
  YouTube history of their account. The emulator has no account, so this was never seen there.
  See [patches/youtube-history-filter](../patches/youtube-history-filter/README.md).
- **Feed filter for X, once it runs on the owner's phone**: ask whether signing in works in the patched X, whether the right
  posts disappear, and whether the feed feels slower. It was never seen in the whole app or with Jev's real answers.
  See [patches/x-feed-filter](../patches/x-feed-filter/README.md).
- **Relevance on F-Droid**: the merge request waits until the owner has tried the F-Droid version, read the request and said yes.
  Point the recipe at the newest version first (the branch says 1.2.0).

The time-travel test is described in [time-travel.md](time-travel.md).
