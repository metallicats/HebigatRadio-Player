import { Cpu, Pause, Play, SkipBack, SkipForward, Square, Usb } from 'lucide-react-native';
import { Pressable, Text, View } from 'react-native';
import { useBitPerfectPlayer } from '@/hooks/useBitPerfectPlayer';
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
  } = useBitPerfectPlayer();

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

      {/* Active Track Transport */}
      {currentTrack && (isActive || status.state === 'error') ? (
        <View
          style={{
            padding: 12,
            borderRadius: 12,
            borderWidth: 1,
            borderColor: colors.softBorder,
            backgroundColor: `${colors.ink}0D`,
            gap: 10,
          }}
        >
          <View style={{ flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', gap: 10 }}>
            <View style={{ flex: 1 }}>
              <Text
                className="font-mono"
                style={{ fontSize: 9, letterSpacing: 1, color: colors.accent }}
              >
                {currentTrack.source.toUpperCase()} {isLoading ? '• LOADING...' : ''}
              </Text>
              <Text
                numberOfLines={1}
                style={{ fontSize: 14, fontWeight: '600', color: colors.ink, marginTop: 2 }}
              >
                {currentTrack.title}
              </Text>
              <Text numberOfLines={1} style={{ fontSize: 12, color: colors.muted }}>
                {currentTrack.artist}
              </Text>
            </View>

            <View style={{ flexDirection: 'row', alignItems: 'center', gap: 6 }}>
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
                  // Approximate seek using layout width via 280px fallback if needed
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
