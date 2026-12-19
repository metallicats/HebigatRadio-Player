import { X } from 'lucide-react-native';
import { useEffect, useState } from 'react';
import { ActivityIndicator, Modal, Pressable, ScrollView, StyleSheet, Text, View } from 'react-native';
import {
  type AudioFileMetadata,
  getFileMetadata,
} from '../../modules/bitperfect-audio';
import type { PlayableTrack } from '@/remote/types';
import { useTheme } from '@/theme/ThemeContext';

function formatBytes(bytes?: number | null): string | null {
  if (!bytes || bytes <= 0) return null;
  if (bytes >= 1024 * 1024) return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
  if (bytes >= 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${bytes} B`;
}

function formatRate(hz?: number | null): string | null {
  if (!hz || hz <= 0) return null;
  return hz % 1000 === 0 ? `${hz / 1000} kHz (${hz} Hz)` : `${(hz / 1000).toFixed(1)} kHz (${hz} Hz)`;
}

function formatDuration(ms?: number | null): string | null {
  if (!ms || ms <= 0) return null;
  const total = Math.floor(ms / 1000);
  const m = Math.floor(total / 60);
  const s = total % 60;
  return `${m}:${s.toString().padStart(2, '0')}`;
}

export interface TrackInfoModalProps {
  track: PlayableTrack | null;
  liveSpecs?: {
    sampleRate?: number;
    bitDepth?: number;
    channels?: number;
    mimeType?: string;
  };
  onClose: () => void;
}

export default function TrackInfoModal({ track, liveSpecs, onClose }: TrackInfoModalProps) {
  const { colors } = useTheme();
  const [meta, setMeta] = useState<AudioFileMetadata | null>(null);
  const [loading, setLoading] = useState(false);

  useEffect(() => {
    if (!track) {
      setMeta(null);
      return;
    }
    if (track.source === 'smb' && !track.uri.startsWith('http://')) {
      setMeta(null);
      return;
    }
    let cancelled = false;
    setLoading(true);
    setMeta(null);
    void getFileMetadata(track.uri, track.headers)
      .then((res) => {
        if (!cancelled) setMeta(res);
      })
      .catch(() => {})
      .finally(() => {
        if (!cancelled) setLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [track]);

  if (!track) return null;

  const sampleRate = meta?.sampleRate || track.sampleRate || liveSpecs?.sampleRate || null;
  const bitDepth = meta?.bitDepth || track.bitDepth || liveSpecs?.bitDepth || null;
  const bitrateKbps = meta?.bitrateKbps || track.bitrateKbps || null;
  const channels = meta?.channels || track.channels || liveSpecs?.channels || null;
  const codec = meta?.codec || meta?.mimeType || track.mimeType || liveSpecs?.mimeType || track.formatLabel || null;

  const rgTrackGain = meta?.replayGainTrackGain || track.replayGainTrackGain || null;
  const rgAlbumGain = meta?.replayGainAlbumGain || track.replayGainAlbumGain || null;
  const rgTrackPeak = meta?.replayGainTrackPeak || track.replayGainTrackPeak || null;
  const rgAlbumPeak = meta?.replayGainAlbumPeak || track.replayGainAlbumPeak || null;

  const rows: { label: string; value: string }[] = [];
  const push = (label: string, value?: string | number | null) => {
    if (value !== undefined && value !== null && String(value).trim() !== '') {
      rows.push({ label, value: String(value) });
    }
  };

  push('Title', meta?.title || track.title);
  push('Artist', meta?.artist || track.artist);
  push('Album', meta?.album || track.album);
  push('Album Artist', meta?.albumArtist);
  push('Genre', meta?.genre || track.genre);
  push('Year', meta?.year || track.year);
  push('Track #', meta?.trackNumber || track.trackNumber);
  push('Composer', meta?.composer);
  push('Codec / Format', codec);
  push('Sample Rate', formatRate(sampleRate));
  push('Bit Depth', bitDepth ? `${bitDepth}-bit` : null);
  push('Bitrate', bitrateKbps ? `${bitrateKbps} kbps` : null);
  push('Channels', channels ? `${channels} (${channels === 1 ? 'Mono' : channels === 2 ? 'Stereo' : `${channels}ch`})` : null);
  push('Duration', formatDuration(meta?.durationMs || track.durationMs));
  push('File Size', formatBytes(track.fileSize));
  push('ReplayGain Track Gain', rgTrackGain);
  push('ReplayGain Album Gain', rgAlbumGain);
  push('ReplayGain Track Peak', rgTrackPeak);
  push('ReplayGain Album Peak', rgAlbumPeak);
  if (!rgTrackGain && !rgAlbumGain && !rgTrackPeak && !rgAlbumPeak) {
    push('ReplayGain', 'Not tagged');
  }
  push('Source', track.source.toUpperCase());
  push('Path / URI', track.filePath || track.smbSource?.filePath || track.uri);

  return (
    <Modal visible transparent animationType="fade" onRequestClose={onClose}>
      <View
        style={{
          flex: 1,
          backgroundColor: 'rgba(0,0,0,0.68)',
          justifyContent: 'center',
          padding: 20,
        }}
      >
        {/* Sibling backdrop Pressable so it NEVER steals ScrollView gestures inside the modal */}
        <Pressable style={StyleSheet.absoluteFill} onPress={onClose} />

        <View
          style={{
            backgroundColor: colors.bg,
            borderRadius: 14,
            borderWidth: 1,
            borderColor: colors.softBorder,
            maxHeight: '82%',
            padding: 16,
            gap: 12,
          }}
        >
          <View style={{ flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' }}>
            <View style={{ flex: 1 }}>
              <Text className="font-mono" style={{ fontSize: 10, letterSpacing: 1, color: colors.accent }}>
                FILE INFO & MAPPED TAGS
              </Text>
              <Text numberOfLines={1} style={{ fontSize: 15, fontWeight: '700', color: colors.ink, marginTop: 2 }}>
                {track.title}
              </Text>
            </View>
            <Pressable onPress={onClose} hitSlop={10} style={{ padding: 6 }}>
              <X size={18} color={colors.muted} />
            </Pressable>
          </View>

          {loading ? (
            <View style={{ flexDirection: 'row', alignItems: 'center', gap: 8 }}>
              <ActivityIndicator size="small" color={colors.accent} />
              <Text className="font-mono" style={{ fontSize: 10, color: colors.muted }}>
                Reading embedded audio & ReplayGain tags...
              </Text>
            </View>
          ) : null}

          <ScrollView
            style={{ flexGrow: 0 }}
            contentContainerStyle={{ gap: 8, paddingBottom: 8 }}
            showsVerticalScrollIndicator
            nestedScrollEnabled
          >
            {rows.map((r) => (
              <View
                key={r.label}
                style={{
                  borderBottomWidth: 1,
                  borderBottomColor: colors.softBorder,
                  paddingBottom: 6,
                }}
              >
                <Text className="font-mono" style={{ fontSize: 9, color: colors.muted, letterSpacing: 0.6 }}>
                  {r.label.toUpperCase()}
                </Text>
                <Text style={{ fontSize: 12, color: colors.ink, marginTop: 2 }} selectable>
                  {r.value}
                </Text>
              </View>
            ))}
          </ScrollView>
        </View>
      </View>
    </Modal>
  );
}
