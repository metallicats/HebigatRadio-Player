import AsyncStorage from '@react-native-async-storage/async-storage';

const LIKES_KEY = '@hebigatradio/track-likes-v1';

export async function loadLocalLikes(): Promise<Record<string, boolean>> {
  try {
    const raw = await AsyncStorage.getItem(LIKES_KEY);
    if (!raw) return {};
    const parsed = JSON.parse(raw);
    return parsed && typeof parsed === 'object' ? parsed : {};
  } catch {
    return {};
  }
}

export async function saveLocalLikes(likes: Record<string, boolean>): Promise<void> {
  await AsyncStorage.setItem(LIKES_KEY, JSON.stringify(likes));
}
