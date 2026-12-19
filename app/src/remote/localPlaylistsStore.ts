import AsyncStorage from '@react-native-async-storage/async-storage';
import {
  ensureSettingsRestored,
  mirrorAllSettingsToBackup,
  SETTINGS_KEYS,
} from './persistentSettings';
import type { LocalPlaylist } from './types';

export async function loadLocalPlaylists(): Promise<LocalPlaylist[]> {
  await ensureSettingsRestored();
  try {
    const raw = await AsyncStorage.getItem(SETTINGS_KEYS.PLAYLISTS_KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed : [];
  } catch {
    return [];
  }
}

export async function saveLocalPlaylists(playlists: LocalPlaylist[]): Promise<void> {
  await AsyncStorage.setItem(SETTINGS_KEYS.PLAYLISTS_KEY, JSON.stringify(playlists));
  void mirrorAllSettingsToBackup();
}
