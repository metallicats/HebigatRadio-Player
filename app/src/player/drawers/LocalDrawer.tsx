import {
  ChevronLeft,
  CloudUpload,
  Disc3,
  Edit3,
  FolderOpen,
  Heart,
  Info,
  ListMusic,
  ListPlus,
  Play,
  Plus,
  RefreshCw,
  Search,
  Trash2,
  X,
} from 'lucide-react-native';
import { useCallback, useEffect, useMemo, useState } from 'react';
import {
  ActivityIndicator,
  Alert,
  DeviceEventEmitter,
  Modal,
  PermissionsAndroid,
  Platform,
  Pressable,
  ScrollView,
  Text,
  TextInput,
  View,
} from 'react-native';
import {
  deleteLocalFile,
  isBitPerfectNativeAvailable,
  type LocalTrack,
  scanLocalLibrary,
} from '../../../modules/bitperfect-audio';
import { useBitPerfectPlayer } from '@/hooks/useBitPerfectPlayer';
import BitPerfectMiniPlayer from '@/player/BitPerfectMiniPlayer';
import TrackInfoModal from '@/player/TrackInfoModal';
import { loadLocalPlaylists, saveLocalPlaylists } from '@/remote/localPlaylistsStore';
import { searchNavidromeTracks, syncPlaylistToNavidrome } from '@/remote/navidromeClient';
import { loadRemoteServers } from '@/remote/remoteStore';
import type { LocalPlaylist, PlayableTrack, RemoteServerProfile } from '@/remote/types';
import { useTheme } from '@/theme/ThemeContext';

function formatDuration(ms: number): string {
  if (!ms || ms <= 0) return '';
  const total = Math.floor(ms / 1000);
  const m = Math.floor(total / 60);
  const s = total % 60;
  return `${m}:${s.toString().padStart(2, '0')}`;
}

export default function LocalDrawer({ tvActive = false }: { tvActive?: boolean }) {
  const { colors } = useTheme();
  const { playQueue, currentTrack, status, stop, isTrackLiked } = useBitPerfectPlayer();

  const [subTab, setSubTab] = useState<'tracks' | 'playlists'>('tracks');
  const [tvIdx, setTvIdx] = useState(0);
  const [tracks, setTracks] = useState<LocalTrack[]>([]);
  const [loading, setLoading] = useState(false);
  const [permissionDenied, setPermissionDenied] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [query, setQuery] = useState('');

  // File info modal
  const [infoTrack, setInfoTrack] = useState<PlayableTrack | null>(null);

  // Local playlists state
  const [playlists, setPlaylists] = useState<LocalPlaylist[]>([]);
  const [selectedPlaylistId, setSelectedPlaylistId] = useState<string | null>(null);
  const [newPlaylistName, setNewPlaylistName] = useState('');
  const [renamingId, setRenamingId] = useState<string | null>(null);
  const [renameDraft, setRenameDraft] = useState('');
  const [addToPlaylistTrack, setAddToPlaylistTrack] = useState<LocalTrack | null>(null);
  const [showAddTracksModal, setShowAddTracksModal] = useState(false);

  // Navidrome sync state
  const [syncingPlaylist, setSyncingPlaylist] = useState(false);
  const [navServersModal, setNavServersModal] = useState<RemoteServerProfile[] | null>(null);

  const reloadPlaylists = useCallback(async () => {
    const loaded = await loadLocalPlaylists();
    setPlaylists(loaded);
  }, []);

  const persistPlaylists = useCallback(async (next: LocalPlaylist[]) => {
    setPlaylists(next);
    await saveLocalPlaylists(next);
  }, []);

  const requestAndScan = useCallback(async () => {
    if (Platform.OS !== 'android' || !isBitPerfectNativeAvailable) {
      setError('Bit-perfect local library scanner is available on Android builds.');
      return;
    }

    setLoading(true);
    setError(null);
    setPermissionDenied(false);
    try {
      const apiLevel = typeof Platform.Version === 'number' ? Platform.Version : Number(Platform.Version);
      const perm =
        apiLevel >= 33
          ? PermissionsAndroid.PERMISSIONS.READ_MEDIA_AUDIO
          : PermissionsAndroid.PERMISSIONS.READ_EXTERNAL_STORAGE;

      const granted = await PermissionsAndroid.request(perm, {
        title: 'Local Music Access',
        message: 'Hebigat Radio needs permission to scan local FLAC, WAV, and audio files on your device.',
        buttonPositive: 'Allow',
        buttonNegative: 'Cancel',
      });

      if (granted !== PermissionsAndroid.RESULTS.GRANTED) {
        setPermissionDenied(true);
        setLoading(false);
        return;
      }

      const found = await scanLocalLibrary();
      setTracks(found);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Failed to scan local library');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void requestAndScan();
    void reloadPlaylists();
  }, [requestAndScan, reloadPlaylists]);

  const filtered = useMemo(() => {
    const q = query.trim().toLowerCase();
    if (!q) return tracks;
    return tracks.filter(
      (t) =>
        t.title.toLowerCase().includes(q) ||
        t.artist.toLowerCase().includes(q) ||
        t.album.toLowerCase().includes(q) ||
        t.fileName.toLowerCase().includes(q),
    );
  }, [tracks, query]);

  const toPlayable = useCallback(
    (t: LocalTrack): PlayableTrack => ({
      id: `local:${t.id}`,
      title: t.title,
      artist: t.artist,
      album: t.album,
      year: t.year ?? undefined,
      uri: t.uri,
      artworkUrl: t.artworkUri ?? undefined,
      durationMs: t.durationMs,
      fileSize: t.size,
      mimeType: t.mimeType,
      filePath: t.folder ? `${t.folder}${t.fileName}` : t.fileName,
      formatLabel: t.fileName.split('.').pop()?.toUpperCase(),
      source: 'local',
    }),
    [],
  );

  const playableQueue: PlayableTrack[] = useMemo(
    () => filtered.map(toPlayable),
    [filtered, toPlayable],
  );

  const handleConfirmDeleteFile = (item: LocalTrack) => {
    Alert.alert(
      'Delete Local File?',
      `Permanently delete "${item.title}" (${item.fileName}) from device storage?`,
      [
        { text: 'Cancel', style: 'cancel' },
        {
          text: 'Delete',
          style: 'destructive',
          onPress: () => {
            void (async () => {
              setError(null);
              setNotice(null);
              if (currentTrack?.uri === item.uri) {
                stop();
              }
              const res = await deleteLocalFile(item.uri);
              if (res.deleted) {
                setTracks((prev) => prev.filter((t) => t.id !== item.id));
                // Remove from any local playlists referencing this URI
                const updatedPlaylists = playlists.map((pl) => ({
                  ...pl,
                  tracks: pl.tracks.filter((tr) => tr.uri !== item.uri),
                }));
                await persistPlaylists(updatedPlaylists);
                setNotice(`Deleted "${item.fileName}"`);
              } else {
                setError(res.error || 'Could not delete local file.');
              }
            })();
          },
        },
      ],
    );
  };

  const handleCreatePlaylist = async () => {
    const clean = newPlaylistName.trim();
    if (!clean) return;
    const pl: LocalPlaylist = {
      id: `pl-${Date.now()}`,
      name: clean,
      tracks: [],
      updatedAt: Date.now(),
    };
    await persistPlaylists([pl, ...playlists]);
    setNewPlaylistName('');
  };

  const handleDeletePlaylist = (pl: LocalPlaylist) => {
    Alert.alert('Delete Playlist?', `Remove local playlist "${pl.name}"? (Audio files on device will be kept.)`, [
      { text: 'Cancel', style: 'cancel' },
      {
        text: 'Delete',
        style: 'destructive',
        onPress: () => {
          void persistPlaylists(playlists.filter((p) => p.id !== pl.id));
          if (selectedPlaylistId === pl.id) setSelectedPlaylistId(null);
        },
      },
    ]);
  };

  const handleRenamePlaylist = async (plId: string) => {
    const clean = renameDraft.trim();
    if (!clean) {
      setRenamingId(null);
      return;
    }
    await persistPlaylists(
      playlists.map((p) => (p.id === plId ? { ...p, name: clean, updatedAt: Date.now() } : p)),
    );
    setRenamingId(null);
  };

  const handleAddTrackToPlaylist = async (plId: string, item: LocalTrack) => {
    const next = playlists.map((p) => {
      if (p.id !== plId) return p;
      if (p.tracks.some((tr) => tr.uri === item.uri)) return p;
      return {
        ...p,
        tracks: [
          ...p.tracks,
          {
            uri: item.uri,
            title: item.title,
            artist: item.artist,
            album: item.album,
            artworkUrl: item.artworkUri ?? undefined,
            durationMs: item.durationMs,
            fileName: item.fileName,
          },
        ],
        updatedAt: Date.now(),
      };
    });
    await persistPlaylists(next);
    setAddToPlaylistTrack(null);
    setNotice(`Added "${item.title}" to playlist`);
  };

  const handleRemoveTrackFromPlaylist = async (plId: string, trackUri: string) => {
    await persistPlaylists(
      playlists.map((p) =>
        p.id === plId
          ? { ...p, tracks: p.tracks.filter((tr) => tr.uri !== trackUri), updatedAt: Date.now() }
          : p,
      ),
    );
  };

  const selectedPlaylist = playlists.find((p) => p.id === selectedPlaylistId) ?? null;

  // Fire TV Stick / Android TV D-Pad navigation inside Local tab
  useEffect(() => {
    setTvIdx(0);
  }, [subTab, selectedPlaylistId, tvActive]);

  useEffect(() => {
    if (!tvActive) return;
    const sub = DeviceEventEmitter.addListener('HebigatTvContentKey', (key: string) => {
      const listLen =
        subTab === 'tracks'
          ? filtered.length
          : selectedPlaylist
            ? selectedPlaylist.tracks.length
            : playlists.length;

      if (key === 'UP') {
        if (tvIdx <= 0) {
          DeviceEventEmitter.emit('HebigatTvExitContent', 'tabs');
        } else {
          setTvIdx(tvIdx - 1);
        }
      } else if (key === 'DOWN') {
        if (listLen === 0 || tvIdx >= listLen - 1) {
          DeviceEventEmitter.emit('HebigatTvExitContent', 'power');
        } else {
          setTvIdx(tvIdx + 1);
        }
      } else if (key === 'LEFT') {
        if (selectedPlaylist) {
          setSelectedPlaylistId(null);
        } else if (subTab === 'playlists') {
          setSubTab('tracks');
        } else {
          DeviceEventEmitter.emit('HebigatTvExitContent', 'tabs');
        }
      } else if (key === 'RIGHT') {
        if (!selectedPlaylist && subTab === 'tracks') {
          setSubTab('playlists');
          void reloadPlaylists();
        }
      } else if (key === 'SELECT') {
        if (subTab === 'tracks') {
          if (tvIdx >= 0 && tvIdx < playableQueue.length) {
            void playQueue(playableQueue, tvIdx);
          }
        } else if (selectedPlaylist) {
          if (tvIdx >= 0 && tvIdx < selectedPlaylist.tracks.length) {
            const q: PlayableTrack[] = selectedPlaylist.tracks.map((tr, i) => ({
              id: `pl:${selectedPlaylist.id}:${i}:${tr.uri}`,
              title: tr.title,
              artist: tr.artist,
              album: tr.album,
              uri: tr.uri,
              artworkUrl: tr.artworkUrl,
              durationMs: tr.durationMs,
              source: 'local',
            }));
            void playQueue(q, tvIdx);
          }
        } else if (tvIdx >= 0 && tvIdx < playlists.length) {
          setSelectedPlaylistId(playlists[tvIdx].id);
        }
      }
    });
    return () => sub.remove();
  }, [tvActive, tvIdx, subTab, filtered.length, playableQueue, playQueue, selectedPlaylist, playlists, reloadPlaylists]);

  const startSyncToNavidrome = async () => {
    if (!selectedPlaylist) return;
    const allServers = await loadRemoteServers();
    const navServers = allServers.filter((s) => s.protocol === 'navidrome');
    if (navServers.length === 0) {
      setError('No Navidrome server configured. Add one in the Remote tab first.');
      return;
    }
    if (navServers.length === 1) {
      await executeSyncToNavidrome(selectedPlaylist, navServers[0]);
    } else {
      setNavServersModal(navServers);
    }
  };

  const executeSyncToNavidrome = async (pl: LocalPlaylist, server: RemoteServerProfile) => {
    setNavServersModal(null);
    setSyncingPlaylist(true);
    setError(null);
    setNotice(null);
    try {
      const matchedSongIds: string[] = [];
      for (const tr of pl.tracks) {
        const queryStr =
          tr.artist && tr.artist.toLowerCase() !== 'unknown artist'
            ? `${tr.artist} ${tr.title}`
            : tr.title;
        const results = await searchNavidromeTracks(server, queryStr);
        const exact =
          results.find((r) => r.title.toLowerCase() === tr.title.toLowerCase()) ?? results[0];
        if (exact?.remoteTrackId) {
          matchedSongIds.push(exact.remoteTrackId);
        }
      }
      if (matchedSongIds.length === 0) {
        throw new Error('None of the tracks in this playlist were found on Navidrome.');
      }
      const existingId =
        pl.navidromeServerId === server.id ? pl.navidromePlaylistId : undefined;
      const { playlistId } = await syncPlaylistToNavidrome(
        server,
        pl.name,
        matchedSongIds,
        existingId,
      );
      await persistPlaylists(
        playlists.map((p) =>
          p.id === pl.id
            ? { ...p, navidromeServerId: server.id, navidromePlaylistId: playlistId, updatedAt: Date.now() }
            : p,
        ),
      );
      setNotice(`Synced ${matchedSongIds.length}/${pl.tracks.length} tracks to ${server.name}`);
    } catch (e) {
      setError(e instanceof Error ? `Sync failed: ${e.message}` : 'Sync to Navidrome failed');
    } finally {
      setSyncingPlaylist(false);
    }
  };

  return (
    <View style={{ gap: 12 }}>
      <BitPerfectMiniPlayer />

      {/* Sub-tabs: TRACKS | PLAYLISTS */}
      <View style={{ flexDirection: 'row', gap: 8 }}>
        {(['tracks', 'playlists'] as const).map((tab) => {
          const active = subTab === tab;
          return (
            <Pressable
              key={tab}
              onPress={() => {
                setSubTab(tab);
                if (tab === 'playlists') void reloadPlaylists();
              }}
              style={{
                flex: 1,
                paddingVertical: 8,
                borderRadius: 8,
                alignItems: 'center',
                borderWidth: 1,
                borderColor: active ? colors.accent : colors.softBorder,
                backgroundColor: active ? `${colors.accent}22` : 'transparent',
              }}
            >
              <Text
                className="font-mono"
                style={{
                  fontSize: 11,
                  color: active ? colors.accent : colors.muted,
                  fontWeight: active ? '700' : '400',
                }}
              >
                {tab === 'tracks' ? `TRACKS (${tracks.length})` : `PLAYLISTS (${playlists.length})`}
              </Text>
            </Pressable>
          );
        })}
      </View>

      {error ? (
        <Text className="font-mono" style={{ fontSize: 11, color: '#ef4444' }}>
          {error}
        </Text>
      ) : null}

      {notice ? (
        <Text className="font-mono" style={{ fontSize: 11, color: colors.accent }}>
          ✓ {notice}
        </Text>
      ) : null}

      {/* TRACKS VIEW */}
      {subTab === 'tracks' ? (
        <View style={{ gap: 10 }}>
          <View style={{ flexDirection: 'row', alignItems: 'center', gap: 8 }}>
            <View
              style={{
                flex: 1,
                flexDirection: 'row',
                alignItems: 'center',
                gap: 8,
                paddingHorizontal: 10,
                paddingVertical: 8,
                borderRadius: 10,
                borderWidth: 1,
                borderColor: colors.softBorder,
                backgroundColor: `${colors.ink}08`,
              }}
            >
              <Search size={15} color={colors.muted} />
              <TextInput
                value={query}
                onChangeText={setQuery}
                placeholder="Filter local tracks, artists, albums..."
                placeholderTextColor={colors.muted}
                style={{ flex: 1, color: colors.ink, fontSize: 13, padding: 0 }}
              />
            </View>
            <Pressable
              onPress={() => void requestAndScan()}
              style={{
                padding: 10,
                borderRadius: 10,
                borderWidth: 1,
                borderColor: colors.softBorder,
                backgroundColor: `${colors.ink}08`,
              }}
            >
              {loading ? (
                <ActivityIndicator size="small" color={colors.accent} />
              ) : (
                <RefreshCw size={16} color={colors.ink} />
              )}
            </Pressable>
          </View>

          {permissionDenied ? (
            <View
              style={{
                padding: 16,
                borderRadius: 12,
                borderWidth: 1,
                borderColor: colors.softBorder,
                gap: 10,
              }}
            >
              <Text style={{ color: colors.ink, fontSize: 14, fontWeight: '600' }}>
                Storage Permission Required
              </Text>
              <Text style={{ color: colors.muted, fontSize: 12 }}>
                Grant audio media permission so Hebigat Radio can discover and play your local FLAC/WAV library bit-perfectly.
              </Text>
              <Pressable
                onPress={() => void requestAndScan()}
                style={{
                  alignSelf: 'flex-start',
                  paddingHorizontal: 14,
                  paddingVertical: 8,
                  borderRadius: 8,
                  backgroundColor: colors.accent,
                }}
              >
                <Text className="font-mono" style={{ fontSize: 11, color: '#000', fontWeight: '700' }}>
                  GRANT ACCESS
                </Text>
              </Pressable>
            </View>
          ) : null}

          {!loading && !permissionDenied && filtered.length === 0 ? (
            <View style={{ paddingVertical: 28, alignItems: 'center', gap: 8 }}>
              <FolderOpen size={28} color={colors.muted} />
              <Text style={{ color: colors.muted, fontSize: 13 }}>
                No local audio files found on this device.
              </Text>
            </View>
          ) : null}

          <View style={{ gap: 6 }}>
            {filtered.map((item, idx) => {
              const playable = playableQueue[idx];
              const isCurrent = currentTrack?.id === playable.id;
              const isTvFocused = tvActive && subTab === 'tracks' && tvIdx === idx;
              const ext = item.fileName.split('.').pop()?.toUpperCase() || 'AUDIO';
              return (
                <Pressable
                  key={item.id}
                  onPress={() => void playQueue(playableQueue, idx)}
                  style={{
                    flexDirection: 'row',
                    alignItems: 'center',
                    gap: 8,
                    paddingHorizontal: 10,
                    paddingVertical: 10,
                    borderRadius: 10,
                    borderWidth: isTvFocused ? 2 : 1,
                    borderColor: isTvFocused || isCurrent ? colors.accent : colors.softBorder,
                    backgroundColor: isTvFocused
                      ? `${colors.accent}2E`
                      : isCurrent
                        ? `${colors.accent}18`
                        : `${colors.ink}06`,
                  }}
                >
                  <Disc3 size={17} color={isCurrent ? colors.accent : colors.muted} />
                  <View style={{ flex: 1 }}>
                    <Text
                      numberOfLines={1}
                      style={{
                        fontSize: 13,
                        fontWeight: isCurrent ? '700' : '500',
                        color: isCurrent ? colors.accent : colors.ink,
                      }}
                    >
                      {item.title}
                    </Text>
                    <Text numberOfLines={1} style={{ fontSize: 11, color: colors.muted, marginTop: 2 }}>
                      {item.artist}
                      {item.year ? ` • ${item.year}` : ''} • {ext} {formatDuration(item.durationMs)}
                    </Text>
                  </View>
                  <View style={{ flexDirection: 'row', alignItems: 'center', gap: 4 }}>
                    {isTrackLiked(playable) ? (
                      <Heart size={12} color={colors.accent} fill={colors.accent} />
                    ) : null}
                    <Pressable
                      onPress={(e) => {
                        e.stopPropagation();
                        setInfoTrack(playable);
                      }}
                      hitSlop={6}
                      style={{ padding: 5, borderRadius: 6, backgroundColor: `${colors.ink}10` }}
                    >
                      <Info size={13} color={colors.muted} />
                    </Pressable>
                    <Pressable
                      onPress={(e) => {
                        e.stopPropagation();
                        setAddToPlaylistTrack(item);
                      }}
                      hitSlop={6}
                      style={{ padding: 5, borderRadius: 6, backgroundColor: `${colors.ink}10` }}
                    >
                      <ListPlus size={13} color={colors.muted} />
                    </Pressable>
                    <Pressable
                      onPress={(e) => {
                        e.stopPropagation();
                        handleConfirmDeleteFile(item);
                      }}
                      hitSlop={6}
                      style={{ padding: 5, borderRadius: 6, backgroundColor: `${colors.ink}10` }}
                    >
                      <Trash2 size={13} color="#ef4444" />
                    </Pressable>
                  </View>
                </Pressable>
              );
            })}
          </View>
        </View>
      ) : selectedPlaylist ? (
        /* SINGLE LOCAL PLAYLIST DETAIL & EDIT VIEW */
        <View style={{ gap: 10 }}>
          <View style={{ flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' }}>
            <Pressable
              onPress={() => setSelectedPlaylistId(null)}
              style={{ flexDirection: 'row', alignItems: 'center', gap: 4 }}
            >
              <ChevronLeft size={16} color={colors.accent} />
              <Text className="font-mono" style={{ fontSize: 11, color: colors.accent }}>
                All Playlists
              </Text>
            </Pressable>
            <Text className="font-mono" style={{ fontSize: 10, color: colors.muted }}>
              {selectedPlaylist.tracks.length} TRACKS
            </Text>
          </View>

          {renamingId === selectedPlaylist.id ? (
            <View style={{ flexDirection: 'row', gap: 8 }}>
              <TextInput
                value={renameDraft}
                onChangeText={setRenameDraft}
                placeholder="Playlist name"
                placeholderTextColor={colors.muted}
                style={{
                  flex: 1,
                  borderWidth: 1,
                  borderColor: colors.accent,
                  borderRadius: 8,
                  paddingHorizontal: 10,
                  paddingVertical: 6,
                  color: colors.ink,
                  fontSize: 14,
                }}
              />
              <Pressable
                onPress={() => void handleRenamePlaylist(selectedPlaylist.id)}
                style={{ paddingHorizontal: 12, justifyContent: 'center', borderRadius: 8, backgroundColor: colors.accent }}
              >
                <Text className="font-mono" style={{ fontSize: 10, color: '#000', fontWeight: '700' }}>
                  SAVE
                </Text>
              </Pressable>
            </View>
          ) : (
            <View style={{ flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' }}>
              <Text style={{ fontSize: 16, fontWeight: '700', color: colors.ink, flex: 1 }}>
                {selectedPlaylist.name}
              </Text>
              <Pressable
                onPress={() => {
                  setRenamingId(selectedPlaylist.id);
                  setRenameDraft(selectedPlaylist.name);
                }}
                hitSlop={8}
                style={{ padding: 6 }}
              >
                <Edit3 size={15} color={colors.muted} />
              </Pressable>
            </View>
          )}

          {/* Action buttons: Play All, Add Tracks, Sync to Navidrome */}
          <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 8 }}>
            <Pressable
              onPress={() => {
                const q: PlayableTrack[] = selectedPlaylist.tracks.map((tr, i) => ({
                  id: `pl:${selectedPlaylist.id}:${i}:${tr.uri}`,
                  title: tr.title,
                  artist: tr.artist,
                  album: tr.album,
                  uri: tr.uri,
                  artworkUrl: tr.artworkUrl,
                  durationMs: tr.durationMs,
                  source: 'local',
                }));
                if (q.length > 0) void playQueue(q, 0);
              }}
              disabled={selectedPlaylist.tracks.length === 0}
              style={{
                flexDirection: 'row',
                alignItems: 'center',
                gap: 6,
                paddingHorizontal: 12,
                paddingVertical: 8,
                borderRadius: 8,
                backgroundColor: colors.accent,
                opacity: selectedPlaylist.tracks.length === 0 ? 0.45 : 1,
              }}
            >
              <Play size={13} color="#000" />
              <Text className="font-mono" style={{ fontSize: 10, color: '#000', fontWeight: '700' }}>
                PLAY ALL
              </Text>
            </Pressable>

            <Pressable
              onPress={() => setShowAddTracksModal(true)}
              style={{
                flexDirection: 'row',
                alignItems: 'center',
                gap: 6,
                paddingHorizontal: 12,
                paddingVertical: 8,
                borderRadius: 8,
                borderWidth: 1,
                borderColor: colors.softBorder,
                backgroundColor: `${colors.ink}0A`,
              }}
            >
              <Plus size={13} color={colors.ink} />
              <Text className="font-mono" style={{ fontSize: 10, color: colors.ink }}>
                ADD TRACKS
              </Text>
            </Pressable>

            <Pressable
              onPress={() => void startSyncToNavidrome()}
              disabled={syncingPlaylist || selectedPlaylist.tracks.length === 0}
              style={{
                flexDirection: 'row',
                alignItems: 'center',
                gap: 6,
                paddingHorizontal: 12,
                paddingVertical: 8,
                borderRadius: 8,
                borderWidth: 1,
                borderColor: colors.accent,
                backgroundColor: `${colors.accent}18`,
                opacity: selectedPlaylist.tracks.length === 0 ? 0.45 : 1,
              }}
            >
              {syncingPlaylist ? (
                <ActivityIndicator size="small" color={colors.accent} />
              ) : (
                <CloudUpload size={13} color={colors.accent} />
              )}
              <Text className="font-mono" style={{ fontSize: 10, color: colors.accent, fontWeight: '700' }}>
                SYNC TO NAVIDROME
              </Text>
            </Pressable>
          </View>

          {selectedPlaylist.tracks.length === 0 ? (
            <Text style={{ color: colors.muted, fontSize: 12, paddingVertical: 14 }}>
              No tracks in this playlist yet. Tap "ADD TRACKS" above.
            </Text>
          ) : (
            <View style={{ gap: 6 }}>
              {selectedPlaylist.tracks.map((tr, idx) => {
                const plQueue: PlayableTrack[] = selectedPlaylist.tracks.map((t, i) => ({
                  id: `pl:${selectedPlaylist.id}:${i}:${t.uri}`,
                  title: t.title,
                  artist: t.artist,
                  album: t.album,
                  uri: t.uri,
                  artworkUrl: t.artworkUrl,
                  durationMs: t.durationMs,
                  source: 'local',
                }));
                const isCurrent = currentTrack?.uri === tr.uri;
                const isTvFocused = tvActive && subTab === 'playlists' && selectedPlaylist !== null && tvIdx === idx;
                return (
                  <Pressable
                    key={`${tr.uri}-${idx}`}
                    onPress={() => void playQueue(plQueue, idx)}
                    style={{
                      flexDirection: 'row',
                      alignItems: 'center',
                      gap: 10,
                      padding: 10,
                      borderRadius: 10,
                      borderWidth: isTvFocused ? 2 : 1,
                      borderColor: isTvFocused || isCurrent ? colors.accent : colors.softBorder,
                      backgroundColor: isTvFocused
                        ? `${colors.accent}2E`
                        : isCurrent
                          ? `${colors.accent}18`
                          : `${colors.ink}06`,
                    }}
                  >
                    <Disc3 size={16} color={isCurrent ? colors.accent : colors.muted} />
                    <View style={{ flex: 1 }}>
                      <Text numberOfLines={1} style={{ fontSize: 13, color: isCurrent ? colors.accent : colors.ink, fontWeight: '600' }}>
                        {tr.title}
                      </Text>
                      <Text numberOfLines={1} style={{ fontSize: 11, color: colors.muted }}>
                        {tr.artist}
                      </Text>
                    </View>
                    <Pressable
                      onPress={(e) => {
                        e.stopPropagation();
                        void handleRemoveTrackFromPlaylist(selectedPlaylist.id, tr.uri);
                      }}
                      hitSlop={8}
                      style={{ padding: 5 }}
                    >
                      <X size={14} color={colors.muted} />
                    </Pressable>
                  </Pressable>
                );
              })}
            </View>
          )}
        </View>
      ) : (
        /* LOCAL PLAYLISTS LIST & CREATE */
        <View style={{ gap: 10 }}>
          <View style={{ flexDirection: 'row', gap: 8 }}>
            <TextInput
              value={newPlaylistName}
              onChangeText={setNewPlaylistName}
              onSubmitEditing={() => void handleCreatePlaylist()}
              placeholder="New local playlist name..."
              placeholderTextColor={colors.muted}
              style={{
                flex: 1,
                borderWidth: 1,
                borderColor: colors.softBorder,
                borderRadius: 10,
                paddingHorizontal: 10,
                paddingVertical: 8,
                color: colors.ink,
                fontSize: 13,
              }}
            />
            <Pressable
              onPress={() => void handleCreatePlaylist()}
              style={{
                flexDirection: 'row',
                alignItems: 'center',
                gap: 4,
                paddingHorizontal: 12,
                borderRadius: 10,
                backgroundColor: colors.accent,
              }}
            >
              <Plus size={14} color="#000" />
              <Text className="font-mono" style={{ fontSize: 10, color: '#000', fontWeight: '700' }}>
                CREATE
              </Text>
            </Pressable>
          </View>

          {playlists.length === 0 ? (
            <View style={{ paddingVertical: 24, alignItems: 'center', gap: 8 }}>
              <ListMusic size={26} color={colors.muted} />
              <Text style={{ color: colors.muted, fontSize: 13, textAlign: 'center' }}>
                No local playlists yet. Create one above or download a Navidrome playlist from the Remote tab.
              </Text>
            </View>
          ) : (
            <View style={{ gap: 8 }}>
              {playlists.map((pl, idx) => {
                const isTvFocused = tvActive && subTab === 'playlists' && selectedPlaylist === null && tvIdx === idx;
                return (
                <View
                  key={pl.id}
                  style={{
                    flexDirection: 'row',
                    alignItems: 'center',
                    gap: 10,
                    padding: 12,
                    borderRadius: 10,
                    borderWidth: isTvFocused ? 2 : 1,
                    borderColor: isTvFocused ? colors.accent : colors.softBorder,
                    backgroundColor: isTvFocused ? `${colors.accent}2E` : `${colors.ink}06`,
                  }}
                >
                  <Pressable
                    onPress={() => setSelectedPlaylistId(pl.id)}
                    style={{ flex: 1, flexDirection: 'row', alignItems: 'center', gap: 10 }}
                  >
                    <ListMusic size={18} color={colors.accent} />
                    <View style={{ flex: 1 }}>
                      <Text numberOfLines={1} style={{ fontSize: 14, fontWeight: '600', color: colors.ink }}>
                        {pl.name}
                      </Text>
                      <Text className="font-mono" style={{ fontSize: 10, color: colors.muted }}>
                        {pl.tracks.length} {pl.tracks.length === 1 ? 'track' : 'tracks'}
                        {pl.navidromePlaylistId ? ' • Navidrome linked' : ''}
                      </Text>
                    </View>
                  </Pressable>
                  <Pressable onPress={() => handleDeletePlaylist(pl)} hitSlop={8} style={{ padding: 6 }}>
                    <Trash2 size={15} color={colors.muted} />
                  </Pressable>
                </View>
                );
              })}
            </View>
          )}
        </View>
      )}

      {/* Modal: Pick Playlist for a Track */}
      <Modal
        visible={addToPlaylistTrack !== null}
        transparent
        animationType="fade"
        onRequestClose={() => setAddToPlaylistTrack(null)}
      >
        <Pressable
          onPress={() => setAddToPlaylistTrack(null)}
          style={{ flex: 1, backgroundColor: 'rgba(0,0,0,0.65)', justifyContent: 'center', padding: 20 }}
        >
          <Pressable
            onPress={(e) => e.stopPropagation()}
            style={{
              backgroundColor: colors.bg,
              borderRadius: 12,
              borderWidth: 1,
              borderColor: colors.softBorder,
              padding: 16,
              gap: 10,
            }}
          >
            <Text className="font-mono" style={{ fontSize: 11, color: colors.accent }}>
              ADD TO LOCAL PLAYLIST
            </Text>
            {playlists.length === 0 ? (
              <Text style={{ color: colors.muted, fontSize: 12 }}>
                Create a playlist in the Playlists sub-tab first.
              </Text>
            ) : (
              playlists.map((pl) => (
                <Pressable
                  key={pl.id}
                  onPress={() => {
                    if (addToPlaylistTrack) void handleAddTrackToPlaylist(pl.id, addToPlaylistTrack);
                  }}
                  style={{
                    padding: 10,
                    borderRadius: 8,
                    borderWidth: 1,
                    borderColor: colors.softBorder,
                    backgroundColor: `${colors.ink}08`,
                  }}
                >
                  <Text style={{ color: colors.ink, fontSize: 13, fontWeight: '600' }}>{pl.name}</Text>
                </Pressable>
              ))
            )}
          </Pressable>
        </Pressable>
      </Modal>

      {/* Modal: Add Tracks into Selected Local Playlist */}
      <Modal
        visible={showAddTracksModal && selectedPlaylist !== null}
        transparent
        animationType="fade"
        onRequestClose={() => setShowAddTracksModal(false)}
      >
        <Pressable
          onPress={() => setShowAddTracksModal(false)}
          style={{ flex: 1, backgroundColor: 'rgba(0,0,0,0.65)', justifyContent: 'center', padding: 20 }}
        >
          <Pressable
            onPress={(e) => e.stopPropagation()}
            style={{
              backgroundColor: colors.bg,
              borderRadius: 12,
              borderWidth: 1,
              borderColor: colors.softBorder,
              maxHeight: '75%',
              padding: 16,
              gap: 10,
            }}
          >
            <View style={{ flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center' }}>
              <Text className="font-mono" style={{ fontSize: 11, color: colors.accent }}>
                ADD LOCAL TRACKS TO "{selectedPlaylist?.name}"
              </Text>
              <Pressable onPress={() => setShowAddTracksModal(false)}>
                <X size={16} color={colors.muted} />
              </Pressable>
            </View>
            <ScrollView contentContainerStyle={{ gap: 6 }}>
              {tracks.map((t) => {
                const already = selectedPlaylist?.tracks.some((tr) => tr.uri === t.uri);
                return (
                  <Pressable
                    key={t.id}
                    disabled={already}
                    onPress={() => {
                      if (selectedPlaylist) void handleAddTrackToPlaylist(selectedPlaylist.id, t);
                    }}
                    style={{
                      padding: 10,
                      borderRadius: 8,
                      borderWidth: 1,
                      borderColor: already ? colors.accent : colors.softBorder,
                      opacity: already ? 0.5 : 1,
                    }}
                  >
                    <Text numberOfLines={1} style={{ color: colors.ink, fontSize: 13 }}>
                      {t.title}
                    </Text>
                    <Text numberOfLines={1} style={{ color: colors.muted, fontSize: 11 }}>
                      {t.artist} {already ? '• Added' : ''}
                    </Text>
                  </Pressable>
                );
              })}
            </ScrollView>
          </Pressable>
        </Pressable>
      </Modal>

      {/* Modal: Pick Navidrome Server for Sync */}
      <Modal
        visible={navServersModal !== null}
        transparent
        animationType="fade"
        onRequestClose={() => setNavServersModal(null)}
      >
        <Pressable
          onPress={() => setNavServersModal(null)}
          style={{ flex: 1, backgroundColor: 'rgba(0,0,0,0.65)', justifyContent: 'center', padding: 20 }}
        >
          <Pressable
            onPress={(e) => e.stopPropagation()}
            style={{
              backgroundColor: colors.bg,
              borderRadius: 12,
              borderWidth: 1,
              borderColor: colors.softBorder,
              padding: 16,
              gap: 10,
            }}
          >
            <Text className="font-mono" style={{ fontSize: 11, color: colors.accent }}>
              SYNC PLAYLIST TO NAVIDROME SERVER
            </Text>
            {navServersModal?.map((srv) => (
              <Pressable
                key={srv.id}
                onPress={() => {
                  if (selectedPlaylist) void executeSyncToNavidrome(selectedPlaylist, srv);
                }}
                style={{
                  padding: 10,
                  borderRadius: 8,
                  borderWidth: 1,
                  borderColor: colors.softBorder,
                }}
              >
                <Text style={{ color: colors.ink, fontSize: 13, fontWeight: '600' }}>{srv.name}</Text>
                <Text className="font-mono" style={{ color: colors.muted, fontSize: 10 }}>
                  {srv.hostOrUrl}
                </Text>
              </Pressable>
            ))}
          </Pressable>
        </Pressable>
      </Modal>

      <TrackInfoModal track={infoTrack} onClose={() => setInfoTrack(null)} />
    </View>
  );
}
