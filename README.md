# Relevance

Modify Android apps, build them in **your own GitHub Actions**, and publish them to your own
**store** and **F-Droid repository**, kept up to date automatically.

Live: https://relevance.digga.pw

## How it fits together

```
 Browser (static Svelte app)  ──GitHub API──▶  your repository
        │                                      ├─ relevance.json          apps, patches, settings
        │                                      ├─ .relevance/engine.mjs   build engine (auto-updated)
        │                                      ├─ .relevance/state/*.json build state & history
        │                                      ├─ .github/workflows/      build · publish · daily updates
        │                                      └─ Releases (APKs) + Pages (F-Droid repo)
        │
        └──▶ Cloudflare Worker (thin glue, no database)
              OAuth · CORS-free source previews · log relay (Durable Object) · uploads · email
```

- **app/** — the web app (Svelte 5 + Vite). All data lives in the user's repository.
- **engine/** — the build engine, bundled to one file and committed into each user's repository.
  APKPure apps are listed and downloaded through the API of APKPure's own app, because its website challenges
  CI runners. Of several files for one version, the one with the developer's key and 64-bit code is taken.
  Steps: plan → fetch (merges XAPK/APKS with APKEditor) → patch (ReVanced CLI, Morphe CLI, LSPatch)
  → customize (apktool: name, package, icon) → sign (apksigner) → publish (GitHub release)
  → site (fdroidserver index, plus redirects from old store links).
- **Stores** are pages of the web app (`/store/<owner>/<repo>`), rendered in the visitor's browser from the
  repository's public files. APKs download straight from GitHub Releases. Stores are unlisted: no
  directory, no search, `noindex`. To take one down, add it to `BLOCKED_STORES` in `shared/store.ts`.
- **patches/** — own patches with their source, such as the YouTube history filter.
- **mcp/** — an MCP server that lets a coding agent write patches on the user's own computer: decompile
  (jadx, apktool), compile Kotlin patches, apply them (ReVanced or Morphe CLI), test over adb and publish
  to the user's repository. Bundled to `/relevance-mcp.mjs`; users set it up on the `/agent` page.
  Every downloaded tool is pinned by version and SHA-256 in `mcp/tools.ts`.
- **worker/** — Cloudflare Worker. Live build logs are pushed by the engine with a GitHub Actions
  OIDC token and relayed to the browser over WebSocket.
- **shared/** — data model, version selection, source adapters (APKPure, F-Droid, GitHub
  Releases, direct URL, upload) and workflow templates.
- **android/** — the Android app: installs and updates the apps of a store, starts builds and follows them
  ([README](android/README.md)). Download: https://relevance.digga.pw/android
- **.github/workflows/index.yml** — indexes ReVanced, Morphe and LSPosed patch lists every 6 hours
  into the `index` branch (used for patch selection and version picking).

## Develop

```sh
nix develop            # bun, node, wrangler, java, apktool, apksigner
bun install
bun test tests/        # engine unit tests
bun scripts/shots.ts <dir>   # screenshots of every page with mocked data (after a build)
bun scripts/mcp-call.ts status '{}'   # call a tool of the built MCP server
bun run dev            # vite dev server (proxy /api to `wrangler dev` on :8787)
bun run deploy         # build + wrangler deploy
```

### Your own server

`bun run deploy` puts the website and the worker into a Cloudflare account of yours; change the name and domain in
`wrangler.jsonc` first and set the secrets below. In the Android app, enter its address under Settings, Relevance server.

### Worker secrets

| Secret | Purpose |
| --- | --- |
| `GITHUB_CLIENT_ID`, `GITHUB_CLIENT_SECRET` | GitHub OAuth App (callback `/api/auth/callback`) |
| `SESSION_SECRET` | signs email tokens |

Email notifications need a Cloudflare `send_email` binding named `EMAIL` (requires a domain with
Cloudflare Email Routing/Sending) and an `EMAIL_FROM` variable. Without it, the other three
channels (GitHub issue, in-app, F-Droid warning) still work.

## Responsibility

Relevance is a tool. It stores no APKs and runs no builds itself; users build and publish under
their own GitHub account and are responsible for what they build.

## Licence

Code and pictures are free software under the [GNU General Public License, version 3](LICENSE) (GPL-3.0-only).
Not ours, and only used to name the projects they stand for: the logos of ReVanced, Morphe, LSPatch, MicroG and others.
The font Figtree is under the [SIL Open Font License](android/FIGTREE-LICENSE.txt). The signs come from Google's Material Symbols
(Apache License 2.0).
