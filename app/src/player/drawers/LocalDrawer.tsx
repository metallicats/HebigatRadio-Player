import { Disc3, FolderOpen, Heart, RefreshCw, Search } from 'lucide-react-native';
import { useCallback, useEffect, useMemo, useState } from 'react';
import {
  ActivityIndicator,
  PermissionsAndroid,
  Platform,
  Pressable,
  Text,
  TextInput,
  View,
} from 'react-native';
import {
  isBitPerfectNativeAvailable,
  type LocalTrack,
  scanLocalLibrary,
} from '../../../modules/bitperfect-audio';
import { useBitPerfectPlayer } from '@/hooks/useBitPerfectPlayer';
import BitPerfectMiniPlayer from '@/player/BitPerfectMiniPlayer';
import type { PlayableTrack } from '@/remote/types';
import { useTheme } from '@/theme/ThemeContext';

function formatDuration(ms: number): string {
  if (!ms || ms <= 0) return '';
  const total = Math.floor(ms / 1000);
  const m = Math.floor(total / 60);
  const s = total % 60;
  return `${m}:${s.toString().padStart(2, '0')}`;
}

export default function LocalDrawer() {
  const { colors } = useTheme();
  const { playQueue, currentTrack, status, isTrackLiked } = useBitPerfectPlayer();

  const [tracks, setTracks] = useState<LocalTrack[]>([]);
  const [loading, setLoading] = useState(false);
  const [permissionDenied, setPermissionDenied] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [query, setQuery] = useState('');

  const requestAndScan = useCallback(async () => {
    if (Platform.OS !== 'android' || !isBitPerfectNativeAvailable) {
      setError('Bit-perfect local library scanner is available on Android builds.');
      return;
    }

    setLoading(true);
    setError(null);
    setPermissionDenied(false);
    try {
      const apiLevel = typeof Platform.Version === 'number' ? Platform.Version : Number(Platform.Version);
      const perm =
        apiLevel >= 33
          ? PermissionsAndroid.PERMISSIONS.READ_MEDIA_AUDIO
          : PermissionsAndroid.PERMISSIONS.READ_EXTERNAL_STORAGE;

      const granted = await PermissionsAndroid.request(perm, {
        title: 'Local Music Access',
        message: 'Hebigat Radio needs permission to scan local FLAC, WAV, and audio files on your device.',
        buttonPositive: 'Allow',
        buttonNegative: 'Cancel',
      });

      if (granted !== PermissionsAndroid.RESULTS.GRANTED) {
        setPermissionDenied(true);
        setLoading(false);
        return;
      }

      const found = await scanLocalLibrary();
      setTracks(found);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Failed to scan local library');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void requestAndScan();
  }, [requestAndScan]);

  const filtered = useMemo(() => {
    const q = query.trim().toLowerCase();
    if (!q) return tracks;
    return tracks.filter(
      (t) =>
        t.title.toLowerCase().includes(q) ||
        t.artist.toLowerCase().includes(q) ||
        t.album.toLowerCase().includes(q) ||
        t.fileName.toLowerCase().includes(q),
    );
  }, [tracks, query]);

  const playableQueue: PlayableTrack[] = useMemo(
    () =>
      filtered.map((t) => ({
        id: `local:${t.id}`,
        title: t.title,
        artist: t.artist,
        album: t.album,
        uri: t.uri,
        artworkUrl: t.artworkUri ?? undefined,
        durationMs: t.durationMs,
        source: 'local',
      })),
    [filtered],
  );

  return (
    <View style={{ gap: 12 }}>
      <BitPerfectMiniPlayer />

      {/* Search + Rescan row */}
      <View style={{ flexDirection: 'row', alignItems: 'center', gap: 8 }}>
        <View
          style={{
            flex: 1,
            flexDirection: 'row',
            alignItems: 'center',
            gap: 8,
            paddingHorizontal: 10,
            paddingVertical: 8,
            borderRadius: 10,
            borderWidth: 1,
            borderColor: colors.softBorder,
            backgroundColor: `${colors.ink}08`,
          }}
        >
          <Search size={15} color={colors.muted} />
          <TextInput
            value={query}
            onChangeText={setQuery}
            placeholder="Filter local tracks, artists, albums..."
            placeholderTextColor={colors.muted}
            style={{ flex: 1, color: colors.ink, fontSize: 13, padding: 0 }}
          />
        </View>
        <Pressable
          onPress={() => void requestAndScan()}
          style={{
            padding: 10,
            borderRadius: 10,
            borderWidth: 1,
            borderColor: colors.softBorder,
            backgroundColor: `${colors.ink}08`,
          }}
        >
          {loading ? (
            <ActivityIndicator size="small" color={colors.accent} />
          ) : (
            <RefreshCw size={16} color={colors.ink} />
          )}
        </Pressable>
      </View>

      {permissionDenied ? (
        <View
          style={{
            padding: 16,
            borderRadius: 12,
            borderWidth: 1,
            borderColor: colors.softBorder,
            gap: 10,
          }}
        >
          <Text style={{ color: colors.ink, fontSize: 14, fontWeight: '600' }}>
            Storage Permission Required
          </Text>
          <Text style={{ color: colors.muted, fontSize: 12 }}>
            Grant audio media permission so Hebigat Radio can discover and play your local FLAC/WAV library bit-perfectly.
          </Text>
          <Pressable
            onPress={() => void requestAndScan()}
            style={{
              alignSelf: 'flex-start',
              paddingHorizontal: 14,
              paddingVertical: 8,
              borderRadius: 8,
              backgroundColor: colors.accent,
            }}
          >
            <Text className="font-mono" style={{ fontSize: 11, color: '#000', fontWeight: '700' }}>
              GRANT ACCESS
            </Text>
          </Pressable>
        </View>
      ) : null}

      {error ? (
        <Text className="font-mono" style={{ fontSize: 11, color: '#ef4444' }}>
          {error}
        </Text>
      ) : null}

      <Text className="font-mono" style={{ fontSize: 10, color: colors.muted, letterSpacing: 0.8 }}>
        {filtered.length} LOCAL {filtered.length === 1 ? 'TRACK' : 'TRACKS'}
      </Text>

      {!loading && !permissionDenied && filtered.length === 0 ? (
        <View style={{ paddingVertical: 28, alignItems: 'center', gap: 8 }}>
          <FolderOpen size={28} color={colors.muted} />
          <Text style={{ color: colors.muted, fontSize: 13 }}>
            No local audio files found on this device.
          </Text>
        </View>
      ) : null}

      <View style={{ gap: 6 }}>
        {filtered.map((item, idx) => {
          const isCurrent = currentTrack?.id === `local:${item.id}`;
          const ext = item.fileName.split('.').pop()?.toUpperCase() || 'AUDIO';
          return (
            <Pressable
              key={item.id}
              onPress={() => void playQueue(playableQueue, idx)}
              style={{
                flexDirection: 'row',
                alignItems: 'center',
                gap: 10,
                paddingHorizontal: 12,
                paddingVertical: 10,
                borderRadius: 10,
                borderWidth: 1,
                borderColor: isCurrent ? colors.accent : colors.softBorder,
                backgroundColor: isCurrent ? `${colors.accent}18` : `${colors.ink}06`,
              }}
            >
              <Disc3 size={18} color={isCurrent ? colors.accent : colors.muted} />
              <View style={{ flex: 1 }}>
                <Text
                  numberOfLines={1}
                  style={{
                    fontSize: 13,
                    fontWeight: isCurrent ? '700' : '500',
                    color: isCurrent ? colors.accent : colors.ink,
                  }}
                >
                  {item.title}
                </Text>
                <Text numberOfLines={1} style={{ fontSize: 11, color: colors.muted, marginTop: 2 }}>
                  {item.artist} • {item.album}
                </Text>
              </View>
              <View style={{ flexDirection: 'row', alignItems: 'center', gap: 8 }}>
                {isTrackLiked(playableQueue[idx]) ? (
                  <Heart size={13} color={colors.accent} fill={colors.accent} />
                ) : null}
                <View style={{ alignItems: 'flex-end' }}>
                  <Text className="font-mono" style={{ fontSize: 9, color: colors.accent }}>
                    {isCurrent && status.state === 'playing' ? 'PLAYING' : ext}
                  </Text>
                  <Text className="font-mono" style={{ fontSize: 10, color: colors.muted }}>
                    {formatDuration(item.durationMs)}
                  </Text>
                </View>
              </View>
            </Pressable>
          );
        })}
      </View>
    </View>
  );
}
