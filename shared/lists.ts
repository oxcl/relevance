import type { PatchSource } from './types';

/**
 * The patch lists every store has. The first one of a tool is its official list, and the one an app without a choice uses.
 * The others are made by people who have nothing to do with Relevance. They are here because many use them (200 stars or
 * more), they follow new versions of their apps, and they are not mainly about getting paid features for free.
 * The app has the same lists in data/Patches.kt.
 */
export const BUILTIN_SOURCES: PatchSource[] = [
  { id: 'morphe', tool: 'morphe', name: 'Morphe', url: 'https://github.com/MorpheApp/morphe-patches', builtin: true },
  { id: 'revanced', tool: 'revanced', name: 'ReVanced', url: 'https://gitlab.com/ReVanced/revanced-patches', builtin: true },
  { id: 'lsposed', tool: 'lspatch', name: 'LSPosed modules', url: 'https://modules.lsposed.org', builtin: true },
  { id: 'piko', tool: 'morphe', name: 'Piko', url: 'https://github.com/crimera/piko', builtin: true, about: 'X and Instagram' },
  { id: 'rvx', tool: 'morphe', name: 'RVX', url: 'https://github.com/anddea/revanced-patches', builtin: true, about: 'YouTube and YouTube Music' },
  { id: 'patcheddit', tool: 'morphe', name: 'Patcheddit', url: 'https://github.com/wchill/patcheddit', builtin: true, about: 'Boost, Sync and other Reddit apps' },
  { id: 'hushfacebook', tool: 'morphe', name: 'Hushfacebook', url: 'https://github.com/SysAdminDoc/hushfacebook', builtin: true, about: 'Facebook' },
  { id: 'hushmessenger', tool: 'morphe', name: 'Hushmessenger', url: 'https://github.com/SysAdminDoc/hushmessenger', builtin: true, about: 'Messenger' },
  { id: 'hushfeed', tool: 'morphe', name: 'Hushfeed', url: 'https://github.com/SysAdminDoc/hushfeed', builtin: true, about: 'TikTok' },
  { id: 'hushtelegram', tool: 'morphe', name: 'HushTelegram', url: 'https://github.com/SysAdminDoc/hushtelegram', builtin: true, about: 'Telegram' },
  { id: 'spicetify', tool: 'morphe', name: 'Spicetify', url: 'https://github.com/spicetify/morphe-patches', builtin: true, about: 'Spotify' },
  { id: 'gboard', tool: 'morphe', name: 'Gboard patches', url: 'https://github.com/jasonwu1994/gboard-patches', builtin: true, about: 'Gboard' },
  { id: 'google-photos', tool: 'morphe', name: 'Google Photos patches', url: 'https://github.com/akash-sriram/morphe-google-photos', builtin: true, about: 'Google Photos' },
  { id: 'bearinmindcat', tool: 'morphe', name: 'BearInMindCat', url: 'https://github.com/BearInMindCat/morphe-patches', builtin: true, about: 'Google Maps, Waze, Gmail and Samsung apps' },
];

/** The official list of a tool */
export const mainSource = (tool: string) => BUILTIN_SOURCES.find((s) => s.tool === tool);

/** Who makes a list, when it isn't an official one */
export function madeBy(s: PatchSource): string | null {
  return mainSource(s.tool)?.id === s.id ? null : s.url.match(/^https:\/\/(?:github|gitlab)\.com\/([^/]+)/)?.[1] || null;
}

/** The list a build takes its patches from */
export const sourceOf = (all: PatchSource[], tool: string, id?: string) => all.find((s) => s.id === id && s.tool === tool) || mainSource(tool);
