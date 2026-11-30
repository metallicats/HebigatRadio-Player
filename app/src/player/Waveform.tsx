// The spectrum is simulated; native playback has no Web Audio stream tap.
// Batched into two Skia Paths (played + unplayed) instead of 120 React <Rect>
// nodes so TV sticks and phones render at a smooth, zero-jank frame rate.

import { Canvas, Path, Skia } from '@shopify/react-native-skia';
import { memo, useMemo, useState } from 'react';
import { Platform, View, type LayoutChangeEvent } from 'react-native';
import { useSpectrum } from '@/hooks/useSpectrum';
import { useTheme } from '@/theme/ThemeContext';

const BARS = Platform.isTV ? 64 : 96;
const TICK_MS = Platform.isTV ? 66 : 50;
const HEIGHT = 60;
const GAP = 1.5; // px between bars — the web's `gap-px`

export interface WaveformProps {
  tunedIn: boolean;
  progress: number;
  /** Whether the LIVE page is on screen — gates the spectrum simulation. */
  visible?: boolean;
}

export default memo(function Waveform({ tunedIn, progress, visible = true }: WaveformProps) {
  const { colors } = useTheme();
  const [width, setWidth] = useState(0);
  const spectrum = useSpectrum(BARS, tunedIn, TICK_MS, visible);

  const onLayout = (e: LayoutChangeEvent) => setWidth(e.nativeEvent.layout.width);

  const geom = useMemo(() => {
    if (width <= 0) return null;
    const slot = width / BARS;
    const barW = Math.max(1, slot - GAP);
    const xs = new Float32Array(BARS);
    for (let i = 0; i < BARS; i++) xs[i] = i * slot + (slot - barW) / 2;
    return { barW, xs };
  }, [width]);

  const accent = colors.accent;
  const ink = colors.ink;
  const cut = progress * BARS; // bars with i < cut have already played

  const paths = useMemo(() => {
    if (!geom) return null;
    const played = Skia.Path.Make();
    const unplayed = Skia.Path.Make();
    const { barW, xs } = geom;
    for (let i = 0; i < BARS; i++) {
      const v = spectrum[i] ?? 0.06;
      // Fast approximation of v^0.7: sqrt(v) blended with v
      const v07 = 0.65 * Math.sqrt(v) + 0.35 * v;
      const h = (0.06 + v07 * 0.94) * HEIGHT;
      const rect = Skia.XYWHRect(xs[i], (HEIGHT - h) / 2, barW, h);
      if (i < cut) {
        played.addRect(rect);
      } else {
        unplayed.addRect(rect);
      }
    }
    return { played, unplayed };
  }, [geom, spectrum, cut]);

  return (
    <View
      pointerEvents="none"
      onLayout={onLayout}
      style={{ marginHorizontal: 16, marginBottom: 10, height: HEIGHT, opacity: 0.45 }}
    >
      {paths ? (
        <Canvas style={{ flex: 1 }}>
          <Path path={paths.played} color={accent} />
          <Path path={paths.unplayed} color={ink} />
        </Canvas>
      ) : null}
    </View>
  );
});
