// The needle uses native-driver scrollX to avoid React renders during swipes.

import { memo, useMemo, useState } from 'react';
import { Animated, type LayoutChangeEvent, Pressable, Text, View } from 'react-native';
import { useTheme } from '@/theme/ThemeContext';

export interface BandStop {
  id: string;
  label: string;
  abbr: string;
}

export interface FreqBandProps {
  pages: readonly BandStop[];
  active: number;
  /** Pager contentOffset.x, fed from Animated.event(useNativeDriver). */
  scrollX: Animated.Value;
  /** pagerWidth * (pages - 1): the scroll position of the last page. */
  maxScroll: number;
  onPick: (i: number) => void;
  tvFocusedTabs?: boolean;
}

const TICKS = 41;
// Stops and needle live within the 8%-92% inner band.
const stopPct = (i: number, n: number) => 8 + (i * 84) / (n - 1);

function FreqBand({ pages, active, scrollX, maxScroll, onPick, tvFocusedTabs }: FreqBandProps) {
  const { colors } = useTheme();
  const [bandW, setBandW] = useState(0);

  const onLayout = (e: LayoutChangeEvent) => {
    const w = e.nativeEvent.layout.width;
    if (w > 0 && w !== bandW) setBandW(w);
  };

  const needleX = useMemo(() => {
    if (bandW <= 0) return null;
    return scrollX.interpolate({
      inputRange: [0, Math.max(1, maxScroll)],
      outputRange: [0.08 * bandW, 0.92 * bandW],
      extrapolate: 'clamp',
    });
  }, [scrollX, maxScroll, bandW]);

  return (
    <View
      style={{
        backgroundColor: tvFocusedTabs ? `${colors.accent}14` : 'transparent',
        borderBottomWidth: tvFocusedTabs ? 2 : 1,
        borderBottomColor: tvFocusedTabs ? colors.accent : `${colors.ink}59`,
        paddingHorizontal: 14,
        paddingTop: 9,
        paddingBottom: 7,
        zIndex: 30,
      }}
    >
      <View style={{ position: 'relative', height: 34 }} onLayout={onLayout}>
        <View
          pointerEvents="none"
          style={{ position: 'absolute', top: 0, left: 0, right: 0, height: 13, flexDirection: 'row', justifyContent: 'space-between' }}
        >
          {Array.from({ length: TICKS }).map((_, i) => {
            const major = i % 5 === 0;
            return (
              <View
                key={i}
                style={{
                  width: 1,
                  height: major ? 13 : 7,
                  backgroundColor: major ? colors.muted : colors.softBorder,
                  opacity: major ? 0.55 : 1,
                }}
              />
            );
          })}
        </View>

        {needleX ? (
          <Animated.View
            pointerEvents="none"
            style={{
              position: 'absolute',
              top: -2,
              left: 0,
              marginLeft: -1,
              width: 2,
              height: 17,
              backgroundColor: colors.accent,
              transform: [{ translateX: needleX }],
            }}
          >
            <View
              style={{ position: 'absolute', top: -3, left: -2, width: 6, height: 6, borderRadius: 3, backgroundColor: colors.accent }}
            />
          </Animated.View>
        ) : null}

        {pages.map((p, i) => {
          const on = i === active;
          const highlighted = on && tvFocusedTabs;
          return (
            <Pressable
              key={p.id}
              onPress={() => onPick(i)}
              hitSlop={12}
              accessibilityRole="button"
              accessibilityLabel={p.label}
              accessibilityState={{ selected: on }}
              style={{
                position: 'absolute',
                top: 0,
                left: `${stopPct(i, pages.length)}%`,
                width: 64,
                marginLeft: -32,
                alignItems: 'center',
              }}
            >
              <View
                style={{
                  width: 2,
                  height: on ? 15 : 13,
                  backgroundColor: on ? colors.accent : colors.muted,
                  opacity: on ? 1 : 0.6,
                }}
              />
              <View
                style={
                  highlighted
                    ? {
                        marginTop: 1,
                        paddingHorizontal: 6,
                        paddingVertical: 1,
                        borderRadius: 4,
                        borderWidth: 1.5,
                        borderColor: colors.accent,
                        backgroundColor: `${colors.accent}33`,
                      }
                    : { marginTop: 3 }
                }
              >
                <Text
                  className="font-mono"
                  style={{
                    fontSize: highlighted ? 9 : 8,
                    letterSpacing: 1,
                    fontWeight: '700',
                    color: on ? (highlighted ? colors.accent : colors.ink) : colors.muted,
                  }}
                >
                  {highlighted ? `◀ ${p.abbr} ▶` : p.abbr}
                </Text>
              </View>
            </Pressable>
          );
        })}
      </View>
    </View>
  );
}

export default memo(FreqBand);
