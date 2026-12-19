export interface SyncedLyricLine {
  timeMs: number | null;
  text: string;
}

export interface TrackLyricsData {
  synced: boolean;
  lines: SyncedLyricLine[];
}

const cache = new Map<string, TrackLyricsData | null>();
const LRC_LINE_REGEX = /^\[(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?\]\s*(.*)$/;

export function parseLrc(lrcText: string): SyncedLyricLine[] {
  const result: SyncedLyricLine[] = [];
  for (const rawLine of lrcText.split(/\r?\n/)) {
    const line = rawLine.trim();
    if (!line) continue;
    const match = LRC_LINE_REGEX.exec(line);
    if (!match) continue;
    const mins = Number(match[1]);
    const secs = Number(match[2]);
    const frac = match[3] ? Number(match[3].padEnd(3, '0')) : 0;
    const text = match[4].trim();
    if (!text) continue;
    result.push({
      timeMs: mins * 60_000 + secs * 1000 + frac,
      text,
    });
  }
  return result.sort((a, b) => (a.timeMs ?? 0) - (b.timeMs ?? 0));
}

function parsePlain(plainText: string): SyncedLyricLine[] {
  return plainText
    .split(/\r?\n/)
    .map((line) => line.trim())
    .filter(Boolean)
    .map((text) => ({ timeMs: null, text }));
}

function extractLyrics(item: any): TrackLyricsData | null {
  if (!item || typeof item !== 'object') return null;
  if (typeof item.syncedLyrics === 'string' && item.syncedLyrics.trim()) {
    const parsed = parseLrc(item.syncedLyrics);
    if (parsed.length > 0) return { synced: true, lines: parsed };
  }
  if (typeof item.plainLyrics === 'string' && item.plainLyrics.trim()) {
    const parsed = parsePlain(item.plainLyrics);
    if (parsed.length > 0) return { synced: false, lines: parsed };
  }
  return null;
}

export async function fetchTrackLyrics(params: {
  title: string;
  artist?: string;
  album?: string;
  durationMs?: number;
}): Promise<TrackLyricsData | null> {
  const title = params.title.trim();
  const artist = (params.artist ?? '').trim();
  if (!title) return null;

  const key = `${artist.toLowerCase()}|${title.toLowerCase()}`;
  if (cache.has(key)) return cache.get(key) ?? null;

  try {
    // 1. Exact lookup on LRCLIB
    const q = new URLSearchParams({ track_name: title });
    if (artist && artist.toLowerCase() !== 'unknown artist') {
      q.set('artist_name', artist);
    }
    if (params.album && params.album.toLowerCase() !== 'local library') {
      q.set('album_name', params.album);
    }
    if (params.durationMs && params.durationMs > 0) {
      q.set('duration', String(Math.round(params.durationMs / 1000)));
    }

    const res = await fetch(`https://lrclib.net/api/get?${q.toString()}`, {
      headers: { 'User-Agent': 'HebigatRadio/1.0 (https://radio.hebigat.com)' },
    });
    if (res.ok) {
      const data = await res.json();
      const extracted = extractLyrics(data);
      if (extracted) {
        cache.set(key, extracted);
        return extracted;
      }
    }

    // 2. Fallback search query on LRCLIB
    const searchQuery =
      artist && artist.toLowerCase() !== 'unknown artist' ? `${artist} ${title}` : title;
    const searchRes = await fetch(
      `https://lrclib.net/api/search?q=${encodeURIComponent(searchQuery)}`,
      { headers: { 'User-Agent': 'HebigatRadio/1.0 (https://radio.hebigat.com)' } },
    );
    if (searchRes.ok) {
      const list = await searchRes.json();
      if (Array.isArray(list)) {
        const syncedMatch = list.find((item) => typeof item?.syncedLyrics === 'string' && item.syncedLyrics.trim());
        const extracted = extractLyrics(syncedMatch ?? list[0]);
        cache.set(key, extracted);
        return extracted;
      }
    }
  } catch {
    // Ignore network errors and let user retry.
  }

  cache.set(key, null);
  return null;
}

export function findActiveLyricIndex(lines: SyncedLyricLine[], positionMs: number): number {
  let active = -1;
  for (let i = 0; i < lines.length; i++) {
    const t = lines[i].timeMs;
    if (t !== null && t <= positionMs + 150) {
      active = i;
    } else if (t !== null && t > positionMs + 150) {
      break;
    }
  }
  return active;
}
