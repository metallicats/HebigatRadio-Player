import AsyncStorage from '@react-native-async-storage/async-storage';
import {
  ensureSettingsRestored,
  mirrorAllSettingsToBackup,
  SETTINGS_KEYS,
} from './persistentSettings';

export async function loadLocalLikes(): Promise<Record<string, boolean>> {
  await ensureSettingsRestored();
  try {
    const raw = await AsyncStorage.getItem(SETTINGS_KEYS.LIKES_KEY);
    if (!raw) return {};
    const parsed = JSON.parse(raw);
    return parsed && typeof parsed === 'object' ? parsed : {};
  } catch {
    return {};
  }
}

export async function saveLocalLikes(likes: Record<string, boolean>): Promise<void> {
  await AsyncStorage.setItem(SETTINGS_KEYS.LIKES_KEY, JSON.stringify(likes));
  void mirrorAllSettingsToBackup();
}
