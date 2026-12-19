import * as Haptics from 'expo-haptics';
import { Image } from 'expo-image';
import { LinearGradient } from 'expo-linear-gradient';
import {
  Bluetooth,
  Captions,
  CaptionsOff,
  Cpu,
  Disc3,
  Heart,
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
  Animated,
  Easing,
  PermissionsAndroid,
  Platform,
  Pressable,
  ScrollView,
  Text,
  View,
} from 'react-native';
import { useAppActive } from '@/hooks/useAppActive';
import { useBitPerfectPlayer } from '@/hooks/useBitPerfectPlayer';
import {
  fetchTrackLyrics,
  findActiveLyricIndex,
  type TrackLyricsData,
} from '@/remote/syncedLyrics';
import { useTheme } from '@/theme/ThemeContext';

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

/**
 * Spinning CD album cover with realistic polycarbonate outer rim, subtle metallic
 * sheen, inner clamping ring, center spindle hole, and live sonar ripples.
 */
function SpinningCdCover({
  uri,
  headers,
  live,
  size = 160,
}: {
  uri?: string;
  headers?: Record<string, string>;
  live: boolean;
  size?: number;
}) {
  const { colors } = useTheme();
  const appActive = useAppActive();
  const spinAnim = useRef(new Animated.Value(0)).current;
  const [ripples] = useState(() => Array.from({ length: 3 }, () => new Animated.Value(0)));

  useEffect(() => {
    if (!live || !appActive || Platform.isTV) return;
    spinAnim.setValue(0);
    const spinLoop = Animated.loop(
      Animated.timing(spinAnim, {
        toValue: 1,
        duration: 8500,
        easing: Easing.linear,
        useNativeDriver: true,
      }),
    );
    const rippleLoops = ripples.map((r, i) =>
      Animated.loop(
        Animated.sequence([
          Animated.delay(i * 1000),
          Animated.timing(r, {
            toValue: 1,
            duration: 3000,
            easing: Easing.out(Easing.cubic),
            useNativeDriver: true,
          }),
        ]),
      ),
    );
    spinLoop.start();
    rippleLoops.forEach((l) => l.start());
    return () => {
      spinLoop.stop();
      rippleLoops.forEach((l) => l.stop());
      ripples.forEach((r) => r.setValue(0));
    };
  }, [live, appActive, spinAnim, ripples]);

  const rotate = spinAnim.interpolate({
    inputRange: [0, 1],
    outputRange: ['0deg', '360deg'],
  });
  const ringBase = size * 0.68;
  const hubOuter = Math.round(size * 0.28);
  const hubInner = Math.round(size * 0.13);

  return (
    <View style={{ width: size, height: size, alignItems: 'center', justifyContent: 'center' }}>
      {/* Live sonar ripples behind the spinning CD */}
      {live && !Platform.isTV
        ? ripples.map((r, i) => (
            <Animated.View
              key={i}
              pointerEvents="none"
              style={{
                position: 'absolute',
                left: (size - ringBase) / 2,
                top: (size - ringBase) / 2,
                width: ringBase,
                height: ringBase,
                borderRadius: ringBase / 2,
                borderWidth: 1,
                borderColor: colors.accent,
                opacity: r.interpolate({ inputRange: [0, 1], outputRange: [0.38, 0] }),
                transform: [{ scale: r.interpolate({ inputRange: [0, 1], outputRange: [1, 1.95] }) }],
              }}
            />
          ))
        : null}

      {/* Rotating CD disc */}
      <Animated.View
        style={{
          width: size,
          height: size,
          borderRadius: size / 2,
          overflow: 'hidden',
          borderWidth: 2,
          borderColor: 'rgba(255,255,255,0.22)',
          backgroundColor: colors.field,
          alignItems: 'center',
          justifyContent: 'center',
          transform: [{ rotate }],
        }}
      >
        {uri ? (
          <Image
            source={{ uri, headers }}
            style={{ width: '100%', height: '100%' }}
            contentFit="cover"
            transition={250}
          />
        ) : (
          <LinearGradient
            colors={['#2b2d36', '#16181f', '#353846', '#14161c']}
            start={{ x: 0, y: 0 }}
            end={{ x: 1, y: 1 }}
            style={{
              width: '100%',
              height: '100%',
              alignItems: 'center',
              justifyContent: 'center',
            }}
          >
            <Disc3 size={size * 0.56} color={`${colors.accent}66`} strokeWidth={1.1} />
          </LinearGradient>
        )}

        {/* Subtle iridescent CD sheen overlay */}
        <LinearGradient
          pointerEvents="none"
          colors={['rgba(255,255,255,0.18)', 'transparent', 'rgba(255,255,255,0.10)', 'transparent']}
          start={{ x: 0, y: 0 }}
          end={{ x: 1, y: 1 }}
          style={{ position: 'absolute', inset: 0 }}
        />

        {/* Grooved inner border */}
        <View
          pointerEvents="none"
          style={{
            position: 'absolute',
            width: size - 10,
            height: size - 10,
            borderRadius: (size - 10) / 2,
            borderWidth: 1,
            borderColor: 'rgba(255,255,255,0.12)',
          }}
        />

        {/* Frosted polycarbonate CD clamping ring */}
        <View
          pointerEvents="none"
          style={{
            position: 'absolute',
            width: hubOuter,
            height: hubOuter,
            borderRadius: hubOuter / 2,
            backgroundColor: 'rgba(220,225,235,0.26)',
            borderWidth: 1.5,
            borderColor: 'rgba(255,255,255,0.45)',
            alignItems: 'center',
            justifyContent: 'center',
          }}
        >
          {/* Center CD spindle hole */}
          <View
            style={{
              width: hubInner,
              height: hubInner,
              borderRadius: hubInner / 2,
              backgroundColor: colors.bg,
              borderWidth: 1.5,
              borderColor: 'rgba(255,255,255,0.35)',
            }}
          />
        </View>
      </Animated.View>
    </View>
  );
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

  const [showLyrics, setShowLyrics] = useState(false);
  const [lyricsLoading, setLyricsLoading] = useState(false);
  const [lyricsData, setLyricsData] = useState<TrackLyricsData | null>(null);
  const lyricsScrollRef = useRef<ScrollView>(null);

  const liked = isTrackLiked(currentTrack);

  // Request BLUETOOTH_CONNECT on Android 12+ when Bluetooth audio is detected so we can
  // display the active aptX codec (aptX Classic / LL / HD / Adaptive / Lossless).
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

  // Automatically request Bluetooth codec info once when a BT output is active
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

  // Fetch synced lyrics from LRCLIB whenever lyrics are toggled on or track changes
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

  // Prefer embedded artwork extracted natively from the playing file, falling back to
  // Navidrome/WebDAV/MediaStore artwork URL.
  const resolvedArtworkUri = status.artworkUri || currentTrack?.artworkUrl;
  const artworkHeaders = status.artworkUri ? undefined : currentTrack?.headers;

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

      {/* Active Track Stage with Spinning CD Album Cover */}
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
          <View style={{ alignItems: 'center', paddingVertical: 10 }}>
            <SpinningCdCover
              uri={resolvedArtworkUri}
              headers={artworkHeaders}
              live={isPlaying}
              size={160}
            />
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
    </View>
  );
}
