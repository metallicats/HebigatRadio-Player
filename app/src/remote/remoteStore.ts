import AsyncStorage from '@react-native-async-storage/async-storage';
import type { RemoteServerProfile } from './types';

const STORAGE_KEY = '@hebigatradio/remote-servers-v1';

export async function loadRemoteServers(): Promise<RemoteServerProfile[]> {
  try {
    const raw = await AsyncStorage.getItem(STORAGE_KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed : [];
  } catch {
    return [];
  }
}

export async function saveRemoteServers(servers: RemoteServerProfile[]): Promise<void> {
  await AsyncStorage.setItem(STORAGE_KEY, JSON.stringify(servers));
}
