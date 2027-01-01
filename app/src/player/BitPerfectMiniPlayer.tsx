import * as Haptics from 'expo-haptics';
import {
  Bluetooth,
  Captions,
  CaptionsOff,
  Cpu,
  Heart,
  Info,
  Pause,
  Play,
  SkipBack,
  SkipForward,
  Square,
  Star,
  Usb,
} from 'lucide-react-native';
import { useEffect, useRef, useState } from 'react';
import {
  ActivityIndicator,
  PermissionsAndroid,
  Platform,
  Pressable,
  ScrollView,
  Text,
  View,
} from 'react-native';
import { useBitPerfectPlayer } from '@/hooks/useBitPerfectPlayer';
import {
  CoverStyleToggle,
  PlayingCassetteCover,
  SpinningCdCover,
  useCoverArtStyle,
} from '@/player/AnimatedMediaCover';
import TrackInfoModal from '@/player/TrackInfoModal';
import {
  fetchTrackLyrics,
  findActiveLyricIndex,
  type TrackLyricsData,
} from '@/remote/syncedLyrics';
import { useTheme } from '@/theme/ThemeContext';
import { setKeepScreenOn } from '../../modules/bitperfect-audio';

function formatMs(ms: number): string {
  if (!Number.isFinite(ms) || ms <= 0) return '0:00';
  const totalSec = Math.floor(ms / 1000);
  const m = Math.floor(totalSec / 60);
  const s = totalSec % 60;
  return `${m}:${s.toString().padStart(2, '0')}`;
}

function formatRate(hz: number): string {
  if (!hz) return '';
  return hz % 1000 === 0 ? `${hz / 1000} kHz` : `${(hz / 1000).toFixed(1)} kHz`;
}

export default function BitPerfectMiniPlayer() {
  const { colors } = useTheme();
  const {
    currentTrack,
    status,
    routeInfo,
    togglePlayPause,
    next,
    prev,
    seekTo,
    stop,
    refreshRoute,
    isTrackLiked,
    toggleLikeTrack,
  } = useBitPerfectPlayer();

  const [coverStyle, setCoverStyle] = useCoverArtStyle();
  const [showLyrics, setShowLyrics] = useState(false);
  const [lyricsLoading, setLyricsLoading] = useState(false);
  const [lyricsData, setLyricsData] = useState<TrackLyricsData | null>(null);
  const [showInfo, setShowInfo] = useState(false);
  const lyricsScrollRef = useRef<ScrollView>(null);

  const liked = isTrackLiked(currentTrack);

  // Keep the screen awake while playing Local/Remote music with synced lyrics on.
  useEffect(() => {
    if (showLyrics && status.state === 'playing') {
      setKeepScreenOn(true);
      return () => {
        if (!Platform.isTV) setKeepScreenOn(false);
      };
    }
  }, [showLyrics, status.state]);

  const handleRefreshRoute = async () => {
    if (Platform.OS === 'android') {
      const apiLevel = typeof Platform.Version === 'number' ? Platform.Version : Number(Platform.Version);
      if (apiLevel >= 31 && routeInfo.isBluetooth && !routeInfo.bluetoothCodec) {
        await PermissionsAndroid.request(PermissionsAndroid.PERMISSIONS.BLUETOOTH_CONNECT, {
          title: 'Bluetooth Codec Detection',
          message: 'Allow Hebigat Radio to read your active Bluetooth codec (aptX Lossless, aptX Adaptive, aptX HD, LDAC).',
          buttonPositive: 'Allow',
          buttonNegative: 'Skip',
        }).catch(() => {});
      }
    }
    refreshRoute();
  };

  useEffect(() => {
    if (Platform.OS === 'android' && routeInfo.isBluetooth && !routeInfo.bluetoothCodec) {
      const apiLevel = typeof Platform.Version === 'number' ? Platform.Version : Number(Platform.Version);
      if (apiLevel >= 31) {
        void PermissionsAndroid.check(PermissionsAndroid.PERMISSIONS.BLUETOOTH_CONNECT).then((granted) => {
          if (granted) refreshRoute();
        });
      }
    }
  }, [routeInfo.isBluetooth, routeInfo.bluetoothCodec, refreshRoute]);

  useEffect(() => {
    if (!showLyrics || !currentTrack) {
      setLyricsData(null);
      return;
    }
    let cancelled = false;
    setLyricsLoading(true);
    setLyricsData(null);
    void fetchTrackLyrics({
      title: currentTrack.title,
      artist: currentTrack.artist,
      album: currentTrack.album,
      durationMs: status.durationMs || currentTrack.durationMs,
    }).then((res) => {
      if (!cancelled) {
        setLyricsData(res);
        setLyricsLoading(false);
      }
    });
    return () => {
      cancelled = true;
    };
  }, [showLyrics, currentTrack?.id, currentTrack?.title, currentTrack?.artist, currentTrack?.album, currentTrack?.durationMs, status.durationMs]);

  const activeLyricIdx =
    lyricsData?.synced ? findActiveLyricIndex(lyricsData.lines, status.positionMs) : -1;

  useEffect(() => {
    if (activeLyricIdx >= 0 && lyricsScrollRef.current) {
      lyricsScrollRef.current.scrollTo({
        y: Math.max(0, activeLyricIdx * 30 - 45),
        animated: true,
      });
    }
  }, [activeLyricIdx]);

  const isPlaying = status.state === 'playing';
  const isPaused = status.state === 'paused';
  const isLoading = status.state === 'loading';
  const isActive = isPlaying || isPaused || isLoading;

  const activeBtCodec = status.bluetoothCodec || routeInfo.bluetoothCodec;

  const badgeLabel =
    status.evidenceLevel === 'bit_perfect_usb'
      ? 'BIT-PERFECT USB'
      : status.evidenceLevel === 'bit_perfect_bt'
        ? activeBtCodec
          ? `BIT-PERFECT BT • ${activeBtCodec}`
          : 'BIT-PERFECT BT'
        : status.evidenceLevel === 'direct_pcm'
          ? 'DIRECT PCM'
          : routeInfo.isUsbDac
            ? 'USB DAC READY'
            : routeInfo.isBluetooth
              ? activeBtCodec
                ? `BT READY • ${activeBtCodec}`
                : 'BT LOSSLESS READY'
              : 'DIRECT ENGINE';

  const specLine =
    status.sourceSampleRate > 0
      ? `${formatRate(status.sourceSampleRate)} / ${status.bitDepth || 16}-bit • ${status.channels || 2}ch${
          status.evidenceLevel === 'bit_perfect_bt' ? ' • NO RESAMPLE' : ''
        }`
      : routeInfo.isBluetooth && !activeBtCodec
        ? `${routeInfo.outputDeviceName} • Tap to detect aptX codec`
        : routeInfo.outputDeviceName;

  const progress =
    status.durationMs > 0 ? Math.max(0, Math.min(1, status.positionMs / status.durationMs)) : 0;

  const routeHighlighted = status.isBitPerfect || routeInfo.isUsbDac || routeInfo.isBluetooth;
  const resolvedArtworkUri = status.artworkUri || currentTrack?.artworkUrl;
  const artworkHeaders = status.artworkUri ? undefined : currentTrack?.headers;
  const resolvedYear = currentTrack?.year || status.year || null;

  return (
    <View style={{ gap: 10, marginBottom: 14 }}>
      {/* Flick-style Bit-Perfect Signal Path Status Pill */}
      <Pressable
        onPress={() => void handleRefreshRoute()}
        style={{
          flexDirection: 'row',
          alignItems: 'center',
          justifyContent: 'space-between',
          paddingHorizontal: 12,
          paddingVertical: 9,
          borderRadius: 10,
          borderWidth: 1,
          borderColor: routeHighlighted ? colors.accent : colors.softBorder,
          backgroundColor: routeHighlighted ? `${colors.accent}18` : `${colors.ink}0A`,
        }}
      >
        <View style={{ flexDirection: 'row', alignItems: 'center', gap: 8, flex: 1 }}>
          {routeInfo.isUsbDac ? (
            <Usb size={15} color={colors.accent} />
          ) : routeInfo.isBluetooth ? (
            <Bluetooth size={15} color={colors.accent} />
          ) : (
            <Cpu size={15} color={colors.muted} />
          )}
          <View style={{ flex: 1 }}>
            <Text
              className="font-mono"
              numberOfLines={1}
              style={{
                fontSize: 10,
                letterSpacing: 0.8,
                color: routeHighlighted ? colors.accent : colors.ink,
              }}
            >
              {badgeLabel} • {routeInfo.outputDeviceName}
            </Text>
            <Text
              className="font-mono"
              numberOfLines={1}
              style={{ fontSize: 10, color: colors.muted, marginTop: 2 }}
            >
              {specLine}
            </Text>
          </View>
        </View>
      </Pressable>

      {/* Active Track Stage with Switchable Spinning CD / Playing Cassette */}
      {currentTrack && (isActive || status.state === 'error') ? (
        <View
          style={{
            padding: 14,
            borderRadius: 12,
            borderWidth: 1,
            borderColor: colors.softBorder,
            backgroundColor: `${colors.ink}0D`,
            gap: 12,
          }}
        >
          {/* CD / Cassette Switcher + File Info */}
          <View style={{ flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' }}>
            <CoverStyleToggle value={coverStyle} onChange={setCoverStyle} />

            <Pressable
              onPress={() => setShowInfo(true)}
              hitSlop={8}
              style={{
                flexDirection: 'row',
                alignItems: 'center',
                gap: 4,
                paddingHorizontal: 8,
                paddingVertical: 4,
                borderRadius: 8,
                backgroundColor: `${colors.ink}10`,
              }}
            >
              <Info size={12} color={colors.muted} />
              <Text className="font-mono" style={{ fontSize: 9, color: colors.muted }}>
                FILE INFO
              </Text>
            </Pressable>
          </View>

          <View style={{ alignItems: 'center', paddingVertical: 8 }}>
            {coverStyle === 'cassette' ? (
              <PlayingCassetteCover
                uri={resolvedArtworkUri}
                headers={artworkHeaders}
                title={currentTrack.title}
                live={isPlaying}
              />
            ) : (
              <SpinningCdCover
                uri={resolvedArtworkUri}
                headers={artworkHeaders}
                live={isPlaying}
                size={160}
              />
            )}
          </View>

          <View style={{ flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', gap: 8 }}>
            <View style={{ flex: 1 }}>
              <View style={{ flexDirection: 'row', alignItems: 'center', gap: 6 }}>
                <Text
                  className="font-mono"
                  style={{ fontSize: 9, letterSpacing: 1, color: colors.accent }}
                >
                  {currentTrack.source.toUpperCase()} {isLoading ? '• LOADING...' : ''}
                </Text>
                {currentTrack.userRating && currentTrack.userRating > 0 ? (
                  <View style={{ flexDirection: 'row', alignItems: 'center', gap: 2 }}>
                    <Star size={10} color={colors.accent} fill={colors.accent} />
                    <Text className="font-mono" style={{ fontSize: 9, color: colors.accent }}>
                      {currentTrack.userRating}
                    </Text>
                  </View>
                ) : null}
              </View>
              <Text
                numberOfLines={1}
                style={{ fontSize: 15, fontWeight: '700', color: colors.ink, marginTop: 2 }}
              >
                {currentTrack.title}
              </Text>
              <Text numberOfLines={1} style={{ fontSize: 12, color: colors.muted }}>
                {currentTrack.artist}
                {currentTrack.album ? ` · ${currentTrack.album}` : ''}
                {resolvedYear ? ` · ${resolvedYear}` : ''}
              </Text>
            </View>

            <View style={{ flexDirection: 'row', alignItems: 'center', gap: 5 }}>
              <Pressable
                onPress={() => {
                  Haptics.selectionAsync().catch(() => {});
                  setShowLyrics((v) => !v);
                }}
                hitSlop={8}
                accessibilityRole="button"
                accessibilityLabel={showLyrics ? 'Hide synced lyrics' : 'Show synced lyrics'}
                style={{
                  padding: 6,
                  borderRadius: 8,
                  backgroundColor: showLyrics ? `${colors.accent}24` : `${colors.ink}12`,
                }}
              >
                {showLyrics ? (
                  <Captions size={16} color={colors.accent} />
                ) : (
                  <CaptionsOff size={16} color={colors.muted} />
                )}
              </Pressable>
              <Pressable
                onPress={() => {
                  Haptics.selectionAsync().catch(() => {});
                  void toggleLikeTrack(currentTrack);
                }}
                hitSlop={8}
                accessibilityRole="button"
                accessibilityLabel={liked ? 'Unlike track' : 'Like track'}
                style={{ padding: 6, borderRadius: 8, backgroundColor: `${colors.ink}12` }}
              >
                <Heart
                  size={16}
                  color={liked ? colors.accent : colors.muted}
                  fill={liked ? colors.accent : 'none'}
                />
              </Pressable>
              <Pressable
                onPress={prev}
                hitSlop={8}
                style={{ padding: 6, borderRadius: 8, backgroundColor: `${colors.ink}12` }}
              >
                <SkipBack size={16} color={colors.ink} />
              </Pressable>
              <Pressable
                onPress={togglePlayPause}
                hitSlop={8}
                style={{ padding: 8, borderRadius: 20, backgroundColor: colors.accent }}
              >
                {isPlaying ? (
                  <Pause size={16} color="#000" />
                ) : (
                  <Play size={16} color="#000" />
                )}
              </Pressable>
              <Pressable
                onPress={next}
                hitSlop={8}
                style={{ padding: 6, borderRadius: 8, backgroundColor: `${colors.ink}12` }}
              >
                <SkipForward size={16} color={colors.ink} />
              </Pressable>
              <Pressable
                onPress={stop}
                hitSlop={8}
                style={{ padding: 6, borderRadius: 8, backgroundColor: `${colors.ink}12` }}
              >
                <Square size={14} color={colors.muted} />
              </Pressable>
            </View>
          </View>

          {/* Seek Bar */}
          {status.durationMs > 0 ? (
            <View style={{ gap: 4 }}>
              <Pressable
                onPress={(e) => {
                  const x = e.nativeEvent.locationX;
                  const ratio = Math.max(0, Math.min(1, x / 280));
                  seekTo(Math.floor(ratio * status.durationMs));
                }}
                style={{
                  height: 6,
                  borderRadius: 3,
                  backgroundColor: colors.softBorder,
                  overflow: 'hidden',
                }}
              >
                <View
                  style={{
                    width: `${Math.round(progress * 100)}%`,
                    height: '100%',
                    backgroundColor: colors.accent,
                  }}
                />
              </Pressable>
              <View style={{ flexDirection: 'row', justifyContent: 'space-between' }}>
                <Text className="font-mono" style={{ fontSize: 10, color: colors.muted }}>
                  {formatMs(status.positionMs)}
                </Text>
                <Text className="font-mono" style={{ fontSize: 10, color: colors.muted }}>
                  {formatMs(status.durationMs)}
                </Text>
              </View>
            </View>
          ) : null}

          {/* Toggleable Synced Lyrics Panel */}
          {showLyrics ? (
            <View
              style={{
                borderTopWidth: 1,
                borderTopColor: colors.softBorder,
                paddingTop: 10,
                gap: 6,
              }}
            >
              <Text className="font-mono" style={{ fontSize: 9, letterSpacing: 1, color: colors.muted }}>
                {lyricsData?.synced ? 'SYNCED LYRICS' : 'LYRICS'}
              </Text>
              {lyricsLoading ? (
                <View style={{ paddingVertical: 14, alignItems: 'center' }}>
                  <ActivityIndicator size="small" color={colors.accent} />
                </View>
              ) : lyricsData && lyricsData.lines.length > 0 ? (
                <ScrollView
                  ref={lyricsScrollRef}
                  nestedScrollEnabled
                  style={{ maxHeight: 150 }}
                  contentContainerStyle={{ gap: 6, paddingVertical: 4 }}
                >
                  {lyricsData.lines.map((line, i) => {
                    const isCurrentLine = lyricsData.synced && i === activeLyricIdx;
                    return (
                      <Pressable
                        key={`${i}-${line.timeMs ?? 'p'}`}
                        onPress={() => {
                          if (line.timeMs !== null) seekTo(line.timeMs);
                        }}
                      >
                        <Text
                          style={{
                            fontSize: isCurrentLine ? 14 : 12,
                            fontWeight: isCurrentLine ? '700' : '400',
                            color: isCurrentLine ? colors.accent : colors.muted,
                            opacity: !lyricsData.synced || isCurrentLine ? 1 : 0.65,
                            lineHeight: 22,
                          }}
                        >
                          {line.text}
                        </Text>
                      </Pressable>
                    );
                  })}
                </ScrollView>
              ) : (
                <Text style={{ fontSize: 12, color: colors.muted, paddingVertical: 6 }}>
                  No synced lyrics found for this track.
                </Text>
              )}
            </View>
          ) : null}

          {status.error ? (
            <Text className="font-mono" style={{ fontSize: 11, color: '#ef4444' }}>
              {status.error}
            </Text>
          ) : null}
        </View>
      ) : null}

      <TrackInfoModal
        track={showInfo ? currentTrack : null}
        liveSpecs={{
          sampleRate: status.sourceSampleRate,
          bitDepth: status.bitDepth,
          channels: status.channels,
          mimeType: status.mimeType,
        }}
        onClose={() => setShowInfo(false)}
      />
    </View>
  );
}
