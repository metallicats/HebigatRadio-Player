import AsyncStorage from '@react-native-async-storage/async-storage';
import {
  loadPersistentSettings,
  savePersistentSettings,
} from '../../modules/bitperfect-audio';
import type { CoverArtStyle, LocalPlaylist, RemoteServerProfile } from './types';

const SERVERS_KEY = '@hebigatradio/remote-servers-v1';
const LIKES_KEY = '@hebigatradio/track-likes-v1';
const PLAYLISTS_KEY = '@hebigatradio/local-playlists-v1';
const COVER_STYLE_KEY = '@hebigatradio/cover-art-style-v1';
const MA_SERVER_KEY = '@hebigatradio/music-assistant-server-v1';

interface BackupBundle {
  version: 1;
  remoteServers?: RemoteServerProfile[];
  likedOverrides?: Record<string, boolean>;
  localPlaylists?: LocalPlaylist[];
  coverArtStyle?: CoverArtStyle;
  musicAssistantServer?: { url: string; name?: string; token?: string } | null;
}

let restorePromise: Promise<void> | null = null;

/**
 * On fresh install / reinstall, AsyncStorage is empty; restore any saved bundle
 * from shared storage (`Documents/HebigatRadio/hebigat-settings.json`).
 */
export function ensureSettingsRestored(): Promise<void> {
  if (restorePromise) return restorePromise;
  restorePromise = (async () => {
    try {
      const [hasServers, hasPlaylists, hasLikes, hasCover, hasMa] = await Promise.all([
        AsyncStorage.getItem(SERVERS_KEY),
        AsyncStorage.getItem(PLAYLISTS_KEY),
        AsyncStorage.getItem(LIKES_KEY),
        AsyncStorage.getItem(COVER_STYLE_KEY),
        AsyncStorage.getItem(MA_SERVER_KEY),
      ]);
      if (hasServers || hasPlaylists || hasLikes || hasCover || hasMa) return;

      const rawBackup = await loadPersistentSettings();
      if (!rawBackup) return;
      const parsed = JSON.parse(rawBackup) as BackupBundle;
      if (!parsed || typeof parsed !== 'object') return;

      const writes: Promise<void>[] = [];
      if (Array.isArray(parsed.remoteServers) && parsed.remoteServers.length > 0) {
        writes.push(AsyncStorage.setItem(SERVERS_KEY, JSON.stringify(parsed.remoteServers)));
      }
      if (Array.isArray(parsed.localPlaylists) && parsed.localPlaylists.length > 0) {
        writes.push(AsyncStorage.setItem(PLAYLISTS_KEY, JSON.stringify(parsed.localPlaylists)));
      }
      if (parsed.likedOverrides && typeof parsed.likedOverrides === 'object') {
        writes.push(AsyncStorage.setItem(LIKES_KEY, JSON.stringify(parsed.likedOverrides)));
      }
      if (parsed.coverArtStyle === 'cd' || parsed.coverArtStyle === 'cassette') {
        writes.push(AsyncStorage.setItem(COVER_STYLE_KEY, parsed.coverArtStyle));
      }
      if (parsed.musicAssistantServer && parsed.musicAssistantServer.url) {
        writes.push(AsyncStorage.setItem(MA_SERVER_KEY, JSON.stringify(parsed.musicAssistantServer)));
      }
      await Promise.all(writes);
    } catch {
      // Best-effort restore
    }
  })();
  return restorePromise;
}

export async function mirrorAllSettingsToBackup(): Promise<void> {
  try {
    const [rawServers, rawPlaylists, rawLikes, rawCover, rawMa] = await Promise.all([
      AsyncStorage.getItem(SERVERS_KEY),
      AsyncStorage.getItem(PLAYLISTS_KEY),
      AsyncStorage.getItem(LIKES_KEY),
      AsyncStorage.getItem(COVER_STYLE_KEY),
      AsyncStorage.getItem(MA_SERVER_KEY),
    ]);
    const bundle: BackupBundle = {
      version: 1,
      remoteServers: rawServers ? JSON.parse(rawServers) : [],
      localPlaylists: rawPlaylists ? JSON.parse(rawPlaylists) : [],
      likedOverrides: rawLikes ? JSON.parse(rawLikes) : {},
      coverArtStyle: rawCover === 'cassette' ? 'cassette' : 'cd',
      musicAssistantServer: rawMa ? JSON.parse(rawMa) : null,
    };
    await savePersistentSettings(JSON.stringify(bundle, null, 2));
  } catch {
    // Best-effort mirror
  }
}

export async function loadCoverArtStyle(): Promise<CoverArtStyle> {
  await ensureSettingsRestored();
  const val = await AsyncStorage.getItem(COVER_STYLE_KEY);
  return val === 'cassette' ? 'cassette' : 'cd';
}

export async function saveCoverArtStyle(style: CoverArtStyle): Promise<void> {
  await AsyncStorage.setItem(COVER_STYLE_KEY, style);
  void mirrorAllSettingsToBackup();
}

export const SETTINGS_KEYS = {
  SERVERS_KEY,
  LIKES_KEY,
  PLAYLISTS_KEY,
  COVER_STYLE_KEY,
};
