# Feed filter for X

A Morphe patch. Every post in the home feed is first shown to Jev, TypeSafe's decision model, through OpenRouter
(`typesafe/jev-1.16`), together with two descriptions the owner wrote: what to show and what to hide. What doesn't fit
is hidden.

- One description is enough. With "show", everything that doesn't fit it is hidden. If a post fits both, it is hidden.
- The feeds For you, Following and Subscribed are filtered. Profiles, replies, searches, lists and bookmarks stay complete.
- Jev sees the author, the text (also of long posts), a quoted post, who reposted it or whom it answers, the title of a link
  or article, descriptions of images, and how many images or videos there are. It doesn't see the images themselves.
- A conversation in the feed is judged as a whole and shown or hidden as a whole. Promoted posts are judged like all others.
- Without a description and a key the patch does nothing.

How it works: X stores every page of a feed in its database and puts together what is visible from there. The patch
judges a page before it is stored (`FeedFilter.loaded`), all posts at once, and leaves the hidden ones out whenever X puts
the feed together (`FeedFilter.visible`). They stay in the database, so "Show it" can bring one back.

- The feed waits up to 8 s for the decisions. What isn't decided by then is shown, and hidden the next time.
- After an error (no connection, refused key, no credit) nothing is hidden, a note says why, and it is tried again later.
- The last 800 decisions are remembered, so no post is paid for twice. New descriptions start anew.
- If nothing fits on several pages in a row, loading slows down, so that X doesn't run through the whole feed.

The setup opens by itself once, when the feed loads for the first time. After that: the "Feed filter" icon among the apps.

To use it, add a custom patch to X in Relevance (tool Morphe). Name: `Feed filter`, bundle:
`https://github.com/oxcl/relevance/releases/download/x-feed-filter-1/feed-filter-1.mpp`

Build and check against X versions: `bun scripts/build-patch.ts patches/x-feed-filter out/ x.apk …`
Applies to 12.48.0, 12.50.0, 12.52.0, 12.54.0 and 12.54.3 (merged APKs). X's names are scrambled and differ in each of them;
the patch finds the fields of a post by what X's data classes print in `toString()`, and fails if one is missing.

Tested with X's own code from 12.54.3 in a small app: its real post objects, through its real methods, with a stand-in for
OpenRouter. Not tested: the whole app with an account, because X has no version for the emulator, and Jev's own answers.

GPL-3.0, like the rest of Relevance.
