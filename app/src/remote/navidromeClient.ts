import { md5Hex } from './md5';
import type { PlayableTrack, RemoteServerProfile } from './types';

export interface NavidromeAlbum {
  id: string;
  name: string;
  artist: string;
  songCount: number;
  coverArt?: string;
}

export interface NavidromePlaylist {
  id: string;
  name: string;
  songCount: number;
  durationSec: number;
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

export async function getNavidromePlaylists(
  server: RemoteServerProfile,
): Promise<NavidromePlaylist[]> {
  const root = await fetchSubsonic(server, 'getPlaylists.view');
  const list = root.playlists?.playlist ?? [];
  return list.map((p: any) => ({
    id: String(p.id),
    name: String(p.name || 'Untitled Playlist'),
    songCount: Number(p.songCount || 0),
    durationSec: Number(p.duration || 0),
    coverArt: p.coverArt ? String(p.coverArt) : undefined,
  }));
}

export async function getNavidromePlaylistTracks(
  server: RemoteServerProfile,
  playlistId: string,
): Promise<PlayableTrack[]> {
  const root = await fetchSubsonic(server, 'getPlaylist.view', { id: playlistId });
  const entries = root.playlist?.entry ?? [];
  return entries.map((s: any) => mapSong(server, s));
}

export async function syncPlaylistToNavidrome(
  server: RemoteServerProfile,
  name: string,
  songIds: string[],
  existingPlaylistId?: string,
): Promise<{ playlistId: string }> {
  const base = server.hostOrUrl.trim().replace(/\/+$/, '');
  const auth = buildAuthParams(server);
  const params = new URLSearchParams();
  if (existingPlaylistId) {
    params.append('playlistId', existingPlaylistId);
  } else {
    params.append('name', name);
  }
  for (const sid of songIds) {
    params.append('songId', sid);
  }
  const url = `${base}/rest/createPlaylist.view?${auth}&${params.toString()}`;
  const res = await fetch(url);
  if (!res.ok) throw new Error(`Navidrome sync HTTP ${res.status}`);
  const data = await res.json();
  const root = data?.['subsonic-response'];
  if (!root || root.status !== 'ok') {
    throw new Error(root?.error?.message || 'Navidrome playlist sync failed');
  }
  const playlistId = String(root.playlist?.id || existingPlaylistId || '');
  return { playlistId };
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
    bitrateKbps: s.bitRate ? Number(s.bitRate) : undefined,
    bitDepth: s.bitDepth ? Number(s.bitDepth) : undefined,
    sampleRate: s.samplingRate ? Number(s.samplingRate) : undefined,
    channels: s.channelCount ? Number(s.channelCount) : undefined,
    fileSize: s.size ? Number(s.size) : undefined,
    genre: s.genre ? String(s.genre) : undefined,
    year: s.year ? String(s.year) : undefined,
    trackNumber: s.track ? String(s.track) : undefined,
    mimeType: s.contentType ? String(s.contentType) : undefined,
    filePath: s.path ? String(s.path) : undefined,
    replayGainTrackGain:
      s.replayGain?.trackGain !== undefined ? `${Number(s.replayGain.trackGain).toFixed(2)} dB` : undefined,
    replayGainAlbumGain:
      s.replayGain?.albumGain !== undefined ? `${Number(s.replayGain.albumGain).toFixed(2)} dB` : undefined,
    replayGainTrackPeak:
      s.replayGain?.trackPeak !== undefined ? String(s.replayGain.trackPeak) : undefined,
    replayGainAlbumPeak:
      s.replayGain?.albumPeak !== undefined ? String(s.replayGain.albumPeak) : undefined,
    source: 'navidrome',
  };
}
