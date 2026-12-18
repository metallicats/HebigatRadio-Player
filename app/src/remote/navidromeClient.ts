import { md5Hex } from './md5';
import type { PlayableTrack, RemoteServerProfile } from './types';

export interface NavidromeAlbum {
  id: string;
  name: string;
  artist: string;
  songCount: number;
  coverArt?: string;
}

function buildAuthParams(server: RemoteServerProfile): string {
  const salt = Math.random().toString(36).slice(2, 10) + 'hb';
  const token = md5Hex((server.password ?? '') + salt);
  const q = new URLSearchParams({
    u: server.username ?? '',
    t: token,
    s: salt,
    v: '1.16.1',
    c: 'HebigatRadio',
    f: 'json',
  });
  return q.toString();
}

function buildUrl(
  server: RemoteServerProfile,
  endpoint: string,
  extra?: Record<string, string>,
): string {
  const base = server.hostOrUrl.trim().replace(/\/+$/, '');
  const auth = buildAuthParams(server);
  const extraStr = extra ? `&${new URLSearchParams(extra).toString()}` : '';
  return `${base}/rest/${endpoint}?${auth}${extraStr}`;
}

export function navidromeStreamUrl(server: RemoteServerProfile, trackId: string): string {
  // format=raw requests the original lossless file without server-side transcoding.
  return buildUrl(server, 'stream.view', { id: trackId, format: 'raw' });
}

export function navidromeCoverUrl(
  server: RemoteServerProfile,
  coverArtId?: string,
): string | undefined {
  if (!coverArtId) return undefined;
  return buildUrl(server, 'getCoverArt.view', { id: coverArtId, size: '300' });
}

async function fetchSubsonic(
  server: RemoteServerProfile,
  endpoint: string,
  extra?: Record<string, string>,
): Promise<any> {
  const res = await fetch(buildUrl(server, endpoint, extra));
  if (!res.ok) throw new Error(`Navidrome HTTP ${res.status}`);
  const data = await res.json();
  const root = data?.['subsonic-response'];
  if (!root || root.status !== 'ok') {
    throw new Error(root?.error?.message || 'Navidrome authentication or API error');
  }
  return root;
}

export async function pingNavidrome(server: RemoteServerProfile): Promise<boolean> {
  await fetchSubsonic(server, 'ping.view');
  return true;
}

export async function getNavidromeAlbums(
  server: RemoteServerProfile,
  type: 'newest' | 'recent' | 'alphabeticalByName' | 'random' = 'newest',
  size = 40,
): Promise<NavidromeAlbum[]> {
  const root = await fetchSubsonic(server, 'getAlbumList2.view', {
    type,
    size: String(size),
  });
  const list = root.albumList2?.album ?? [];
  return list.map((a: any) => ({
    id: String(a.id),
    name: String(a.name || a.title || 'Untitled Album'),
    artist: String(a.artist || 'Unknown Artist'),
    songCount: Number(a.songCount || 0),
    coverArt: a.coverArt ? String(a.coverArt) : undefined,
  }));
}

export async function getNavidromeAlbumTracks(
  server: RemoteServerProfile,
  albumId: string,
): Promise<PlayableTrack[]> {
  const root = await fetchSubsonic(server, 'getAlbum.view', { id: albumId });
  const songs = root.album?.song ?? [];
  return songs.map((s: any) => mapSong(server, s));
}

export async function searchNavidromeTracks(
  server: RemoteServerProfile,
  query: string,
): Promise<PlayableTrack[]> {
  const root = await fetchSubsonic(server, 'search3.view', {
    query,
    songCount: '50',
    albumCount: '0',
    artistCount: '0',
  });
  const songs = root.searchResult3?.song ?? [];
  return songs.map((s: any) => mapSong(server, s));
}

export async function starNavidromeTrack(
  server: RemoteServerProfile,
  trackId: string,
  starred: boolean,
): Promise<void> {
  await fetchSubsonic(server, starred ? 'star.view' : 'unstar.view', { id: trackId });
}

function mapSong(server: RemoteServerProfile, s: any): PlayableTrack {
  const id = String(s.id);
  return {
    id: `navidrome:${server.id}:${id}`,
    title: String(s.title || 'Unknown Track'),
    artist: String(s.artist || 'Unknown Artist'),
    album: String(s.album || server.name),
    uri: navidromeStreamUrl(server, id),
    durationMs: s.duration ? Number(s.duration) * 1000 : undefined,
    artworkUrl: navidromeCoverUrl(server, s.coverArt ? String(s.coverArt) : undefined),
    formatLabel: s.suffix ? String(s.suffix).toUpperCase() : undefined,
    starred: Boolean(s.starred),
    userRating: s.userRating ? Number(s.userRating) : undefined,
    remoteServerId: server.id,
    remoteTrackId: id,
    source: 'navidrome',
  };
}
