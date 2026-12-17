import { useCallback, useEffect, useState } from 'react';
import {
  addPlaybackStateListener,
  addTrackEndedListener,
  type AudioRouteInfo,
  type BitPerfectStatus,
  getAudioRouteInfo,
  getBitPerfectStatus,
  pauseBitPerfect,
  playBitPerfect,
  resumeBitPerfect,
  seekBitPerfect,
  smbStartStreamProxy,
  stopBitPerfect,
} from '../../modules/bitperfect-audio';
import { teardown as stopLiveRadio } from '@/audio/player';
import type { PlayableTrack } from '@/remote/types';

interface SharedBitPerfectState {
  queue: PlayableTrack[];
  currentIndex: number;
  status: BitPerfectStatus;
  routeInfo: AudioRouteInfo;
}

const listeners = new Set<() => void>();
let initialized = false;
let shared: SharedBitPerfectState = {
  queue: [],
  currentIndex: -1,
  status: getBitPerfectStatus(),
  routeInfo: getAudioRouteInfo(),
};

function notify() {
  listeners.forEach((fn) => fn());
}

async function startTrackAtIndex(queue: PlayableTrack[], index: number): Promise<void> {
  if (index < 0 || index >= queue.length) return;
  const track = queue[index];
  shared = { ...shared, queue, currentIndex: index };
  notify();

  // Pause live radio so phone audio never overlaps.
  await stopLiveRadio().catch(() => {});

  try {
    let playUri = track.uri;
    if (track.source === 'smb' && track.smbSource) {
      playUri = await smbStartStreamProxy(track.smbSource);
    }
    await playBitPerfect(playUri, track.headers);
  } catch (e) {
    const msg = e instanceof Error ? e.message : String(e);
    shared = {
      ...shared,
      status: { ...shared.status, state: 'error', error: msg },
    };
    notify();
  }
}

function ensureInitialized() {
  if (initialized) return;
  initialized = true;
  addPlaybackStateListener((status) => {
    shared = {
      ...shared,
      status,
      routeInfo: getAudioRouteInfo(),
    };
    notify();
  });
  addTrackEndedListener(() => {
    const nextIdx = shared.currentIndex + 1;
    if (nextIdx < shared.queue.length) {
      void startTrackAtIndex(shared.queue, nextIdx);
    }
  });
}

export function stopBitPerfectPlayback(): void {
  stopBitPerfect();
  shared = {
    ...shared,
    currentIndex: -1,
    status: getBitPerfectStatus(),
  };
  notify();
}

export function useBitPerfectPlayer() {
  const [, setTick] = useState(0);

  useEffect(() => {
    ensureInitialized();
    const fn = () => setTick((t) => t + 1);
    listeners.add(fn);
    return () => {
      listeners.delete(fn);
    };
  }, []);

  const playQueue = useCallback(async (queue: PlayableTrack[], index: number) => {
    ensureInitialized();
    await startTrackAtIndex(queue, index);
  }, []);

  const togglePlayPause = useCallback(() => {
    if (shared.status.state === 'playing') {
      pauseBitPerfect();
    } else if (shared.status.state === 'paused') {
      resumeBitPerfect();
    } else if (shared.currentIndex >= 0 && shared.currentIndex < shared.queue.length) {
      void startTrackAtIndex(shared.queue, shared.currentIndex);
    }
  }, []);

  const next = useCallback(() => {
    const nextIdx = shared.currentIndex + 1;
    if (nextIdx < shared.queue.length) {
      void startTrackAtIndex(shared.queue, nextIdx);
    }
  }, []);

  const prev = useCallback(() => {
    const prevIdx = shared.currentIndex - 1;
    if (prevIdx >= 0) {
      void startTrackAtIndex(shared.queue, prevIdx);
    }
  }, []);

  const seekTo = useCallback((positionMs: number) => {
    seekBitPerfect(positionMs);
  }, []);

  const stop = useCallback(() => {
    stopBitPerfectPlayback();
  }, []);

  const refreshRoute = useCallback(() => {
    shared = { ...shared, routeInfo: getAudioRouteInfo() };
    notify();
  }, []);

  const currentTrack =
    shared.currentIndex >= 0 && shared.currentIndex < shared.queue.length
      ? shared.queue[shared.currentIndex]
      : null;

  return {
    queue: shared.queue,
    currentIndex: shared.currentIndex,
    currentTrack,
    status: shared.status,
    routeInfo: shared.routeInfo,
    playQueue,
    togglePlayPause,
    next,
    prev,
    seekTo,
    stop,
    refreshRoute,
  };
}
