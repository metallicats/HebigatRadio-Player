import AsyncStorage from '@react-native-async-storage/async-storage';
import { ensureSettingsRestored, mirrorAllSettingsToBackup } from './persistentSettings';

export const MA_SERVER_STORAGE_KEY = '@hebigatradio/music-assistant-server-v1';

export interface MusicAssistantServerConfig {
  url: string;
  name?: string;
  token?: string;
}

export interface MusicAssistantPlayer {
  playerId: string;
  displayName: string;
  available: boolean;
  powered: boolean;
  state: string; // 'playing' | 'paused' | 'idle'
  volumeLevel: number; // 0..100
  provider: string;
}

export async function loadMusicAssistantConfig(): Promise<MusicAssistantServerConfig | null> {
  await ensureSettingsRestored();
  try {
    const raw = await AsyncStorage.getItem(MA_SERVER_STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw);
    return parsed?.url ? parsed : null;
  } catch {
    return null;
  }
}

export async function saveMusicAssistantConfig(
  cfg: MusicAssistantServerConfig | null,
): Promise<void> {
  if (!cfg) {
    await AsyncStorage.removeItem(MA_SERVER_STORAGE_KEY);
  } else {
    await AsyncStorage.setItem(MA_SERVER_STORAGE_KEY, JSON.stringify(cfg));
  }
  void mirrorAllSettingsToBackup();
}

function normalizeMaUrl(raw: string): string {
  let u = raw.trim().replace(/\/+$/, '');
  if (!u.startsWith('http://') && !u.startsWith('https://')) {
    u = u.includes(':') ? `http://${u}` : `http://${u}:8095`;
  }
  return u;
}

async function maCommand(
  server: MusicAssistantServerConfig,
  command: string,
  args?: Record<string, unknown>,
): Promise<any> {
  const baseUrl = normalizeMaUrl(server.url);
  const headers: Record<string, string> = {
    'Content-Type': 'application/json',
  };
  if (server.token?.trim()) {
    headers.Authorization = `Bearer ${server.token.trim()}`;
  }

  // Primary: Music Assistant HTTP JSON-RPC endpoint (/api)
  const res = await fetch(`${baseUrl}/api`, {
    method: 'POST',
    headers,
    body: JSON.stringify(args ? { command, args } : { command }),
  });

  if (res.status === 401 || res.status === 403) {
    throw new Error('Music Assistant requires an Access Token (Settings → Profile → Create Token).');
  }
  if (!res.ok) {
    const txt = await res.text().catch(() => '');
    throw new Error(`Music Assistant HTTP ${res.status}${txt ? `: ${txt.slice(0, 120)}` : ''}`);
  }

  const text = await res.text();
  if (!text) return null;
  const parsed = JSON.parse(text);
  if (parsed && typeof parsed === 'object' && 'error_code' in parsed) {
    throw new Error(parsed.details || parsed.error_code || 'Music Assistant command failed');
  }
  return parsed?.result !== undefined ? parsed.result : parsed;
}

export async function fetchMusicAssistantPlayers(
  server: MusicAssistantServerConfig,
): Promise<MusicAssistantPlayer[]> {
  const list = await maCommand(server, 'players/all');
  if (!Array.isArray(list)) return [];
  return list
    .map((p: any): MusicAssistantPlayer => ({
      playerId: String(p.player_id ?? p.id ?? ''),
      displayName: String(p.display_name ?? p.name ?? p.player_id ?? 'Player'),
      available: p.available !== false,
      powered: Boolean(p.powered),
      state: String(p.state ?? 'idle').toLowerCase(),
      volumeLevel: typeof p.volume_level === 'number' ? p.volume_level : 50,
      provider: String(p.provider ?? ''),
    }))
    .filter((p) => p.playerId.length > 0)
    .sort((a, b) => {
      if (a.available !== b.available) return a.available ? -1 : 1;
      return a.displayName.localeCompare(b.displayName);
    });
}

export async function playRadioOnMusicAssistant(
  server: MusicAssistantServerConfig,
  playerId: string,
  streamUrl: string,
): Promise<void> {
  await maCommand(server, 'player_queues/play_media', {
    queue_id: playerId,
    media: streamUrl,
    option: 'replace',
    radio_mode: false,
  });
}

export async function stopMusicAssistantPlayer(
  server: MusicAssistantServerConfig,
  playerId: string,
): Promise<void> {
  await maCommand(server, 'players/cmd/stop', { player_id: playerId });
}

export async function setMusicAssistantVolume(
  server: MusicAssistantServerConfig,
  playerId: string,
  volume0to100: number,
): Promise<void> {
  const level = Math.max(0, Math.min(100, Math.round(volume0to100)));
  await maCommand(server, 'players/cmd/volume_set', {
    player_id: playerId,
    volume_level: level,
  });
}
