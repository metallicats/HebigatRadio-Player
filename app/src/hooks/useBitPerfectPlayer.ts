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
import { loadLocalLikes, saveLocalLikes } from '@/remote/likesStore';
import { starNavidromeTrack } from '@/remote/navidromeClient';
import { loadRemoteServers } from '@/remote/remoteStore';
import type { PlayableTrack } from '@/remote/types';

interface SharedBitPerfectState {
  queue: PlayableTrack[];
  currentIndex: number;
  status: BitPerfectStatus;
  routeInfo: AudioRouteInfo;
  likedOverrides: Record<string, boolean>;
}

const listeners = new Set<() => void>();
let initialized = false;
let shared: SharedBitPerfectState = {
  queue: [],
  currentIndex: -1,
  status: getBitPerfectStatus(),
  routeInfo: getAudioRouteInfo(),
  likedOverrides: {},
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
  void loadLocalLikes().then((likes) => {
    shared = { ...shared, likedOverrides: { ...likes, ...shared.likedOverrides } };
    notify();
  });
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

  const isTrackLiked = useCallback((track: PlayableTrack | null | undefined): boolean => {
    if (!track) return false;
    if (track.id in shared.likedOverrides) return shared.likedOverrides[track.id];
    return Boolean(track.starred);
  }, []);

  const toggleLikeTrack = useCallback(async (track: PlayableTrack | null | undefined) => {
    if (!track) return;
    ensureInitialized();
    const currentlyLiked =
      track.id in shared.likedOverrides ? shared.likedOverrides[track.id] : Boolean(track.starred);
    const nextLiked = !currentlyLiked;

    const nextOverrides = { ...shared.likedOverrides, [track.id]: nextLiked };
    const nextQueue = shared.queue.map((t) =>
      t.id === track.id ? { ...t, starred: nextLiked } : t,
    );
    shared = { ...shared, queue: nextQueue, likedOverrides: nextOverrides };
    notify();

    if (track.source === 'navidrome' && track.remoteServerId && track.remoteTrackId) {
      try {
        const servers = await loadRemoteServers();
        const server = servers.find((s) => s.id === track.remoteServerId);
        if (server) {
          await starNavidromeTrack(server, track.remoteTrackId, nextLiked);
        }
      } catch {
        // Revert optimistic update if Navidrome star/unstar fails.
        const reverted = { ...shared.likedOverrides, [track.id]: currentlyLiked };
        shared = {
          ...shared,
          queue: shared.queue.map((t) =>
            t.id === track.id ? { ...t, starred: currentlyLiked } : t,
          ),
          likedOverrides: reverted,
        };
        notify();
      }
    } else {
      await saveLocalLikes(nextOverrides).catch(() => {});
    }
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
    isTrackLiked,
    toggleLikeTrack,
  };
}
