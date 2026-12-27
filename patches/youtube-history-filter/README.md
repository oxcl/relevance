# History filter for YouTube

A Morphe patch. Every video that is about to enter the YouTube history is first shown to Jev, TypeSafe's decision
model, through OpenRouter (`typesafe/jev-1.16`), together with the owner's own description of what they want to watch. What doesn't fit never gets into the history.

How it works: YouTube adds a video to the history through reports it sends while the video plays. The patch holds these
reports back (`HistoryFilter.send`) until Jev has answered, then sends them unchanged or keeps them. Nothing has to be
deleted afterwards. OpenRouter and Jev only see the title, the channel and the description.

- A video that couldn't be decided (no connection, refused key, no credit) stays out of the history, and the screen says why.
  It is asked again after 8 s, 45 s and 4 min, and when the description or the key changes.
- "Keep it" sends the held reports as long as the app still runs. Later it counts for the next time the video is played.
- Without a description and a connection the patch does nothing.
- The setup opens by itself once. After that: long press on the app's icon, "History filter".

Title and channel are enough: compared with also sending keywords and the start of the text below the video, 57 real
videos got the same decision in 49 to 57 cases, depending on the description. With several wishes in one description the
short form was better at German videos. It misses videos whose title says nothing ("I finally did it").

To use it, add a custom patch to YouTube in Relevance (tool Morphe). Name: `History filter`, bundle:
`https://github.com/oxcl/relevance/releases/download/youtube-history-filter-3/history-filter-3.mpp`

Build and check against YouTube versions: `bun scripts/build-patch.ts patches/youtube-history-filter out/ youtube.apk …`
Checked with 20.51.39, 21.23.492 and 21.51.370. On an emulator, without an account, with 21.23.492 and all Morphe patches.

The places in YouTube's code were found by Morphe's "Ghost mode" (GPL-3.0), so this patch is under GPL-3.0 too.

The first version asked Clef at Cloudflare directly, the second asked Clef through OpenRouter. A token from then is never sent to OpenRouter; connecting removes it.
