import * as Haptics from 'expo-haptics';
import { Captions, CaptionsOff, Coins, Heart } from 'lucide-react-native';
import { useMemo } from 'react';
import { Pressable, Text, useWindowDimensions, View } from 'react-native';
import {
  CoverStyleToggle,
  PlayingCassetteCover,
  SpinningCdCover,
  useCoverArtStyle,
} from './AnimatedMediaCover';
import DjThinkingLine from './DjThinkingLine';
import type { TrackLike } from '@/hooks/useTrackLike';
import { fmtTime } from '@/lib/format';
import { isDjTurn } from '@/lib/sessionFeed';
import type { NowPlayingTrack, SessionTurn } from '@/lib/types';
import { useTheme } from '@/theme/ThemeContext';

function buildMetaTokens(t: NowPlayingTrack | null): string[] {
  if (!t) return [];
  const tokens: string[] = [];
  if (t.genre) tokens.push(t.genre.toUpperCase());
  if (typeof t.bpm === 'number' && t.bpm > 0) tokens.push(`${Math.round(t.bpm)} BPM`);
  if (t.musicalKey) tokens.push(t.musicalKey);
  return tokens;
}

function buildMoodPhrase(t: NowPlayingTrack | null): string {
  if (!t) return '';
  const parts: string[] = [];
  if (Array.isArray(t.moods)) parts.push(...t.moods.slice(0, 2));
  if (t.energy) parts.push(`${t.energy} energy`);
  return parts.join(' · ').toUpperCase();
}

export interface CenterStageProps {
  nowPlaying: NowPlayingTrack | null;
  coverSrc: string | null;
  /** The Station login for the cover (StationApi.imageHeaders). */
  coverHeaders?: Record<string, string>;
  elapsed: number;
  /** Cumulative since-boot LLM token total (#449); null hides the ticker. */
  llmTokens: number | null;
  trackLike: TrackLike;
  feed: SessionTurn[];
  djLineOn: boolean;
  live: boolean;
  onOpenBooth: () => void;
  onOpenTimeline: () => void;
  /** This device's lyrics choice, for the button beside the heart: shown
   *  whenever the station offers lyrics, so they can be turned back on from
   *  where they were. Absent while the station has lyrics off. */
  lyrics?: { shown: boolean; onOpen: () => void } | null;
  /** Lyrics are showing below (StageLyrics), so the track info shrinks to one
   *  row: a 64px cover beside the clock, a one-line title and the artist. It
   *  drops the album, year, tags, token count, "Now playing" label and DJ
   *  line, as the Classic skin does on a phone. */
  compact?: boolean;
  /** Highlight the CD/Cassette toggle when focused via TV remote. */
  tvFocusedCover?: boolean;
}

export default function CenterStage({
  nowPlaying,
  coverSrc,
  coverHeaders,
  elapsed,
  llmTokens,
  trackLike,
  feed,
  djLineOn,
  live,
  onOpenBooth,
  onOpenTimeline,
  lyrics = null,
  compact = false,
  tvFocusedCover = false,
}: CenterStageProps) {
  const { colors } = useTheme();
  const [coverStyle, setCoverStyle] = useCoverArtStyle();
  const { width: winW, height: winH } = useWindowDimensions();
  const isWidescreenTv = winW > winH && winH < 660;
  const has = !!nowPlaying?.title;
  const duration = nowPlaying?.duration ?? 0;
  const subsonicId = nowPlaying?.subsonic_id ?? null;
  const metaTokens = buildMetaTokens(nowPlaying);
  const moodPhrase = buildMoodPhrase(nowPlaying);
  const hasMeta = metaTokens.length > 0 || moodPhrase.length > 0;

  const clock = has ? (duration ? `${fmtTime(elapsed)} / ${fmtTime(duration)}` : fmtTime(elapsed)) : '';
  // The compact row is plainly the track on air, and the label would push the
  // clock off a narrow phone.
  const caption = compact ? clock : `NOW PLAYING${clock ? ` — ${clock}` : ''}`;
  const LyricsIcon = lyrics?.shown ? Captions : CaptionsOff;

  const metaRow = (
    <View className="flex-row items-center" style={{ marginBottom: compact ? 4 : isWidescreenTv ? 6 : 12, gap: 5 }}>
      <Text className="font-mono text-muted" style={{ fontSize: 11, letterSpacing: 2 }}>
        {caption}
      </Text>
      {llmTokens != null && !compact ? (
        <View
          className="flex-row items-center"
          style={{ gap: 3 }}
          accessible
          accessibilityLabel={`${llmTokens.toLocaleString('en-US')} AI tokens generated`}
        >
          <Text className="font-mono text-muted" style={{ fontSize: 11 }}>·</Text>
          <Coins size={11} color={colors.muted} strokeWidth={1.75} />
          <Text className="font-mono text-muted" style={{ fontSize: 11 }}>
            {llmTokens.toLocaleString('en-US')}
          </Text>
        </View>
      ) : null}
      {trackLike.available ? (
        <Pressable
          onPress={() => {
            Haptics.selectionAsync().catch(() => {});
            void trackLike.like();
          }}
          disabled={trackLike.pending || trackLike.liked}
          hitSlop={12}
          accessibilityRole="button"
          accessibilityState={{ disabled: trackLike.pending || trackLike.liked, selected: trackLike.liked }}
          accessibilityLabel={trackLike.liked ? 'Liked' : 'Like this track'}
          className="flex-row items-center"
          style={{ gap: 3, opacity: trackLike.pending ? 0.6 : 1 }}
        >
          <Text className="font-mono text-muted" style={{ fontSize: 11 }}>·</Text>
          <Heart
            size={13}
            color={trackLike.liked ? colors.accent : colors.muted}
            fill={trackLike.liked ? colors.accent : 'none'}
            strokeWidth={1.75}
          />
          {trackLike.count > 0 ? (
            <Text
              className="font-mono"
              style={{ fontSize: 11, color: trackLike.liked ? colors.accent : colors.muted }}
            >
              {trackLike.count}
            </Text>
          ) : null}
        </Pressable>
      ) : null}
      {lyrics && has ? (
        <Pressable
          onPress={() => {
            Haptics.selectionAsync().catch(() => {});
            lyrics.onOpen();
          }}
          hitSlop={12}
          accessibilityRole="button"
          accessibilityLabel={lyrics.shown ? 'Lyrics settings' : 'Lyrics settings, lyrics hidden'}
          className="flex-row items-center"
          style={{ gap: 3 }}
        >
          <Text className="font-mono text-muted" style={{ fontSize: 11 }}>·</Text>
          <LyricsIcon size={14} color={lyrics.shown ? colors.ink : colors.muted} strokeWidth={1.75} />
        </Pressable>
      ) : null}
    </View>
  );

  if (compact && has) {
    return (
      <View className="px-5" style={{ gap: 8, paddingTop: 10 }}>
        <View className="flex-row items-center" style={{ gap: 12 }}>
          {coverStyle === 'cassette' ? (
            <PlayingCassetteCover
              uri={coverSrc}
              headers={coverHeaders}
              title={nowPlaying?.title}
              sideLabel="SIDE A • LIVE"
              live={live}
              width={126}
              height={82}
              compact
              onPress={onOpenTimeline}
            />
          ) : (
            <SpinningCdCover
              uri={coverSrc}
              headers={coverHeaders}
              live={live}
              size={72}
              onPress={onOpenTimeline}
            />
          )}
          <View style={{ flex: 1, minWidth: 0, gap: 4 }}>
            <CoverStyleToggle value={coverStyle} onChange={setCoverStyle} tvFocused={tvFocusedCover} />
            {metaRow}
            <Text
              className="font-display text-ink"
              style={{ fontSize: 19, lineHeight: 22 }}
              numberOfLines={1}
            >
              {nowPlaying?.title}
            </Text>
            <Text className="font-body-medium text-ink" style={{ fontSize: 13 }} numberOfLines={1}>
              {nowPlaying?.artist || 'Unknown artist'}
              {nowPlaying?.year ? `  ·  ${nowPlaying.year}` : ''}
            </Text>
          </View>
        </View>
      </View>
    );
  }

  if (isWidescreenTv) {
    return (
      <View className="flex-1 flex-row items-center px-8" style={{ gap: 24 }}>
        <View style={{ alignItems: 'center', gap: 10 }}>
          {coverStyle === 'cassette' ? (
            <PlayingCassetteCover
              uri={coverSrc}
              headers={coverHeaders}
              title={nowPlaying?.title}
              sideLabel="SIDE A • LIVE RADIO"
              live={live}
              width={216}
              height={138}
              onPress={onOpenTimeline}
            />
          ) : (
            <SpinningCdCover
              uri={coverSrc}
              headers={coverHeaders}
              live={live}
              size={144}
              onPress={onOpenTimeline}
            />
          )}
          <CoverStyleToggle value={coverStyle} onChange={setCoverStyle} tvFocused={tvFocusedCover} />
        </View>
        <View style={{ flex: 1, minWidth: 0, justifyContent: 'center' }}>
          {metaRow}
          {has ? (
            <>
              <Text className="font-display text-ink" style={{ fontSize: 28, lineHeight: 32 }} numberOfLines={2}>
                {nowPlaying?.title}
              </Text>
              <Text className="font-body-medium mt-1" style={{ fontSize: 16, color: colors.muted }} numberOfLines={1}>
                <Text style={{ color: colors.ink }}>{nowPlaying?.artist || 'Unknown artist'}</Text>
                {nowPlaying?.album ? `  ·  ${nowPlaying.album}` : ''}
                {nowPlaying?.year ? `  ·  ${nowPlaying.year}` : ''}
              </Text>
              {hasMeta ? (
                <Text
                  className="font-mono mt-1.5"
                  style={{ fontSize: 11, letterSpacing: 1.5, color: colors.muted }}
                  numberOfLines={1}
                >
                  {metaTokens.join(' · ')}
                  {moodPhrase ? (
                    <Text style={{ color: colors.accent }}>
                      {metaTokens.length > 0 ? ' · ' : ''}↳ {moodPhrase}
                    </Text>
                  ) : null}
                </Text>
              ) : null}
            </>
          ) : (
            <Text className="font-display text-muted" style={{ fontSize: 26, lineHeight: 30 }}>
              scanning the dial_
            </Text>
          )}
          {has ? (
            <DjThinkingLine
              feed={feed}
              enabled={djLineOn}
              currentTrackId={subsonicId}
              onOpenBooth={onOpenBooth}
            />
          ) : null}
        </View>
      </View>
    );
  }

  return (
    <View className="flex-1 justify-center px-5">
      <View style={{ alignItems: 'flex-start', gap: 10, marginBottom: 14 }}>
        <CoverStyleToggle value={coverStyle} onChange={setCoverStyle} tvFocused={tvFocusedCover} />
        {coverStyle === 'cassette' ? (
          <PlayingCassetteCover
            uri={coverSrc}
            headers={coverHeaders}
            title={nowPlaying?.title}
            sideLabel="SIDE A • LIVE RADIO"
            live={live}
            width={236}
            height={148}
            onPress={onOpenTimeline}
          />
        ) : (
          <SpinningCdCover
            uri={coverSrc}
            headers={coverHeaders}
            live={live}
            size={140}
            onPress={onOpenTimeline}
          />
        )}
      </View>

      {metaRow}

      {has ? (
        <>
          <Text className="font-display text-ink" style={{ fontSize: 26, lineHeight: 30 }}>
            {nowPlaying?.title}
          </Text>
          <Text className="font-body-medium mt-1" style={{ fontSize: 15, color: colors.muted }}>
            <Text style={{ color: colors.ink }}>{nowPlaying?.artist || 'Unknown artist'}</Text>
            {nowPlaying?.album ? `  ·  ${nowPlaying.album}` : ''}
            {nowPlaying?.year ? `  ·  ${nowPlaying.year}` : ''}
          </Text>
          {hasMeta ? (
            <Text
              className="font-mono mt-2"
              style={{ fontSize: 11, letterSpacing: 1.5, color: colors.muted }}
            >
              {metaTokens.join(' · ')}
              {moodPhrase ? (
                <Text style={{ color: colors.accent }}>
                  {metaTokens.length > 0 ? ' · ' : ''}↳ {moodPhrase}
                </Text>
              ) : null}
            </Text>
          ) : null}
        </>
      ) : (
        <Text className="font-display text-muted" style={{ fontSize: 26, lineHeight: 30 }}>
          scanning the dial_
        </Text>
      )}

      {has ? (
        <DjThinkingLine feed={feed} enabled={djLineOn} currentTrackId={subsonicId} onOpenBooth={onOpenBooth} />
      ) : null}
    </View>
  );
}
