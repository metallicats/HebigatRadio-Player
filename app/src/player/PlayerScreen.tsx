// The native scroll driver moves the needle without React renders.
// Memoized pages rely on useStationFeed preserving unchanged payload identities.

import { BlurView } from 'expo-blur';
import { router } from 'expo-router';
import { LinearGradient } from 'expo-linear-gradient';
import * as Haptics from 'expo-haptics';
import { memo, useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  Animated,
  DeviceEventEmitter,
  type LayoutChangeEvent,
  type NativeScrollEvent,
  type NativeSyntheticEvent,
  Platform,
  type ScrollView,
  StyleSheet,
  useWindowDimensions,
  View,
} from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { Sheet } from '@/components/ui/Sheet';
import { useStation } from '@/config/StationContext';
import { useAppActive } from '@/hooks/useAppActive';
import { useCast } from '@/hooks/useCast';
import { useConnectivity } from '@/hooks/useConnectivity';
import { useCoverColors } from '@/hooks/useCoverColors';
import { useLingeringPresence } from '@/hooks/useLingeringPresence';
import { useLiveActivity } from '@/hooks/useLiveActivity';
import { useLoginCheck } from '@/hooks/useLoginCheck';
import { useLyricsPreference } from '@/hooks/useLyricsPreference';
import { useNowPlayingInfo } from '@/hooks/useNowPlayingInfo';
import { usePlayer } from '@/hooks/usePlayer';
import { useSignal } from '@/hooks/useSignal';
import { useSleepTimer } from '@/hooks/useSleepTimer';
import { useStationFeed } from '@/hooks/useStationFeed';
import { useStationGate } from '@/hooks/useStationGate';
import { useStreamFormat } from '@/hooks/useStreamFormat';
import { useTrackLike } from '@/hooks/useTrackLike';
import { useTrackLyrics } from '@/hooks/useTrackLyrics';
import type { StationApi } from '@/lib/api';
import type { StationLocale } from '@/lib/format';
import {
  LYRICS_LAYOUT_HOLD_MS,
  LYRICS_MIN_SCREEN_HEIGHT,
  plainLyricsReady,
  syncedLyricsReady,
} from '@/lib/lyrics';
import { formatLabel } from '@/lib/streamFormat';
import type {
  ActiveShow,
  NowPlayingTrack,
  SessionPayload,
  StationContext,
  StationState,
} from '@/lib/types';
import { useTheme } from '@/theme/ThemeContext';
import { toggleCoverArtStyle } from './AnimatedMediaCover';
import CenterStage from './CenterStage';
import FreqBand, { type BandStop } from './FreqBand';
import LoginRejected from './LoginRejected';
import PagePanel from './PagePanel';
import StageLyrics from './StageLyrics';
import StationGate from './StationGate';
import TopBar from './TopBar';
import TransportBar, { type TvFocusZone } from './TransportBar';
import Waveform from './Waveform';
import AboutDrawer from './drawers/AboutDrawer';
import BackPanelDrawer from './drawers/BackPanelDrawer';
import DlnaDrawer from './drawers/DlnaDrawer';
import { useDlna } from '@/hooks/useDlna';
import { stopBitPerfectPlayback } from '@/hooks/useBitPerfectPlayer';
import { setKeepScreenOn } from '../../modules/bitperfect-audio';
import BoothDrawer from './drawers/BoothDrawer';
import FormatDrawer from './drawers/FormatDrawer';
import LocalDrawer from './drawers/LocalDrawer';
import LyricsDrawer from './drawers/LyricsDrawer';
import MusicAssistantDrawer from './drawers/MusicAssistantDrawer';
import RemoteDrawer from './drawers/RemoteDrawer';
import RequestDrawer from './drawers/RequestDrawer';
import ScheduleDrawer from './drawers/ScheduleDrawer';
import SleepDrawer, { SLEEP_OPTIONS_MIN } from './drawers/SleepDrawer';
import ThemesDrawer from './drawers/ThemesDrawer';
import TimelineDrawer from './drawers/TimelineDrawer';

// Keep beacon deduplication across remounts and station round-trips.
const beaconedBases = new Set<string>();

const PAGES: readonly BandStop[] = [
  { id: 'schedule', label: 'Shows', abbr: 'SHWS' },
  { id: 'timeline', label: 'Timeline', abbr: 'TML' },
  { id: 'now', label: 'Live', abbr: 'LIVE' },
  { id: 'booth', label: 'Booth', abbr: 'BTH' },
  { id: 'request', label: 'Request', abbr: 'REQ' },
  { id: 'local', label: 'Local', abbr: 'LOC' },
  { id: 'remote', label: 'Remote', abbr: 'REM' },
];
const HOME_INDEX = PAGES.findIndex((p) => p.id === 'now');
const BOOTH_INDEX = PAGES.findIndex((p) => p.id === 'booth');
const TIMELINE_INDEX = PAGES.findIndex((p) => p.id === 'timeline');
const LOCAL_INDEX = PAGES.findIndex((p) => p.id === 'local');
const REMOTE_INDEX = PAGES.findIndex((p) => p.id === 'remote');

type SheetId = 'panel' | 'sleep' | 'themes' | 'format' | 'about' | 'licenses' | 'lyrics' | 'dlna' | 'music_assistant';
const SHEET_TITLES: Record<SheetId, string> = {
  panel: 'Back panel',
  sleep: 'Sleep timer',
  themes: 'Theme',
  format: 'Stream format',
  about: 'About Hebigat Radio',
  licenses: 'Open Source Licenses',
  lyrics: 'Lyrics',
  dlna: 'DLNA / UPnP Speakers',
  music_assistant: 'Music Assistant',
};

const SchedulePage = memo(function SchedulePage({
  api,
  activeShow,
  context,
  topInset,
  bottomInset,
}: {
  api: StationApi;
  activeShow: ActiveShow | null;
  context: StationContext | null;
  topInset: number;
  bottomInset: number;
}) {
  return (
    <PagePanel title="Shows" sub="weekly schedule" topInset={topInset} bottomInset={bottomInset}>
      <ScheduleDrawer api={api} activeShow={activeShow} context={context} />
    </PagePanel>
  );
});

const TimelinePage = memo(function TimelinePage({
  upcoming,
  history,
  topInset,
  bottomInset,
}: {
  upcoming: StationState['upcoming'];
  history: StationState['history'];
  topInset: number;
  bottomInset: number;
}) {
  return (
    <PagePanel
      title="Timeline"
      sub="the dial, in order"
      topInset={topInset}
      bottomInset={bottomInset}
    >
      <TimelineDrawer upcoming={upcoming} history={history} />
    </PagePanel>
  );
});

const BoothPage = memo(function BoothPage({
  items,
  timezone,
  locale,
  topInset,
  bottomInset,
}: {
  items: SessionPayload['messages'];
  timezone?: string | null;
  locale?: StationLocale;
  topInset: number;
  bottomInset: number;
}) {
  return (
    <PagePanel title="The booth" sub="DJ on the mic" topInset={topInset} bottomInset={bottomInset}>
      <BoothDrawer items={items} timezone={timezone} locale={locale} />
    </PagePanel>
  );
});

const RequestPage = memo(function RequestPage({
  api,
  nowPlaying,
  context,
  onClose,
  topInset,
  bottomInset,
}: {
  api: StationApi;
  nowPlaying: NowPlayingTrack | null;
  context: StationContext | null;
  onClose: () => void;
  topInset: number;
  bottomInset: number;
}) {
  return (
    <PagePanel
      title="Make a request"
      sub="to the booth"
      topInset={topInset}
      bottomInset={bottomInset}
    >
      <RequestDrawer api={api} nowPlaying={nowPlaying} context={context} onClose={onClose} />
    </PagePanel>
  );
});

export default function PlayerScreen() {
  const {
    api,
    base,
    name: savedStationName,
    hasLogin,
    stationPassword,
    loginPassword,
    rememberStationPassword,
    forgetStationPassword,
  } = useStation();
  const { colors, mode, themes, activeId, setOverride } = useTheme();

  const { isConnected } = useConnectivity();
  const appActive = useAppActive();

  // bgPoll bridges the feed/player cycle: streamInfo validates the player
  // format, while tunedIn enables background feed polling.
  const [bgPoll, setBgPoll] = useState(false);
  const {
    nowPlaying,
    context,
    activeShow,
    dj,
    listeners,
    streamOnline,
    streamInfo,
    llmTokens,
    state,
    session,
    leadMs,
    elapsed,
    progress,
    trackStartedAt,
    timezone,
    locale,
  } = useStationFeed(api, { backgroundPoll: bgPoll });
  const boothFeed = session.messages;

  const streamFormat = useStreamFormat(api?.base ?? null, streamInfo);
  const localPlayer = usePlayer(api, 1, isConnected, streamFormat.format);
  useEffect(() => {
    setBgPoll(localPlayer.tunedIn);
  }, [localPlayer.tunedIn]);

  const stationName = typeof dj?.station === 'string' ? dj.station : undefined;
  const djName = typeof dj?.name === 'string' ? dj.name : undefined;

  const coverSrc = api && nowPlaying?.subsonic_id ? api.cover(nowPlaying.subsonic_id) : null;
  const coverHeaders = api && coverSrc ? api.imageHeaders(coverSrc) : undefined;

  const trackLike = useTrackLike(api, nowPlaying?.subsonic_id ?? null);

  const { player: castPlayer, cast } = useCast(api, localPlayer, {
    stationName,
    djName,
    artworkUrl: coverSrc,
  });
  const { player, dlna } = useDlna(api, castPlayer, {
    stationName,
    djName,
  }, streamFormat.format);
  const { tunedIn, status, volume, setVolume, tune, stop, toggleMute, muted } = player;

  // Debounce tune() so simultaneous D-Pad press + TV key event never double-toggles.
  const lastTuneToggleRef = useRef(0);
  const debouncedTune = useCallback(() => {
    const now = Date.now();
    if (now - lastTuneToggleRef.current < 350) return;
    lastTuneToggleRef.current = now;
    stopBitPerfectPlayback();
    tune();
  }, [tune]);

  // Private station (#478): the private player hides the whole face until the
  // password is in ('checking' counts as hidden, so a saved password still
  // being verified cannot flash it); stream-only auth prompts over the face.
  const gate = useStationGate({
    api,
    privacy: state.privacy,
    stationPassword,
    loginPassword,
    rememberStationPassword,
    forgetStationPassword,
    tunedIn,
    status,
    stop,
    tune: debouncedTune,
  });
  const hideFace = gate.solid && gate.phase !== 'ok';
  // A refused Station login (#1873) stops the player and covers it, over
  // either gate: a proxy that refuses the login refuses /station-auth too.
  const login = useLoginCheck({ api, hasLogin, tunedIn, status, stop });

  const offline = streamOnline === false;
  const signal = useSignal({ api, tunedIn, status, offline });

  // Lyrics take the Live page while the track has them, synced or not, and
  // the track info shrinks to one row above them. Never asked for until a
  // locked station's password is proven (gate.readsOpen): a refusal spends the
  // household's station-read attempts, and the lyrics ask again once unlocked.
  const lyricsOn = state.lyrics?.enabled === true;
  const lyricsPref = useLyricsPreference();
  const showLyrics = lyricsOn && lyricsPref.shown && !offline && gate.readsOpen;
  const lyricsTrack = useTrackLyrics(api, showLyrics ? nowPlaying?.subsonic_id : null, appActive);
  // The hold bridges two tracks that both have lyrics; hiding them (the
  // switch, going offline, a lock) cuts at once, as on the web.
  const lyricsLinger = useLingeringPresence(
    syncedLyricsReady(lyricsTrack) || plainLyricsReady(lyricsTrack),
    LYRICS_LAYOUT_HOLD_MS,
  );
  // A screen too short for the lyrics keeps the full track info, as the web
  // does; the lyrics settings say why nothing shows.
  const { width: windowWidth, height: windowHeight } = useWindowDimensions();
  const lyricsFit = windowHeight >= LYRICS_MIN_SCREEN_HEIGHT || (windowWidth > windowHeight && windowHeight >= 480);
  const lyricsPresent = showLyrics && lyricsFit && lyricsLinger;

  // Keep the screen awake on TV (Fire TV Stick / Android TV) whenever the app
  // is open, and on phones/tablets while playing music with lyrics displayed.
  useEffect(() => {
    const keepAwake = Platform.isTV || (tunedIn && lyricsPresent);
    setKeepScreenOn(keepAwake);
    return () => {
      if (!Platform.isTV) setKeepScreenOn(false);
    };
  }, [tunedIn, lyricsPresent]);

  // Disarm on tune-out so the next listening session cannot inherit this timer.
  const sleep = useSleepTimer(stop);
  const cancelSleep = sleep.cancel;
  const prevTunedInRef = useRef(tunedIn);
  useEffect(() => {
    const was = prevTunedInRef.current;
    prevTunedInRef.current = tunedIn;
    if (was && !tunedIn) cancelSleep();
  }, [tunedIn, cancelSleep]);

  useEffect(() => {
    if (!api || beaconedBases.has(api.base)) return;
    beaconedBases.add(api.base);
    void api.postBeacon({ path: '/app', utmSource: `app-${Platform.OS}` });
  }, [api]);

  const listenerCount =
    listeners == null ? null : typeof listeners === 'number' ? listeners : listeners.current ?? null;

  const coverColors = useCoverColors(coverSrc, coverHeaders);

  // Cast has no local RNTP media session; update OS metadata only for local playback.
  useNowPlayingInfo({
    api,
    tunedIn: localPlayer.tunedIn,
    status: localPlayer.status,
    nowPlaying,
    boothFeed,
    leadMs,
    trackStartedAt,
    activeShow,
  });

  useLiveActivity({
    api,
    tunedIn: localPlayer.tunedIn,
    nowPlaying,
    activeShow,
    boothFeed,
    leadMs,
    trackStartedAt,
    station: stationName || 'Hebigat Radio',
    accent: colors.accent,
    like: trackLike,
  });

  // Offline is debounced upstream so a transient failure cannot stop playback.
  useEffect(() => {
    if (offline && tunedIn) stop();
  }, [offline, tunedIn, stop]);

  const pagerRef = useRef<ScrollView>(null);
  const [pagerW, setPagerW] = useState(0);
  const [active, setActive] = useState(HOME_INDEX);
  const activeRef = useRef(HOME_INDEX);
  const [scrollX] = useState(() => new Animated.Value(0));
  const didInit = useRef(false);

  const onPagerLayout = (e: LayoutChangeEvent) => {
    const w = e.nativeEvent.layout.width;
    if (w > 0 && w !== pagerW) setPagerW(w);
  };

  // Some platforms ignore initial contentOffset; position the pager after layout.
  useEffect(() => {
    if (pagerW > 0 && !didInit.current) {
      didInit.current = true;
      scrollX.setValue(HOME_INDEX * pagerW);
      requestAnimationFrame(() => pagerRef.current?.scrollTo({ x: HOME_INDEX * pagerW, animated: false }));
    }
  }, [pagerW, scrollX]);

  const onPagerScroll = useMemo(
    () =>
      // Animated.event stores the listener; it reads refs only on scroll.
      // eslint-disable-next-line react-hooks/refs
      Animated.event([{ nativeEvent: { contentOffset: { x: scrollX } } }], {
        useNativeDriver: true,
        listener: (e: NativeSyntheticEvent<NativeScrollEvent>) => {
          if (pagerW <= 0) return;
          const idx = Math.max(
            0,
            Math.min(PAGES.length - 1, Math.round(e.nativeEvent.contentOffset.x / pagerW)),
          );
          if (idx !== activeRef.current) {
            activeRef.current = idx;
            setActive(idx);
          }
        },
      }),
    [scrollX, pagerW],
  );

  const goToPage = useCallback(
    (i: number) => {
      if (pagerW <= 0) return;
      Haptics.selectionAsync().catch(() => {});
      pagerRef.current?.scrollTo({ x: i * pagerW, animated: true });
      activeRef.current = i;
      setActive(i);
    },
    [pagerW],
  );

  const openBooth = useCallback(() => goToPage(BOOTH_INDEX), [goToPage]);
  const openTimeline = useCallback(() => goToPage(TIMELINE_INDEX), [goToPage]);
  const goHome = useCallback(() => goToPage(HOME_INDEX), [goToPage]);

  // Share one sheet to avoid competing dismissal callbacks.
  const [activeSheet, setActiveSheet] = useState<SheetId | null>(null);
  const [maPlayerName, setMaPlayerName] = useState<string | null>(null);
  const activeSheetRef = useRef<SheetId | null>(null);
  const [sheetIndex, setSheetIndex] = useState(0);
  const sheetIndexRef = useRef(0);
  useEffect(() => {
    activeSheetRef.current = activeSheet;
    sheetIndexRef.current = 0;
    setSheetIndex(0);
  }, [activeSheet]);
  useEffect(() => {
    sheetIndexRef.current = sheetIndex;
  }, [sheetIndex]);

  // Default TV remote focus to the Power button ('power') so pressing OK/Select
  // immediately starts or stops the stream on Google TV and Amazon Fire TV Stick.
  const [tvFocus, setTvFocus] = useState<TvFocusZone | null>(
    Platform.isTV || windowWidth > windowHeight ? 'power' : null,
  );
  const tvFocusRef = useRef<TvFocusZone>('power');
  useEffect(() => {
    if (tvFocus) tvFocusRef.current = tvFocus;
  }, [tvFocus]);
  useEffect(() => {
    if ((Platform.isTV || windowWidth > windowHeight) && tvFocus === null) {
      setTvFocus('power');
    }
  }, [windowWidth, windowHeight, tvFocus]);

  const openLyrics = useCallback(() => setActiveSheet('lyrics'), []);
  const stageLyrics = useMemo(
    () => (lyricsOn ? { shown: lyricsPref.shown, onOpen: openLyrics } : null),
    [lyricsOn, lyricsPref.shown, openLyrics],
  );
  // The operator switching lyrics off takes their settings with them.
  useEffect(() => {
    if (!lyricsOn) setActiveSheet((open) => (open === 'lyrics' ? null : open));
  }, [lyricsOn]);
  const themeName = useMemo(
    () => themes.find((t) => t.id === activeId)?.name ?? null,
    [themes, activeId],
  );
  const streamFormatLabel =
    streamFormat.options.length > 1 ? formatLabel(streamFormat.format) : null;

  // Amazon Fire TV Stick / Google TV Remote Key Handler
  useEffect(() => {
    if (Platform.OS !== 'android') return;
    const sub = DeviceEventEmitter.addListener('HebigatTvKey', (key: string) => {
      if (key === 'PLAY_PAUSE' || key === 'PLAY' || key === 'PAUSE') {
        setTvFocus('power');
        debouncedTune();
        return;
      }
      if (key === 'STOP') {
        setTvFocus('power');
        stop();
        return;
      }
      if (key === 'MENU') {
        setActiveSheet((cur) => (cur ? null : 'panel'));
        return;
      }

      const openSheet = activeSheetRef.current;
      if (openSheet) {
        const idx = sheetIndexRef.current;
        if (openSheet === 'panel') {
          const actions: (() => void)[] = [
            () => {
              dlna.startScan();
              setActiveSheet('dlna');
            },
            () => setActiveSheet('music_assistant'),
            () => setActiveSheet('sleep'),
            ...(streamFormatLabel != null ? [() => setActiveSheet('format')] : []),
            () => setActiveSheet('themes'),
            () => setActiveSheet('about'),
            () => setActiveSheet('licenses'),
          ];
          if (key === 'DOWN') {
            setSheetIndex(Math.min(actions.length - 1, idx + 1));
          } else if (key === 'UP') {
            setSheetIndex(Math.max(0, idx - 1));
          } else if (key === 'SELECT') {
            actions[idx]?.();
          } else if (key === 'LEFT') {
            setActiveSheet(null);
          }
        } else if (openSheet === 'format') {
          const opts = streamFormat.options;
          if (key === 'DOWN') {
            setSheetIndex(Math.min(opts.length - 1, idx + 1));
          } else if (key === 'UP') {
            setSheetIndex(Math.max(0, idx - 1));
          } else if (key === 'SELECT') {
            const pick = opts[idx];
            if (pick) streamFormat.setFormat(pick.format);
            setActiveSheet('panel');
          } else if (key === 'LEFT') {
            setActiveSheet('panel');
          }
        } else if (openSheet === 'sleep') {
          const maxIdx = sleep.active ? SLEEP_OPTIONS_MIN.length : SLEEP_OPTIONS_MIN.length - 1;
          if (key === 'DOWN') {
            setSheetIndex(Math.min(maxIdx, idx + 1));
          } else if (key === 'UP') {
            setSheetIndex(Math.max(0, idx - 1));
          } else if (key === 'SELECT') {
            if (idx === SLEEP_OPTIONS_MIN.length && sleep.active) {
              sleep.cancel();
            } else {
              const mins = SLEEP_OPTIONS_MIN[idx];
              if (mins) sleep.start(mins);
            }
            setActiveSheet('panel');
          } else if (key === 'LEFT') {
            setActiveSheet('panel');
          }
        } else if (openSheet === 'themes') {
          const total = themes.length + 1; // 0 = Follow station, 1..N = themes
          if (key === 'DOWN' || key === 'RIGHT') {
            setSheetIndex(Math.min(total - 1, idx + 1));
          } else if (key === 'UP' || key === 'LEFT') {
            if (idx === 0 && key === 'LEFT') {
              setActiveSheet('panel');
            } else {
              setSheetIndex(Math.max(0, idx - 1));
            }
          } else if (key === 'SELECT') {
            if (idx === 0) {
              setOverride(null);
            } else {
              const picked = themes[idx - 1];
              if (picked) setOverride(picked.id);
            }
            setActiveSheet('panel');
          }
        } else if (openSheet === 'lyrics') {
          if (key === 'SELECT') {
            lyricsPref.toggle();
          } else if (key === 'LEFT') {
            setActiveSheet(null);
          }
        } else {
          // 'about', 'licenses', 'dlna'
          if (key === 'LEFT' || key === 'SELECT') {
            setActiveSheet('panel');
          }
        }
        return;
      }

      // When no sheet is open, navigate between Power, Mute, Cover Toggle, Local/Remote Content, Page Tabs, Back Panel, and Station Switcher
      const curZone = tvFocusRef.current;
      const curPage = activeRef.current;
      const isContentPage = curPage === LOCAL_INDEX || curPage === REMOTE_INDEX;

      // Forward D-Pad events directly into Local/Remote drawer when focused inside content
      if (curZone === 'content' && isContentPage) {
        DeviceEventEmitter.emit('HebigatTvContentKey', key);
        return;
      }

      if (key === 'SELECT') {
        if (curZone === 'cover') {
          toggleCoverArtStyle();
        } else if (curZone === 'mute') {
          toggleMute();
        } else if (curZone === 'panel') {
          setActiveSheet('panel');
        } else if (curZone === 'station') {
          router.push('/stations');
        } else if (curZone === 'tabs') {
          if (curPage === HOME_INDEX) {
            setTvFocus('power');
            debouncedTune();
          } else if (isContentPage) {
            setTvFocus('content');
          } else {
            setTvFocus('power');
          }
        } else {
          setTvFocus('power');
          debouncedTune();
        }
      } else if (key === 'DOWN') {
        if (curZone === 'panel' || curZone === 'station') {
          setTvFocus('tabs');
        } else if (curZone === 'tabs') {
          if (curPage === HOME_INDEX) {
            setTvFocus('cover');
          } else if (isContentPage) {
            setTvFocus('content');
          } else {
            setTvFocus('power');
          }
        } else if (curZone === 'cover') {
          setTvFocus('power');
        } else {
          setTvFocus('power');
        }
      } else if (key === 'UP') {
        if (curZone === 'power' || curZone === 'mute') {
          if (curPage === HOME_INDEX) {
            setTvFocus('cover');
          } else if (isContentPage) {
            setTvFocus('content');
          } else {
            setTvFocus('tabs');
          }
        } else if (curZone === 'cover') {
          setTvFocus('tabs');
        } else if (curZone === 'tabs') {
          setTvFocus('panel');
        }
      } else if (key === 'LEFT') {
        if (curZone === 'cover') {
          toggleCoverArtStyle();
        } else if (curZone === 'mute') {
          setTvFocus('power');
        } else if (curZone === 'panel') {
          setTvFocus('station');
        } else {
          const next = Math.max(0, curPage - 1);
          if (next !== curPage) goToPage(next);
        }
      } else if (key === 'RIGHT') {
        if (curZone === 'cover') {
          toggleCoverArtStyle();
        } else if (curZone === 'power') {
          setTvFocus('mute');
        } else if (curZone === 'station') {
          setTvFocus('panel');
        } else if (curZone === 'panel') {
          setActiveSheet('panel');
        } else {
          const next = Math.min(PAGES.length - 1, curPage + 1);
          if (next !== curPage) goToPage(next);
        }
      }
    });
    const exitSub = DeviceEventEmitter.addListener('HebigatTvExitContent', (target: 'tabs' | 'power') => {
      setTvFocus(target);
    });
    return () => {
      sub.remove();
      exitSub.remove();
    };
  }, [
    debouncedTune,
    stop,
    toggleMute,
    goToPage,
    goHome,
    dlna,
    streamFormatLabel,
    streamFormat,
    sleep,
    themes,
    setOverride,
    lyricsPref,
  ]);

  // Pad pages by measured overlay heights so content can scroll clear of both.
  const [barInset, setBarInset] = useState(120);
  const onBarLayout = useCallback((e: LayoutChangeEvent) => {
    const h = e.nativeEvent.layout.height;
    if (h > 0) setBarInset((prev) => (Math.abs(prev - h) > 0.5 ? h : prev));
  }, []);

  const [headerInset, setHeaderInset] = useState(150);
  const onHeaderLayout = useCallback((e: LayoutChangeEvent) => {
    const h = e.nativeEvent.layout.height;
    if (h > 0) setHeaderInset((prev) => (Math.abs(prev - h) > 0.5 ? h : prev));
  }, []);

  // A sheet is a Modal, so it would sit above the prompt and stay usable.
  useEffect(() => {
    if (gate.phase === 'prompt' || login.rejected) setActiveSheet(null);
  }, [gate.phase, login.rejected]);

  // The pager unmounts behind a solid gate; bring it back on the home page.
  useEffect(() => {
    if (!hideFace) return;
    activeRef.current = HOME_INDEX;
    setActive(HOME_INDEX);
    if (pagerW > 0) scrollX.setValue(HOME_INDEX * pagerW);
  }, [hideFace, pagerW, scrollX]);

  const glassFilm =
    Platform.OS === 'android'
      ? mode === 'light'
        ? 'rgba(245,245,247,0.94)'
        : `${colors.bg}eb`
      : mode === 'light'
        ? 'rgba(255,255,255,0.22)'
        : `${colors.ink}12`;

  const tint = coverColors.vibrant;
  const gateStationName = stationName || savedStationName;
  const loginRejected =
    login.rejected && base ? (
      <LoginRejected base={base} stationName={gateStationName} recheck={login.recheck} />
    ) : null;

  if (hideFace) {
    return (
      <View style={{ flex: 1, backgroundColor: colors.bg }}>
        <StationGate
          checking={gate.phase !== 'prompt'}
          solid
          stationName={gateStationName}
          savedRejected={gate.savedRejected}
          unlock={gate.unlock}
        />
        {loginRejected}
      </View>
    );
  }

  return (
    <View style={{ flex: 1, backgroundColor: colors.bg }}>
      {tint ? (
        <LinearGradient
          colors={[tint, 'transparent']}
          start={{ x: 0.5, y: 0 }}
          end={{ x: 0.5, y: 0.7 }}
          style={{ position: 'absolute', left: 0, right: 0, top: 0, height: '60%', opacity: 0.16 }}
          pointerEvents="none"
        />
      ) : null}

      <SafeAreaView style={{ flex: 1 }} edges={['left', 'right']}>
        <View style={{ flex: 1 }} onLayout={onPagerLayout}>
          {pagerW > 0 ? (
            <Animated.ScrollView
              ref={pagerRef}
              horizontal
              pagingEnabled
              focusable={false}
              showsHorizontalScrollIndicator={false}
              scrollEventThrottle={16}
              onScroll={onPagerScroll}
              contentOffset={{ x: HOME_INDEX * pagerW, y: 0 }}
              keyboardShouldPersistTaps="handled"
            >
              <View style={{ width: pagerW }}>
                {api ? (
                  <SchedulePage
                    api={api}
                    activeShow={activeShow}
                    context={context}
                    topInset={headerInset}
                    bottomInset={barInset}
                  />
                ) : null}
              </View>
              <View style={{ width: pagerW }}>
                <TimelinePage
                  upcoming={state.upcoming}
                  history={state.history}
                  topInset={headerInset}
                  bottomInset={barInset}
                />
              </View>
              <View style={{ width: pagerW }}>
                <View style={{ flex: 1, paddingTop: headerInset, paddingBottom: barInset }}>
                  <CenterStage
                    nowPlaying={nowPlaying}
                    coverSrc={coverSrc}
                    coverHeaders={coverHeaders}
                    elapsed={elapsed}
                    llmTokens={llmTokens}
                    trackLike={trackLike}
                    feed={boothFeed}
                    djLineOn
                    live={tunedIn}
                    onOpenBooth={openBooth}
                    onOpenTimeline={openTimeline}
                    lyrics={stageLyrics}
                    compact={lyricsPresent}
                    tvFocusedCover={tvFocus === 'cover' && active === HOME_INDEX}
                  />
                  {lyricsPresent ? (
                    <StageLyrics
                      track={lyricsTrack}
                      trackStartedAt={trackStartedAt}
                      running={appActive && active === HOME_INDEX}
                    />
                  ) : null}
                  <Waveform tunedIn={tunedIn} progress={progress} visible={active === HOME_INDEX} />
                </View>
              </View>
              <View style={{ width: pagerW }}>
                <BoothPage items={boothFeed} timezone={timezone} locale={locale} topInset={headerInset} bottomInset={barInset} />
              </View>
              <View style={{ width: pagerW }}>
                {api ? (
                  <RequestPage
                    api={api}
                    nowPlaying={nowPlaying}
                    context={context}
                    onClose={goHome}
                    topInset={headerInset}
                    bottomInset={barInset}
                  />
                ) : null}
              </View>
              <View style={{ width: pagerW }}>
                <PagePanel title="Local" sub="bit-perfect local library" topInset={headerInset} bottomInset={barInset}>
                  <LocalDrawer tvActive={tvFocus === 'content' && active === LOCAL_INDEX} />
                </PagePanel>
              </View>
              <View style={{ width: pagerW }}>
                <PagePanel title="Remote" sub="navidrome • smb • webdav" topInset={headerInset} bottomInset={barInset}>
                  <RemoteDrawer tvActive={tvFocus === 'content' && active === REMOTE_INDEX} />
                </PagePanel>
              </View>
            </Animated.ScrollView>
          ) : null}
        </View>

        <View style={{ position: 'absolute', top: 0, left: 0, right: 0 }} onLayout={onHeaderLayout}>
          {Platform.OS === 'ios' ? (
            <BlurView
              intensity={mode === 'light' ? 40 : 26}
              tint={mode === 'light' ? 'light' : 'dark'}
              style={StyleSheet.absoluteFill}
            />
          ) : null}
          <View pointerEvents="none" style={[StyleSheet.absoluteFill, { backgroundColor: glassFilm }]} />
          <TopBar
            tunedIn={tunedIn}
            context={context}
            stationName={stationName}
            djName={djName}
            activeShow={activeShow}
            onOpenPanel={() => setActiveSheet('panel')}
            panelActive={sleep.active || cast.connected || dlna.connected || Boolean(maPlayerName)}
            tvFocusedPanel={tvFocus === 'panel'}
            tvFocusedStation={tvFocus === 'station'}
          />
          <FreqBand
            pages={PAGES}
            active={active}
            scrollX={scrollX}
            maxScroll={pagerW * (PAGES.length - 1)}
            onPick={goToPage}
            tvFocusedTabs={tvFocus === 'tabs'}
          />
        </View>

        <View
          style={{ position: 'absolute', left: 0, right: 0, bottom: 0 }}
          onLayout={onBarLayout}
        >
          <TransportBar
            tunedIn={tunedIn}
            status={status}
            onTune={debouncedTune}
            offline={offline}
            volume={volume}
            setVolume={setVolume}
            muted={muted}
            onToggleMute={toggleMute}
            latencyMs={signal.latencyMs}
            signalQuality={signal.quality}
            listeners={listenerCount}
            castingTo={maPlayerName || dlna.deviceName || cast.deviceName}
            tvFocus={tvFocus}
          />
        </View>
      </SafeAreaView>

      {gate.phase === 'prompt' && !loginRejected ? (
        <StationGate
          checking={false}
          solid={false}
          stationName={gateStationName}
          savedRejected={gate.savedRejected}
          unlock={gate.unlock}
        />
      ) : null}
      {loginRejected}

      <Sheet
        open={activeSheet !== null}
        onClose={() => setActiveSheet(null)}
        title={SHEET_TITLES[activeSheet ?? 'themes']}
      >
        {activeSheet === 'panel' ? (
          <BackPanelDrawer
            castAvailable={cast.available}
            castingTo={cast.deviceName}
            dlnaConnected={dlna.connected}
            dlnaDeviceName={dlna.deviceName}
            onOpenDlna={() => {
              dlna.startScan();
              setActiveSheet('dlna');
            }}
            maConnected={Boolean(maPlayerName)}
            maPlayerName={maPlayerName}
            onOpenMusicAssistant={() => setActiveSheet('music_assistant')}
            sleepActive={sleep.active}
            sleepRemainingSec={sleep.remainingSec}
            themeName={themeName}
            formatLabel={streamFormatLabel}
            onOpenSleep={() => setActiveSheet('sleep')}
            onOpenThemes={() => setActiveSheet('themes')}
            onOpenFormat={() => setActiveSheet('format')}
            onOpenAbout={() => setActiveSheet('about')}
            onOpenLicenses={() => setActiveSheet('licenses')}
            tvFocusIndex={tvFocus ? sheetIndex : null}
          />
        ) : null}
        {activeSheet === 'sleep' ? (
          <SleepDrawer
            active={sleep.active}
            armedMinutes={sleep.armedMinutes}
            remainingSec={sleep.remainingSec}
            onStart={sleep.start}
            onCancel={sleep.cancel}
            tvFocusIndex={tvFocus ? sheetIndex : null}
          />
        ) : null}
        {activeSheet === 'format' ? (
          <FormatDrawer
            options={streamFormat.options}
            selected={streamFormat.format}
            onSelect={streamFormat.setFormat}
            tvFocusIndex={tvFocus ? sheetIndex : null}
          />
        ) : null}
        {activeSheet === 'themes' ? <ThemesDrawer tvFocusIndex={tvFocus ? sheetIndex : null} /> : null}
        {activeSheet === 'lyrics' ? (
          <LyricsDrawer
            shown={lyricsPref.shown}
            onToggle={lyricsPref.toggle}
            track={lyricsTrack}
            fits={lyricsFit}
          />
        ) : null}
        {activeSheet === 'dlna' ? (
          <DlnaDrawer
            devices={dlna.devices}
            connected={dlna.connected}
            activeDeviceName={dlna.deviceName}
            onScan={dlna.startScan}
            onConnect={dlna.connectDevice}
            onDisconnect={dlna.disconnect}
            onAddManualIp={dlna.addManualDevice}
            onBack={() => setActiveSheet('panel')}
          />
        ) : null}
        {activeSheet === 'music_assistant' ? (
          <MusicAssistantDrawer
            radioStreamUrl={api ? api.streamUrl(streamFormat.format ?? 'flac') : null}
            stationName={stationName}
            activePlayerName={maPlayerName}
            onActivePlayerChange={setMaPlayerName}
            onPauseLocalRadio={stop}
            onBack={() => setActiveSheet('panel')}
          />
        ) : null}
        {activeSheet === 'about' ? (
          <AboutDrawer
            onAddStation={() => {
              setActiveSheet(null);
              router.push('/onboarding');
            }}
          />
        ) : null}
        {activeSheet === 'licenses' ? (
          <AboutDrawer
            initialShowLicenses
            onAddStation={() => {
              setActiveSheet(null);
              router.push('/onboarding');
            }}
          />
        ) : null}
      </Sheet>
    </View>
  );
}
