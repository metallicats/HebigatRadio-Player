import * as Haptics from 'expo-haptics';
import { LinearGradient } from 'expo-linear-gradient';
import { Cpu, Disc3, Heart, Pause, Play, SkipBack, SkipForward, Square, Star, Usb } from 'lucide-react-native';
import { useEffect, useState } from 'react';
import { Animated, Easing, Platform, Pressable, Text, View } from 'react-native';
import { useAppActive } from '@/hooks/useAppActive';
import { useBitPerfectPlayer } from '@/hooks/useBitPerfectPlayer';
import CoverArt from '@/player/CoverArt';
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
 * Fallback animated cover frame matching CoverArt's sonar ripples + scanning beam
 * when a track (e.g. SMB or untagged folder) has no embedded/folder cover image.
 */
function AnimatedFallbackCover({ live, size = 148 }: { live: boolean; size?: number }) {
  const { colors } = useTheme();
  const appActive = useAppActive();
  const [scan] = useState(() => new Animated.Value(0));
  const [ripples] = useState(() => Array.from({ length: 3 }, () => new Animated.Value(0)));
  const [spin] = useState(() => new Animated.Value(0));

  useEffect(() => {
    if (!live || !appActive || Platform.isTV) return;
    const s = Animated.loop(
      Animated.timing(scan, { toValue: 1, duration: 5500, easing: Easing.linear, useNativeDriver: true }),
    );
    const rot = Animated.loop(
      Animated.timing(spin, { toValue: 1, duration: 10000, easing: Easing.linear, useNativeDriver: true }),
    );
    const loops = ripples.map((r, i) =>
      Animated.loop(
        Animated.sequence([
          Animated.delay(i * 1000),
          Animated.timing(r, { toValue: 1, duration: 3000, easing: Easing.out(Easing.cubic), useNativeDriver: true }),
        ]),
      ),
    );
    s.start();
    rot.start();
    loops.forEach((l) => l.start());
    return () => {
      s.stop();
      rot.stop();
      scan.setValue(0);
      spin.setValue(0);
      loops.forEach((l) => l.stop());
      ripples.forEach((r) => r.setValue(0));
    };
  }, [live, appActive, scan, spin, ripples]);

  const ringBase = size * 0.6;
  const rotate = spin.interpolate({ inputRange: [0, 1], outputRange: ['0deg', '360deg'] });

  return (
    <View style={{ width: size, height: size, alignItems: 'center', justifyContent: 'center' }}>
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
                opacity: r.interpolate({ inputRange: [0, 1], outputRange: [0.4, 0] }),
                transform: [{ scale: r.interpolate({ inputRange: [0, 1], outputRange: [1, 2.2] }) }],
              }}
            />
          ))
        : null}

      <View
        style={{
          width: size,
          height: size,
          borderWidth: 1,
          borderColor: colors.muted,
          backgroundColor: colors.field,
          overflow: 'hidden',
          alignItems: 'center',
          justifyContent: 'center',
        }}
      >
        <Animated.View style={{ transform: [{ rotate }] }}>
          <Disc3 size={size * 0.42} color={colors.accent} strokeWidth={1.4} />
        </Animated.View>
        {live && !Platform.isTV ? (
          <Animated.View
            pointerEvents="none"
            style={{
              position: 'absolute',
              left: 0,
              right: 0,
              height: size,
              transform: [{ translateY: scan.interpolate({ inputRange: [0, 1], outputRange: [-size, size] }) }],
            }}
          >
            <LinearGradient
              colors={['transparent', `${colors.accent}29`, 'transparent']}
              start={{ x: 0.5, y: 0 }}
              end={{ x: 0.5, y: 1 }}
              style={{ flex: 1 }}
            />
          </Animated.View>
        ) : null}
      </View>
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

  const liked = isTrackLiked(currentTrack);

  const [trackBurst, setTrackBurst] = useState(false);
  useEffect(() => {
    if (!currentTrack?.id) return;
    setTrackBurst(true);
    const t = setTimeout(() => setTrackBurst(false), 3000);
    return () => clearTimeout(t);
  }, [currentTrack?.id]);

  const isPlaying = status.state === 'playing';
  const isPaused = status.state === 'paused';
  const isLoading = status.state === 'loading';
  const isActive = isPlaying || isPaused || isLoading;

  const badgeLabel =
    status.evidenceLevel === 'bit_perfect_usb'
      ? 'BIT-PERFECT USB'
      : status.evidenceLevel === 'direct_pcm'
        ? 'DIRECT PCM'
        : routeInfo.isUsbDac
          ? 'USB DAC READY'
          : 'DIRECT ENGINE';

  const specLine =
    status.sourceSampleRate > 0
      ? `${formatRate(status.sourceSampleRate)} / ${status.bitDepth || 16}-bit • ${status.channels || 2}ch`
      : routeInfo.outputDeviceName;

  const progress =
    status.durationMs > 0 ? Math.max(0, Math.min(1, status.positionMs / status.durationMs)) : 0;

  return (
    <View style={{ gap: 10, marginBottom: 14 }}>
      {/* Flick-style Bit-Perfect Signal Path Status Pill */}
      <Pressable
        onPress={refreshRoute}
        style={{
          flexDirection: 'row',
          alignItems: 'center',
          justifyContent: 'space-between',
          paddingHorizontal: 12,
          paddingVertical: 9,
          borderRadius: 10,
          borderWidth: 1,
          borderColor: status.isBitPerfect || routeInfo.isUsbDac ? colors.accent : colors.softBorder,
          backgroundColor:
            status.isBitPerfect || routeInfo.isUsbDac ? `${colors.accent}18` : `${colors.ink}0A`,
        }}
      >
        <View style={{ flexDirection: 'row', alignItems: 'center', gap: 8, flex: 1 }}>
          {routeInfo.isUsbDac ? (
            <Usb size={15} color={colors.accent} />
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
                color: status.isBitPerfect || routeInfo.isUsbDac ? colors.accent : colors.ink,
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

      {/* Active Track Stage with Live-style Animated Album Cover */}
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
          <View style={{ alignItems: 'center', paddingVertical: 8 }}>
            {currentTrack.artworkUrl ? (
              <CoverArt
                uri={currentTrack.artworkUrl}
                headers={currentTrack.headers}
                live={isPlaying}
                burst={trackBurst}
                size={148}
              />
            ) : (
              <AnimatedFallbackCover live={isPlaying} size={148} />
            )}
          </View>

          <View style={{ flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', gap: 10 }}>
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

            <View style={{ flexDirection: 'row', alignItems: 'center', gap: 6 }}>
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
