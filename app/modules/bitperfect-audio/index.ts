import { EventEmitter, requireOptionalNativeModule } from 'expo-modules-core';

export interface LocalTrack {
  id: string;
  uri: string;
  artworkUri?: string | null;
  title: string;
  artist: string;
  album: string;
  year?: string | null;
  durationMs: number;
  mimeType: string;
  size: number;
  fileName: string;
  folder: string;
}

export interface AudioRouteInfo {
  outputDeviceName: string;
  isUsbDac: boolean;
  isBluetooth: boolean;
  bluetoothCodec: string | null;
  supportsBitPerfectApi: boolean;
  supportedSampleRates: number[];
}

export interface BitPerfectStatus {
  state: 'idle' | 'loading' | 'playing' | 'paused' | 'error';
  uri: string | null;
  artworkUri: string | null;
  year: string | null;
  positionMs: number;
  durationMs: number;
  sourceSampleRate: number;
  outputSampleRate: number;
  bitDepth: number;
  channels: number;
  mimeType: string;
  outputDeviceName: string;
  isUsbDac: boolean;
  isBluetooth: boolean;
  bluetoothCodec: string | null;
  isBitPerfect: boolean;
  evidenceLevel: 'bit_perfect_usb' | 'bit_perfect_bt' | 'direct_pcm' | 'android_mixer' | 'idle';
  error: string | null;
}

export interface DownloadResult {
  uri: string;
  fileName: string;
  bytes: number;
  folder: string;
}

export interface LocalFileCheckResult {
  exists: boolean;
  fileName: string;
  uri: string | null;
}

export interface DeleteFileResult {
  deleted: boolean;
  error: string | null;
}

export interface DiscoveredMaServer {
  name: string;
  url: string;
  host: string;
  port: number;
}

export interface AudioFileMetadata {
  uri: string;
  title?: string | null;
  artist?: string | null;
  album?: string | null;
  albumArtist?: string | null;
  genre?: string | null;
  year?: string | null;
  trackNumber?: string | null;
  composer?: string | null;
  mimeType?: string | null;
  codec?: string | null;
  sampleRate?: number | null;
  bitDepth?: number | null;
  bitrateKbps?: number | null;
  channels?: number | null;
  durationMs?: number | null;
  replayGainTrackGain?: string | null;
  replayGainAlbumGain?: string | null;
  replayGainTrackPeak?: string | null;
  replayGainAlbumPeak?: string | null;
}

export interface SmbEntry {
  name: string;
  path: string;
  isDirectory: boolean;
  size: number;
  mimeType: string;
}

const nativeMod = requireOptionalNativeModule('BitPerfectAudio');
const emitter = nativeMod ? new EventEmitter(nativeMod as any) : null;

export const isBitPerfectNativeAvailable = Boolean(nativeMod);

export async function scanLocalLibrary(): Promise<LocalTrack[]> {
  if (!nativeMod) return [];
  return nativeMod.scanLocalLibrary();
}

export function getAudioRouteInfo(): AudioRouteInfo {
  if (!nativeMod) {
    return {
      outputDeviceName: 'System Output',
      isUsbDac: false,
      isBluetooth: false,
      bluetoothCodec: null,
      supportsBitPerfectApi: false,
      supportedSampleRates: [],
    };
  }
  return nativeMod.getAudioRouteInfo();
}

export function getBitPerfectStatus(): BitPerfectStatus {
  if (!nativeMod) {
    return {
      state: 'idle',
      uri: null,
      artworkUri: null,
      year: null,
      positionMs: 0,
      durationMs: 0,
      sourceSampleRate: 0,
      outputSampleRate: 0,
      bitDepth: 0,
      channels: 0,
      mimeType: '',
      outputDeviceName: 'System Output',
      isUsbDac: false,
      isBluetooth: false,
      bluetoothCodec: null,
      isBitPerfect: false,
      evidenceLevel: 'idle',
      error: null,
    };
  }
  return nativeMod.getStatus();
}

export async function playBitPerfect(
  uri: string,
  headers?: Record<string, string>,
): Promise<void> {
  if (!nativeMod) throw new Error('BitPerfectAudio native module is not available');
  await nativeMod.play(uri, headers ?? null);
}

export function pauseBitPerfect(): void {
  nativeMod?.pause();
}

export function resumeBitPerfect(): void {
  nativeMod?.resume();
}

export function seekBitPerfect(positionMs: number): void {
  nativeMod?.seekTo(positionMs);
}

export function stopBitPerfect(): void {
  nativeMod?.stop();
}

export async function smbList(params: {
  host: string;
  port?: number;
  share: string;
  path: string;
  username?: string;
  password?: string;
  domain?: string;
}): Promise<SmbEntry[]> {
  if (!nativeMod) throw new Error('SMB native module is not available');
  return nativeMod.smbList(
    params.host,
    params.port ?? 445,
    params.share,
    params.path,
    params.username ?? '',
    params.password ?? '',
    params.domain ?? '',
  );
}

export async function smbStartStreamProxy(params: {
  host: string;
  port?: number;
  share: string;
  filePath: string;
  username?: string;
  password?: string;
  domain?: string;
}): Promise<string> {
  if (!nativeMod) throw new Error('SMB native module is not available');
  return nativeMod.smbStartStreamProxy(
    params.host,
    params.port ?? 445,
    params.share,
    params.filePath,
    params.username ?? '',
    params.password ?? '',
    params.domain ?? '',
  );
}

export async function downloadHttpToMusic(params: {
  url: string;
  fileName: string;
  mimeType?: string;
  headers?: Record<string, string>;
  conflictMode?: 'overwrite' | 'copy';
}): Promise<DownloadResult> {
  if (!nativeMod) throw new Error('Download native module is not available');
  return nativeMod.downloadHttpToMusic(
    params.url,
    params.fileName,
    params.mimeType ?? '',
    params.headers ?? null,
    params.conflictMode ?? 'copy',
  );
}

export async function downloadSmbToMusic(params: {
  host: string;
  port?: number;
  share: string;
  filePath: string;
  fileName: string;
  username?: string;
  password?: string;
  domain?: string;
  conflictMode?: 'overwrite' | 'copy';
}): Promise<DownloadResult> {
  if (!nativeMod) throw new Error('Download native module is not available');
  return nativeMod.downloadSmbToMusic({
    host: params.host,
    port: params.port ?? 445,
    share: params.share,
    filePath: params.filePath,
    fileName: params.fileName,
    username: params.username ?? '',
    password: params.password ?? '',
    domain: params.domain ?? '',
    conflictMode: params.conflictMode ?? 'copy',
  });
}

export async function checkLocalFileExists(fileName: string): Promise<LocalFileCheckResult> {
  if (!nativeMod) return { exists: false, fileName, uri: null };
  return nativeMod.checkLocalFileExists(fileName);
}

export async function deleteLocalFile(uri: string): Promise<DeleteFileResult> {
  if (!nativeMod) return { deleted: false, error: 'Native module unavailable' };
  return nativeMod.deleteLocalFile(uri);
}

export async function getFileMetadata(
  uri: string,
  headers?: Record<string, string>,
): Promise<AudioFileMetadata> {
  if (!nativeMod) return { uri };
  return nativeMod.getFileMetadata(uri, headers ?? null);
}

export async function savePersistentSettings(json: string): Promise<boolean> {
  if (!nativeMod) return false;
  return nativeMod.savePersistentSettings(json);
}

export async function loadPersistentSettings(): Promise<string | null> {
  if (!nativeMod) return null;
  return nativeMod.loadPersistentSettings();
}

export async function scanMusicAssistantServers(): Promise<DiscoveredMaServer[]> {
  if (!nativeMod) return [];
  return nativeMod.scanMusicAssistantServers();
}

export function setKeepScreenOn(enabled: boolean): void {
  try {
    nativeMod?.setKeepScreenOn(enabled);
  } catch {
    // Ignore when native module is unavailable (e.g. web / iOS)
  }
}

export function addPlaybackStateListener(
  listener: (status: BitPerfectStatus) => void,
): { remove: () => void } {
  if (!emitter) return { remove: () => {} };
  return emitter.addListener('onPlaybackState' as never, listener as never);
}

export function addTrackEndedListener(
  listener: () => void,
): { remove: () => void } {
  if (!emitter) return { remove: () => {} };
  return emitter.addListener('onTrackEnded' as never, listener as never);
}
