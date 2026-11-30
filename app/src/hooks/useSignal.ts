import { useEffect, useMemo, useRef, useState } from 'react';
import { useAppActive } from '@/hooks/useAppActive';
import type { StationApi } from '@/lib/api';
import type { PlayerStatus } from './usePlayer';

export const SCALE_MAX = 250;
// Offset from useStationFeed's 5000ms poll cycle so /health never contends
// with the 4-endpoint feed burst on the JS thread or OkHttp connection pool.
const PROBE_INITIAL_DELAY_MS = 650;
const PROBE_INTERVAL_MS = 5700;
// Back off after consecutive failures so a dead origin is not probed every 5s.
const PROBE_BACKOFF_MS = 15000;
const PROBE_BACKOFF_AFTER = 3;
const PROBE_TIMEOUT_MS = 4000;
// Phone round trips of 200–300ms are normal for buffered audio; keep the full scale good.
const GOOD_MS = SCALE_MAX;
// NTP-style 3-sample minimum filter: queuing/GC jitter on the JS thread can
// only add positive delay to a network RTT measurement, never subtract it.
const WINDOW_SIZE = 3;

export type SignalQuality =
  | 'offline'
  | 'idle'
  | 'acquiring'
  | 'good'
  | 'fair'
  | 'poor';

export interface Signal {
  latencyMs: number | null;
  quality: SignalQuality;
}

export interface UseSignalOptions {
  api: StationApi | null;
  tunedIn: boolean;
  status: PlayerStatus;
  offline: boolean;
}

export function useSignal({ api, tunedIn, status, offline }: UseSignalOptions): Signal {
  const [latencyMs, setLatencyMs] = useState<number | null>(null);
  const [failed, setFailed] = useState(false);
  const appActive = useAppActive();
  const failsRef = useRef(0);
  const samplesRef = useRef<number[]>([]);

  useEffect(() => {
    if (!api || !tunedIn || offline || !appActive) {
      if (!tunedIn || offline) {
        setLatencyMs(null);
        setFailed(false);
        failsRef.current = 0;
        samplesRef.current = [];
      }
      return;
    }

    let cancelled = false;
    let next: ReturnType<typeof setTimeout> | undefined;
    let activeProbe: AbortController | null = null;
    const nowMs = () =>
      typeof globalThis.performance?.now === 'function'
        ? globalThis.performance.now()
        : Date.now();

    const probe = async () => {
      const ctrl = new AbortController();
      activeProbe = ctrl;
      const timer = setTimeout(() => ctrl.abort(), PROBE_TIMEOUT_MS);
      const t0 = nowMs();
      try {
        const healthy = await api.health(ctrl.signal);
        if (!healthy) throw new Error('Station health check failed');
        if (cancelled) return;
        const rtt = Math.max(1, Math.round(nowMs() - t0));
        failsRef.current = 0;
        const win = samplesRef.current;
        win.push(rtt);
        if (win.length > WINDOW_SIZE) win.shift();
        const filteredRtt = Math.min(...win);
        setLatencyMs(filteredRtt);
        setFailed(false);
      } catch {
        if (!cancelled) {
          failsRef.current += 1;
          samplesRef.current = [];
          setLatencyMs(null);
          setFailed(true);
        }
      } finally {
        clearTimeout(timer);
        activeProbe = null;
      }
      if (cancelled) return;
      const delay = failsRef.current >= PROBE_BACKOFF_AFTER ? PROBE_BACKOFF_MS : PROBE_INTERVAL_MS;
      next = setTimeout(probe, delay);
    };

    next = setTimeout(probe, PROBE_INITIAL_DELAY_MS);
    return () => {
      cancelled = true;
      activeProbe?.abort();
      if (next) clearTimeout(next);
    };
  }, [api, tunedIn, offline, appActive]);

  // Grade playback health separately from latency; reserve poor for an unreachable station.
  const quality = useMemo<SignalQuality>(() => {
    if (offline) return 'offline';
    if (!tunedIn) return 'idle';
    if (status === 'connecting') return 'acquiring';
    if (failed) return 'poor';
    if (latencyMs == null) return 'acquiring';
    if (latencyMs <= GOOD_MS) return 'good';
    return 'fair';
  }, [offline, tunedIn, status, failed, latencyMs]);

  return { latencyMs, quality };
}
