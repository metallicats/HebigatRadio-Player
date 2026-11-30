// RNTP exposes no analyser, so these values are simulated rather than measured.
// Pause when hidden or backgrounded; accumulated time preserves motion on resume.

import { useEffect, useMemo, useRef, useState } from 'react';
import { useAppActive } from '@/hooks/useAppActive';

// Low-resolution random curve interpolated across all bins, so neighbouring
// bars move together instead of flickering independently.
const CONTROL_POINTS = 18;

const IDLE_TICK_MS = 180;

export function useSpectrum(bins = 120, active = true, speed = 50, visible = true): number[] {
  const [arr, setArr] = useState<number[]>(() => Array(bins).fill(0.06));
  const appActive = useAppActive();
  const running = appActive && visible;

  const valuesRef = useRef<number[]>(Array(bins).fill(0.06));
  // No Math.random during render; use deterministic initial values.
  const ctrlRef = useRef<number[]>(
    Array.from({ length: CONTROL_POINTS }, (_, c) => 0.4 + 0.2 * Math.sin(c * 1.3)),
  );
  const ctrlVelRef = useRef<number[]>(Array(CONTROL_POINTS).fill(0));
  const tRef = useRef(0); // accumulated ms, render-rate independent
  const beatPeriodRef = useRef(480); // ms/beat (~125 BPM), drifts slowly
  const activeRef = useRef(active);

  // Precompute static per-bin spectral envelope & interpolation weights once
  // so the frame timer does zero Math.pow / Math.exp per bar.
  const lut = useMemo(() => {
    const shape = new Float32Array(bins);
    const beatWeight = new Float32Array(bins);
    const c0Arr = new Uint8Array(bins);
    const c1Arr = new Uint8Array(bins);
    const fracArr = new Float32Array(bins);
    const highMask = new Uint8Array(bins);
    const lastBin = Math.max(1, bins - 1);
    for (let i = 0; i < bins; i++) {
      const f = i / lastBin;
      const bass = Math.pow(1 - f, 1.35);
      const presence = 0.35 * Math.exp(-Math.pow((f - 0.32) / 0.18, 2));
      shape[i] = 0.12 + bass * 0.9 + presence;
      beatWeight[i] = (0.85 * (1 - f) + 0.15) * shape[i];
      const cp = f * (CONTROL_POINTS - 1);
      const c0 = Math.floor(cp);
      c0Arr[i] = c0;
      c1Arr[i] = Math.min(CONTROL_POINTS - 1, c0 + 1);
      fracArr[i] = cp - c0;
      highMask[i] = f > 0.55 ? 1 : 0;
    }
    return { shape, beatWeight, c0Arr, c1Arr, fracArr, highMask };
  }, [bins]);

  useEffect(() => {
    if (valuesRef.current.length !== bins) {
      valuesRef.current = Array(bins).fill(0.06);
    }
  }, [bins]);

  useEffect(() => {
    activeRef.current = active;
  }, [active]);

  useEffect(() => {
    if (!running) return;
    const dt = active ? speed : Math.max(speed, IDLE_TICK_MS);
    const { shape, beatWeight, c0Arr, c1Arr, fracArr, highMask } = lut;
    const id = setInterval(() => {
      const on = activeRef.current;
      tRef.current += dt;
      const t = tRef.current;

      // Beat envelope: a decaying kick per beat plus a softer half-beat ghost,
      // with a drifting tempo so it never feels metronomic.
      beatPeriodRef.current = Math.max(
        420,
        Math.min(560, beatPeriodRef.current + (Math.random() - 0.5) * 4),
      );
      const P = beatPeriodRef.current;
      const phase = (t % P) / P; // 0..1 within a beat
      const kick = Math.exp(-phase * 4.2); // hits at phase 0
      const ghost = Math.exp(-(((phase - 0.5 + 1) % 1) * 6)) * 0.4; // half-beat
      const beat = on ? Math.min(1, kick + ghost) : 0;

      // Slow track-level energy breathing.
      const energy = on
        ? 0.55 + 0.35 * (0.5 + 0.5 * Math.sin(t / 2300)) + 0.1 * Math.sin(t / 770)
        : 0.18;

      // Momentum-damped random walk of the control curve.
      const ctrl = ctrlRef.current;
      const vel = ctrlVelRef.current;
      const jitter = on ? 0.22 : 0.05;
      for (let c = 0; c < CONTROL_POINTS; c++) {
        vel[c] = vel[c] * 0.82 + (Math.random() - 0.5) * jitter;
        ctrl[c] = Math.max(0, Math.min(1, ctrl[c] + vel[c]));
      }

      const next = valuesRef.current;
      const tDiv90 = t / 90;
      for (let i = 0; i < bins; i++) {
        const frac = fracArr[i];
        const noise = ctrl[c0Arr[i]] * (1 - frac) + ctrl[c1Arr[i]] * frac;
        const shimmer = highMask[i] ? 0.22 * (0.5 + 0.5 * Math.sin(tDiv90 + i)) : 0;

        let target = shape[i] * energy * (0.45 + 0.55 * noise) + beat * beatWeight[i] + shimmer * energy;
        if (target < 0) target = 0;
        else if (target > 1) target = 1;

        // Asymmetric smoothing: fast attack, slow release.
        const v = next[i];
        next[i] = v + (target - v) * (target > v ? 0.55 : 0.16);
      }

      setArr(next.slice());
    }, dt);
    return () => clearInterval(id);
  }, [bins, speed, active, running, lut]);

  return arr;
}
