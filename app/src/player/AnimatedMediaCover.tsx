import * as Haptics from 'expo-haptics';
import { Image } from 'expo-image';
import { LinearGradient } from 'expo-linear-gradient';
import { Disc3 } from 'lucide-react-native';
import { memo, useCallback, useEffect, useRef, useState } from 'react';
import { Animated, Easing, Platform, Pressable, Text, View } from 'react-native';
import { useAppActive } from '@/hooks/useAppActive';
import { loadCoverArtStyle, saveCoverArtStyle } from '@/remote/persistentSettings';
import type { CoverArtStyle } from '@/remote/types';
import { useTheme } from '@/theme/ThemeContext';

let cachedCoverStyle: CoverArtStyle = 'cd';
let coverStyleLoaded = false;
const styleListeners = new Set<(style: CoverArtStyle) => void>();

/**
 * Shared CD / Cassette cover style preference synchronized across Live, Local,
 * and Remote tabs and persisted across restarts/reinstalls.
 */
export function useCoverArtStyle(): [CoverArtStyle, (next: CoverArtStyle) => void] {
  const [style, setStyleState] = useState<CoverArtStyle>(cachedCoverStyle);

  useEffect(() => {
    const listener = (next: CoverArtStyle) => setStyleState(next);
    styleListeners.add(listener);
    if (!coverStyleLoaded) {
      coverStyleLoaded = true;
      void loadCoverArtStyle().then((loaded) => {
        cachedCoverStyle = loaded;
        styleListeners.forEach((fn) => fn(loaded));
      });
    }
    return () => {
      styleListeners.delete(listener);
    };
  }, []);

  const setStyle = useCallback((next: CoverArtStyle) => {
    Haptics.selectionAsync().catch(() => {});
    cachedCoverStyle = next;
    styleListeners.forEach((fn) => fn(next));
    void saveCoverArtStyle(next);
  }, []);

  return [style, setStyle];
}

export function toggleCoverArtStyle(): void {
  const next: CoverArtStyle = cachedCoverStyle === 'cd' ? 'cassette' : 'cd';
  Haptics.selectionAsync().catch(() => {});
  cachedCoverStyle = next;
  styleListeners.forEach((fn) => fn(next));
  void saveCoverArtStyle(next);
}

export function CoverStyleToggle({
  value,
  onChange,
  tvFocused = false,
}: {
  value: CoverArtStyle;
  onChange: (next: CoverArtStyle) => void;
  tvFocused?: boolean;
}) {
  const { colors } = useTheme();
  return (
    <View
      style={{
        flexDirection: 'row',
        alignSelf: 'flex-start',
        borderRadius: 8,
        borderWidth: tvFocused ? 2 : 1,
        borderColor: tvFocused ? colors.accent : colors.softBorder,
        backgroundColor: tvFocused ? `${colors.accent}20` : 'transparent',
        overflow: 'hidden',
      }}
    >
      {(['cd', 'cassette'] as const).map((styleOpt) => {
        const active = value === styleOpt;
        return (
          <Pressable
            key={styleOpt}
            onPress={() => onChange(styleOpt)}
            hitSlop={6}
            style={{
              paddingHorizontal: 10,
              paddingVertical: 4,
              backgroundColor: active ? `${colors.accent}28` : 'transparent',
            }}
          >
            <Text
              className="font-mono"
              style={{
                fontSize: 9,
                letterSpacing: 0.8,
                color: active ? colors.accent : colors.muted,
                fontWeight: active ? '700' : '400',
              }}
            >
              {styleOpt === 'cd' ? 'CD' : 'CASSETTE'}
            </Text>
          </Pressable>
        );
      })}
      {tvFocused ? (
        <View style={{ paddingHorizontal: 6, justifyContent: 'center', backgroundColor: `${colors.accent}33` }}>
          <Text className="font-mono" style={{ fontSize: 8, color: colors.accent, fontWeight: '700' }}>
            OK
          </Text>
        </View>
      ) : null}
    </View>
  );
}

/**
 * Spinning CD album cover with polycarbonate outer rim, subtle sheen,
 * inner clamping ring, center spindle hole, and live sonar ripples.
 */
export const SpinningCdCover = memo(function SpinningCdCover({
  uri,
  headers,
  live,
  size = 160,
  onPress,
}: {
  uri?: string | null;
  headers?: Record<string, string>;
  live: boolean;
  size?: number;
  onPress?: () => void;
}) {
  const { colors } = useTheme();
  const appActive = useAppActive();
  const spinAnim = useRef(new Animated.Value(0)).current;
  const [ripples] = useState(() => Array.from({ length: 3 }, () => new Animated.Value(0)));

  useEffect(() => {
    if (!live || !appActive) return;
    spinAnim.setValue(0);
    const spinLoop = Animated.loop(
      Animated.timing(spinAnim, {
        toValue: 1,
        duration: 8500,
        easing: Easing.linear,
        useNativeDriver: true,
      }),
    );
    spinLoop.start();
    const rippleLoops = !Platform.isTV
      ? ripples.map((r, i) =>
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
        )
      : [];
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
  const hubOuter = Math.max(16, Math.round(size * 0.28));
  const hubInner = Math.max(8, Math.round(size * 0.13));

  const body = (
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
                opacity: r.interpolate({ inputRange: [0, 1], outputRange: [0.38, 0] }),
                transform: [{ scale: r.interpolate({ inputRange: [0, 1], outputRange: [1, 1.95] }) }],
              }}
            />
          ))
        : null}

      <Animated.View
        style={{
          width: size,
          height: size,
          borderRadius: size / 2,
          overflow: 'hidden',
          borderWidth: size >= 90 ? 2 : 1.5,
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
            style={{ width: '100%', height: '100%', alignItems: 'center', justifyContent: 'center' }}
          >
            <Disc3 size={size * 0.56} color={`${colors.accent}66`} strokeWidth={1.1} />
          </LinearGradient>
        )}

        <LinearGradient
          pointerEvents="none"
          colors={['rgba(255,255,255,0.18)', 'transparent', 'rgba(255,255,255,0.10)', 'transparent']}
          start={{ x: 0, y: 0 }}
          end={{ x: 1, y: 1 }}
          style={{ position: 'absolute', inset: 0 }}
        />

        {size >= 90 ? (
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
        ) : null}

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

  if (onPress) {
    return (
      <Pressable onPress={onPress} accessibilityRole="button" accessibilityLabel="Open timeline">
        {body}
      </Pressable>
    );
  }
  return body;
});

/**
 * Top-level rotating cassette tape reel so parent re-renders (e.g. 1-second
 * elapsed clock ticks in Live radio) never unmount/reset the native animation.
 */
const CassetteReel = memo(function CassetteReel({
  rotate,
  size,
  hubBg,
}: {
  rotate: Animated.AnimatedInterpolation<string>;
  size: number;
  hubBg: string;
}) {
  const spokeW = Math.round(size * 0.7);
  const spokeH = size >= 28 ? 3 : 2;
  const centerHole = Math.round(size * 0.36);

  return (
    <Animated.View
      style={{
        width: size,
        height: size,
        borderRadius: size / 2,
        borderWidth: size >= 28 ? 2 : 1.5,
        borderColor: 'rgba(255,255,255,0.75)',
        backgroundColor: '#181a20',
        alignItems: 'center',
        justifyContent: 'center',
        transform: [{ rotate }],
      }}
    >
      {[0, 60, 120].map((deg) => (
        <View
          key={deg}
          style={{
            position: 'absolute',
            width: spokeW,
            height: spokeH,
            backgroundColor: 'rgba(255,255,255,0.68)',
            transform: [{ rotate: `${deg}deg` }],
          }}
        />
      ))}
      <View
        style={{
          width: centerHole,
          height: centerHole,
          borderRadius: centerHole / 2,
          backgroundColor: hubBg,
          borderWidth: 1,
          borderColor: 'rgba(255,255,255,0.5)',
        }}
      />
    </Animated.View>
  );
});

/**
 * Animated playing cassette tape with solid top header strip, fitted rectangular
 * album cover label, two rotating tape reels, corner screws, and head housing.
 */
export const PlayingCassetteCover = memo(function PlayingCassetteCover({
  uri,
  headers,
  title,
  sideLabel = 'SIDE A • LOSSLESS',
  live,
  width = 244,
  height = 154,
  compact = false,
  onPress,
}: {
  uri?: string | null;
  headers?: Record<string, string>;
  title?: string;
  sideLabel?: string;
  live: boolean;
  width?: number;
  height?: number;
  compact?: boolean;
  onPress?: () => void;
}) {
  const { colors } = useTheme();
  const appActive = useAppActive();
  const reelAnim = useRef(new Animated.Value(0)).current;

  useEffect(() => {
    if (!live || !appActive) return;
    reelAnim.setValue(0);
    const loop = Animated.loop(
      Animated.timing(reelAnim, {
        toValue: 1,
        duration: 3200,
        easing: Easing.linear,
        useNativeDriver: true,
      }),
    );
    loop.start();
    return () => {
      loop.stop();
    };
  }, [live, appActive, reelAnim]);

  const rotate = reelAnim.interpolate({
    inputRange: [0, 1],
    outputRange: ['0deg', '360deg'],
  });

  const reelSize = compact ? 22 : 34;
  const windowH = compact ? 30 : 46;
  const shellPad = compact ? 6 : 10;
  const headW = Math.round(width * 0.6);
  const headH = compact ? 10 : 18;

  const body = (
    <View
      style={{
        width,
        height,
        borderRadius: compact ? 8 : 12,
        backgroundColor: '#1b1d24',
        borderWidth: 1.5,
        borderColor: live ? colors.accent : 'rgba(255,255,255,0.22)',
        padding: shellPad,
        justifyContent: 'space-between',
        overflow: 'hidden',
      }}
    >
      {[
        { top: compact ? 3 : 5, left: compact ? 4 : 6 },
        { top: compact ? 3 : 5, right: compact ? 4 : 6 },
        { bottom: compact ? 3 : 5, left: compact ? 4 : 6 },
        { bottom: compact ? 3 : 5, right: compact ? 4 : 6 },
      ].map((pos, idx) => (
        <View
          key={idx}
          pointerEvents="none"
          style={{
            position: 'absolute',
            width: compact ? 3.5 : 5,
            height: compact ? 3.5 : 5,
            borderRadius: 2.5,
            backgroundColor: 'rgba(255,255,255,0.25)',
            ...pos,
          }}
        />
      ))}

      <View
        style={{
          flex: 1,
          borderRadius: compact ? 5 : 7,
          overflow: 'hidden',
          borderWidth: 1,
          borderColor: 'rgba(255,255,255,0.20)',
          backgroundColor: '#12141a',
        }}
      >
        {!compact ? (
          <View
            style={{
              flexDirection: 'row',
              alignItems: 'center',
              justifyContent: 'space-between',
              paddingHorizontal: 8,
              paddingVertical: 5,
              backgroundColor: '#101218',
              borderBottomWidth: 1,
              borderBottomColor: 'rgba(255,255,255,0.16)',
            }}
          >
            <Text className="font-mono" style={{ fontSize: 8, color: colors.accent, letterSpacing: 1 }}>
              {sideLabel}
            </Text>
            <Text
              className="font-mono"
              numberOfLines={1}
              style={{ fontSize: 8, color: 'rgba(255,255,255,0.9)', maxWidth: 112 }}
            >
              {title || 'HEBIGAT'}
            </Text>
          </View>
        ) : null}

        <View
          style={{
            flex: 1,
            overflow: 'hidden',
            alignItems: 'center',
            justifyContent: 'center',
            backgroundColor: colors.field,
          }}
        >
          {uri ? (
            <Image
              source={{ uri, headers }}
              style={{ position: 'absolute', top: 0, left: 0, right: 0, bottom: 0 }}
              contentFit="cover"
              transition={250}
            />
          ) : (
            <LinearGradient
              colors={['#2a2d38', '#15171d', '#313545']}
              start={{ x: 0, y: 0 }}
              end={{ x: 1, y: 1 }}
              style={{ position: 'absolute', top: 0, left: 0, right: 0, bottom: 0 }}
            />
          )}

          <View
            pointerEvents="none"
            style={{
              position: 'absolute',
              top: 0,
              left: 0,
              right: 0,
              bottom: 0,
              backgroundColor: 'rgba(8,10,14,0.22)',
            }}
          />

          <View
            style={{
              width: compact ? '88%' : '84%',
              height: windowH,
              borderRadius: windowH / 2,
              backgroundColor: 'rgba(10,12,16,0.82)',
              borderWidth: 1.5,
              borderColor: 'rgba(255,255,255,0.34)',
              flexDirection: 'row',
              alignItems: 'center',
              justifyContent: 'space-between',
              paddingHorizontal: compact ? 5 : 8,
            }}
          >
            <CassetteReel rotate={rotate} size={reelSize} hubBg={colors.bg} />
            <View
              style={{
                flex: 1,
                height: compact ? 11 : 16,
                marginHorizontal: compact ? 4 : 7,
                borderRadius: 3,
                backgroundColor: 'rgba(30,22,18,0.9)',
                borderWidth: 1,
                borderColor: 'rgba(255,255,255,0.18)',
                justifyContent: 'center',
                alignItems: 'center',
              }}
            >
              {!compact ? (
                <Text className="font-mono" style={{ fontSize: 7, color: live ? colors.accent : 'rgba(255,255,255,0.65)' }}>
                  {live ? '▶ TAPE' : '❚❚ PAUSED'}
                </Text>
              ) : null}
            </View>
            <CassetteReel rotate={rotate} size={reelSize} hubBg={colors.bg} />
          </View>
        </View>
      </View>

      <View
        style={{
          marginTop: compact ? 4 : 6,
          alignSelf: 'center',
          width: headW,
          height: headH,
          borderTopLeftRadius: compact ? 4 : 6,
          borderTopRightRadius: compact ? 4 : 6,
          backgroundColor: '#121419',
          borderWidth: 1,
          borderColor: 'rgba(255,255,255,0.16)',
          flexDirection: 'row',
          alignItems: 'center',
          justifyContent: 'space-evenly',
        }}
      >
        <View style={{ width: compact ? 4 : 6, height: compact ? 4 : 6, borderRadius: 3, backgroundColor: 'rgba(255,255,255,0.22)' }} />
        <View style={{ width: compact ? 7 : 10, height: compact ? 3 : 5, borderRadius: 1, backgroundColor: 'rgba(255,255,255,0.18)' }} />
        <View style={{ width: compact ? 7 : 10, height: compact ? 3 : 5, borderRadius: 1, backgroundColor: 'rgba(255,255,255,0.18)' }} />
        <View style={{ width: compact ? 4 : 6, height: compact ? 4 : 6, borderRadius: 3, backgroundColor: 'rgba(255,255,255,0.22)' }} />
      </View>
    </View>
  );

  if (onPress) {
    return (
      <Pressable onPress={onPress} accessibilityRole="button" accessibilityLabel="Open timeline">
        {body}
      </Pressable>
    );
  }
  return body;
});
