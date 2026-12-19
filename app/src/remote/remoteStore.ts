import AsyncStorage from '@react-native-async-storage/async-storage';
import {
  ensureSettingsRestored,
  mirrorAllSettingsToBackup,
  SETTINGS_KEYS,
} from './persistentSettings';
import type { RemoteServerProfile } from './types';

export async function loadRemoteServers(): Promise<RemoteServerProfile[]> {
  await ensureSettingsRestored();
  try {
    const raw = await AsyncStorage.getItem(SETTINGS_KEYS.SERVERS_KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed : [];
  } catch {
    return [];
  }
}

export async function saveRemoteServers(servers: RemoteServerProfile[]): Promise<void> {
  await AsyncStorage.setItem(SETTINGS_KEYS.SERVERS_KEY, JSON.stringify(servers));
  void mirrorAllSettingsToBackup();
}
