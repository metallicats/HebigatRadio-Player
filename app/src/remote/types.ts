export type RemoteProtocol = 'navidrome' | 'smb' | 'webdav';
export type CoverArtStyle = 'cd' | 'cassette';

export interface LocalPlaylistTrackRef {
  uri: string;
  title: string;
  artist: string;
  album: string;
  artworkUrl?: string;
  durationMs?: number;
  fileName?: string;
}

export interface LocalPlaylist {
  id: string;
  name: string;
  tracks: LocalPlaylistTrackRef[];
  navidromeServerId?: string;
  navidromePlaylistId?: string;
  updatedAt: number;
}

export interface RemoteServerProfile {
  id: string;
  protocol: RemoteProtocol;
  name: string;
  /** Base HTTP(S) URL for Navidrome or WebDAV; hostname/IP for SMB. */
  hostOrUrl: string;
  /** Optional TCP port for SMB (default 445). */
  port?: number;
  /** Share name for SMB (e.g. "Music"). */
  share?: string;
  /** Optional Windows/AD domain for SMB. */
  domain?: string;
  username?: string;
  password?: string;
}

export interface PlayableTrack {
  id: string;
  title: string;
  artist: string;
  album: string;
  uri: string;
  headers?: Record<string, string>;
  durationMs?: number;
  artworkUrl?: string;
  formatLabel?: string;
  starred?: boolean;
  userRating?: number;
  remoteServerId?: string;
  remoteTrackId?: string;
  bitrateKbps?: number;
  bitDepth?: number;
  sampleRate?: number;
  channels?: number;
  fileSize?: number;
  genre?: string;
  year?: string;
  trackNumber?: string;
  mimeType?: string;
  filePath?: string;
  replayGainTrackGain?: string;
  replayGainAlbumGain?: string;
  replayGainTrackPeak?: string;
  replayGainAlbumPeak?: string;
  source: 'local' | 'navidrome' | 'smb' | 'webdav';
  smbSource?: {
    host: string;
    port?: number;
    share: string;
    filePath: string;
    username?: string;
    password?: string;
    domain?: string;
  };
}

export interface RemoteBrowserEntry {
  id: string;
  name: string;
  path: string;
  isDirectory: boolean;
  size?: number;
  mimeType?: string;
  track?: PlayableTrack;
}

export const AUDIO_FILE_REGEX = /\.(flac|wav|mp3|m4a|alac|aac|ogg|opus|aiff|aif|wv)$/i;

export function base64Encode(input: string): string {
  const chars = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/';
  const bytes = new TextEncoder().encode(input);
  let output = '';
  for (let i = 0; i < bytes.length; i += 3) {
    const b0 = bytes[i];
    const b1 = i + 1 < bytes.length ? bytes[i + 1] : 0;
    const b2 = i + 2 < bytes.length ? bytes[i + 2] : 0;
    output += chars[b0 >> 2];
    output += chars[((b0 & 3) << 4) | (b1 >> 4)];
    output += i + 1 < bytes.length ? chars[((b1 & 15) << 2) | (b2 >> 6)] : '=';
    output += i + 2 < bytes.length ? chars[b2 & 63] : '=';
  }
  return output;
}
