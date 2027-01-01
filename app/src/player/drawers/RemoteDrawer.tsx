import {
  Check,
  ChevronLeft,
  Disc3,
  Download,
  Edit3,
  Folder,
  HardDrive,
  Heart,
  Info,
  ListMusic,
  Music,
  Plus,
  Search,
  Server,
  Star,
  Trash2,
} from 'lucide-react-native';
import { useCallback, useEffect, useState } from 'react';
import { ActivityIndicator, Alert, DeviceEventEmitter, Pressable, Text, TextInput, View } from 'react-native';
import {
  checkLocalFileExists,
  downloadHttpToMusic,
  downloadSmbToMusic,
  smbList,
} from '../../../modules/bitperfect-audio';
import { useBitPerfectPlayer } from '@/hooks/useBitPerfectPlayer';
import BitPerfectMiniPlayer from '@/player/BitPerfectMiniPlayer';
import TrackInfoModal from '@/player/TrackInfoModal';
import { loadLocalPlaylists, saveLocalPlaylists } from '@/remote/localPlaylistsStore';
import {
  getNavidromeAlbums,
  getNavidromeAlbumTracks,
  getNavidromePlaylists,
  getNavidromePlaylistTracks,
  type NavidromeAlbum,
  type NavidromePlaylist,
  pingNavidrome,
  searchNavidromeTracks,
} from '@/remote/navidromeClient';
import { loadRemoteServers, saveRemoteServers } from '@/remote/remoteStore';
import type {
  LocalPlaylistTrackRef,
  PlayableTrack,
  RemoteBrowserEntry,
  RemoteProtocol,
  RemoteServerProfile,
} from '@/remote/types';
import { listWebdavDirectory } from '@/remote/webdavClient';
import { useTheme } from '@/theme/ThemeContext';

const PROTOCOLS: { id: RemoteProtocol; label: string }[] = [
  { id: 'navidrome', label: 'Navidrome' },
  { id: 'smb', label: 'SMB' },
  { id: 'webdav', label: 'WebDAV' },
];

function formatDuration(ms?: number): string {
  if (!ms || ms <= 0) return '';
  const total = Math.floor(ms / 1000);
  const m = Math.floor(total / 60);
  const s = total % 60;
  return `${m}:${s.toString().padStart(2, '0')}`;
}

export default function RemoteDrawer({ tvActive = false }: { tvActive?: boolean }) {
  const { colors } = useTheme();
  const { playQueue, currentTrack, isTrackLiked } = useBitPerfectPlayer();

  const [servers, setServers] = useState<RemoteServerProfile[]>([]);
  const [selectedProtocol, setSelectedProtocol] = useState<RemoteProtocol>('navidrome');
  const [showAddForm, setShowAddForm] = useState(false);
  const [editingServerId, setEditingServerId] = useState<string | null>(null);
  const [tvIdx, setTvIdx] = useState(0);

  // Add server form state
  const [nameInput, setNameInput] = useState('');
  const [hostInput, setHostInput] = useState('');
  const [portInput, setPortInput] = useState('445');
  const [shareInput, setShareInput] = useState('');
  const [domainInput, setDomainInput] = useState('');
  const [userInput, setUserInput] = useState('');
  const [passInput, setPassInput] = useState('');

  // Active server browser state
  const [activeServer, setActiveServer] = useState<RemoteServerProfile | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  // Directory browser (SMB & WebDAV)
  const [currentPath, setCurrentPath] = useState('');
  const [entries, setEntries] = useState<RemoteBrowserEntry[]>([]);

  // Navidrome browser
  const [navSection, setNavSection] = useState<'albums' | 'playlists'>('albums');
  const [albums, setAlbums] = useState<NavidromeAlbum[]>([]);
  const [navPlaylists, setNavPlaylists] = useState<NavidromePlaylist[]>([]);
  const [selectedAlbum, setSelectedAlbum] = useState<NavidromeAlbum | null>(null);
  const [selectedNavPlaylist, setSelectedNavPlaylist] = useState<NavidromePlaylist | null>(null);
  const [navTracks, setNavTracks] = useState<PlayableTrack[]>([]);
  const [navSearch, setNavSearch] = useState('');

  // File info modal
  const [infoTrack, setInfoTrack] = useState<PlayableTrack | null>(null);

  // Download state per track id + playlist batch download
  const [downloadingIds, setDownloadingIds] = useState<Record<string, boolean>>({});
  const [downloadedIds, setDownloadedIds] = useState<Record<string, boolean>>({});
  const [downloadingPlaylist, setDownloadingPlaylist] = useState(false);
  const [downloadNotice, setDownloadNotice] = useState<string | null>(null);

  const performDownload = useCallback(
    async (
      track: PlayableTrack,
      fileName: string,
      conflictMode: 'overwrite' | 'copy',
    ) => {
      setDownloadingIds((prev) => ({ ...prev, [track.id]: true }));
      setDownloadNotice(null);
      setError(null);
      try {
        const result =
          track.source === 'smb' && track.smbSource
            ? await downloadSmbToMusic({
                ...track.smbSource,
                fileName,
                conflictMode,
              })
            : await downloadHttpToMusic({
                url: track.uri,
                fileName,
                headers: track.headers,
                conflictMode,
              });
        setDownloadedIds((prev) => ({ ...prev, [track.id]: true }));
        setDownloadNotice(`Saved "${result.fileName}" to ${result.folder}`);
        return result;
      } catch (e) {
        setError(e instanceof Error ? `Download failed: ${e.message}` : 'Download failed');
        return null;
      } finally {
        setDownloadingIds((prev) => ({ ...prev, [track.id]: false }));
      }
    },
    [],
  );

  const handleDownloadTrack = useCallback(
    async (track: PlayableTrack, suggestedFileName?: string) => {
      const ext = (track.formatLabel || suggestedFileName?.split('.').pop() || 'flac').toLowerCase();
      const baseName = suggestedFileName || `${track.artist} - ${track.title}.${ext}`;
      const check = await checkLocalFileExists(baseName);
      if (check.exists) {
        Alert.alert(
          'File Already Exists',
          `"${check.fileName}" already exists in Music/HebigatRadio. Overwrite it or save a new copy?`,
          [
            { text: 'Cancel', style: 'cancel' },
            {
              text: 'Save New Copy',
              onPress: () => {
                void performDownload(track, baseName, 'copy');
              },
            },
            {
              text: 'Overwrite',
              style: 'destructive',
              onPress: () => {
                void performDownload(track, baseName, 'overwrite');
              },
            },
          ],
        );
      } else {
        await performDownload(track, baseName, 'copy');
      }
    },
    [performDownload],
  );

  const runBatchPlaylistDownload = useCallback(
    async (
      playlist: NavidromePlaylist,
      tracksToDownload: PlayableTrack[],
      conflictMode: 'overwrite' | 'copy',
    ) => {
      if (!activeServer) return;
      setDownloadingPlaylist(true);
      setError(null);
      setDownloadNotice(`Downloading "${playlist.name}" (0/${tracksToDownload.length})...`);
      const localRefs: LocalPlaylistTrackRef[] = [];
      let okCount = 0;

      try {
        for (let i = 0; i < tracksToDownload.length; i++) {
          const tr = tracksToDownload[i];
          const ext = (tr.formatLabel || 'flac').toLowerCase();
          const baseName = `${tr.artist} - ${tr.title}.${ext}`;
          setDownloadNotice(`Downloading "${playlist.name}" (${i + 1}/${tracksToDownload.length})...`);
          const res = await performDownload(tr, baseName, conflictMode);
          if (res) {
            okCount++;
            localRefs.push({
              uri: res.uri,
              title: tr.title,
              artist: tr.artist,
              album: tr.album,
              artworkUrl: tr.artworkUrl,
              durationMs: tr.durationMs,
              fileName: res.fileName,
            });
          }
        }

        if (localRefs.length > 0) {
          const existing = await loadLocalPlaylists();
          const matchIdx = existing.findIndex(
            (p) =>
              (p.navidromeServerId === activeServer.id && p.navidromePlaylistId === playlist.id) ||
              p.name.toLowerCase() === playlist.name.toLowerCase(),
          );
          const updated = [...existing];
          if (matchIdx >= 0) {
            updated[matchIdx] = {
              ...updated[matchIdx],
              tracks: localRefs,
              navidromeServerId: activeServer.id,
              navidromePlaylistId: playlist.id,
              updatedAt: Date.now(),
            };
          } else {
            updated.unshift({
              id: `pl-nav-${playlist.id}-${Date.now()}`,
              name: playlist.name,
              tracks: localRefs,
              navidromeServerId: activeServer.id,
              navidromePlaylistId: playlist.id,
              updatedAt: Date.now(),
            });
          }
          await saveLocalPlaylists(updated);
        }
        setDownloadNotice(`Downloaded ${okCount}/${tracksToDownload.length} tracks & saved local playlist "${playlist.name}"`);
      } finally {
        setDownloadingPlaylist(false);
      }
    },
    [activeServer, performDownload],
  );

  const handleDownloadNavPlaylist = async () => {
    if (!selectedNavPlaylist || navTracks.length === 0) return;
    let existingCount = 0;
    for (const tr of navTracks) {
      const ext = (tr.formatLabel || 'flac').toLowerCase();
      const baseName = `${tr.artist} - ${tr.title}.${ext}`;
      const check = await checkLocalFileExists(baseName);
      if (check.exists) existingCount++;
    }
    if (existingCount > 0) {
      Alert.alert(
        'Existing Files Found',
        `${existingCount} of ${navTracks.length} files already exist in Music/HebigatRadio. How should duplicates be handled?`,
        [
          { text: 'Cancel', style: 'cancel' },
          {
            text: 'Save New Copies',
            onPress: () => {
              void runBatchPlaylistDownload(selectedNavPlaylist, navTracks, 'copy');
            },
          },
          {
            text: 'Overwrite Existing',
            style: 'destructive',
            onPress: () => {
              void runBatchPlaylistDownload(selectedNavPlaylist, navTracks, 'overwrite');
            },
          },
        ],
      );
    } else {
      await runBatchPlaylistDownload(selectedNavPlaylist, navTracks, 'copy');
    }
  };

  useEffect(() => {
    void loadRemoteServers().then(setServers);
  }, []);

  const persistServers = async (next: RemoteServerProfile[]) => {
    setServers(next);
    await saveRemoteServers(next);
  };

  const resetServerForm = () => {
    setEditingServerId(null);
    setNameInput('');
    setHostInput('');
    setPortInput('445');
    setShareInput('');
    setDomainInput('');
    setUserInput('');
    setPassInput('');
    setShowAddForm(false);
    setError(null);
  };

  const handleStartEditServer = (srv: RemoteServerProfile) => {
    setSelectedProtocol(srv.protocol);
    setEditingServerId(srv.id);
    setNameInput(srv.name);
    setHostInput(srv.hostOrUrl);
    setPortInput(String(srv.port ?? 445));
    setShareInput(srv.share ?? '');
    setDomainInput(srv.domain ?? '');
    setUserInput(srv.username ?? '');
    setPassInput(srv.password ?? '');
    setError(null);
    setShowAddForm(true);
  };

  const handleAddServer = async () => {
    const cleanHost = hostInput.trim();
    if (!cleanHost) {
      setError('Please enter a server URL or hostname/IP.');
      return;
    }
    if (selectedProtocol === 'smb' && !shareInput.trim()) {
      setError('Please enter an SMB share name (e.g. Music).');
      return;
    }

    const profile: RemoteServerProfile = {
      id: editingServerId || `${selectedProtocol}-${Date.now()}`,
      protocol: selectedProtocol,
      name: nameInput.trim() || cleanHost,
      hostOrUrl: cleanHost,
      port: selectedProtocol === 'smb' ? Number(portInput) || 445 : undefined,
      share: selectedProtocol === 'smb' ? shareInput.trim() : undefined,
      domain: selectedProtocol === 'smb' ? domainInput.trim() : undefined,
      username: userInput.trim(),
      password: passInput,
    };

    setError(null);
    if (editingServerId) {
      await persistServers(servers.map((s) => (s.id === editingServerId ? profile : s)));
    } else {
      await persistServers([...servers, profile]);
    }
    resetServerForm();
  };

  const handleDeleteServer = async (id: string) => {
    await persistServers(servers.filter((s) => s.id !== id));
    if (activeServer?.id === id) {
      setActiveServer(null);
    }
  };

  const openDirectory = useCallback(async (server: RemoteServerProfile, path: string) => {
    setLoading(true);
    setError(null);
    try {
      if (server.protocol === 'smb') {
        const list = await smbList({
          host: server.hostOrUrl,
          port: server.port ?? 445,
          share: server.share ?? '',
          path,
          username: server.username,
          password: server.password,
          domain: server.domain,
        });
        const mapped: RemoteBrowserEntry[] = list.map((item) => ({
          id: `smb:${server.id}:${item.path}`,
          name: item.name,
          path: item.path,
          isDirectory: item.isDirectory,
          size: item.size,
          mimeType: item.mimeType,
          track: item.isDirectory
            ? undefined
            : {
                id: `smb:${server.id}:${item.path}`,
                title: item.name.replace(/\.[^.]+$/, ''),
                artist: server.name,
                album: path.split(/[\\/]/).pop() || server.share || 'SMB Share',
                uri: item.path,
                fileSize: item.size,
                mimeType: item.mimeType,
                formatLabel: item.name.split('.').pop()?.toUpperCase(),
                filePath: `//${server.hostOrUrl}/${server.share}/${item.path}`,
                source: 'smb',
                smbSource: {
                  host: server.hostOrUrl,
                  port: server.port ?? 445,
                  share: server.share ?? '',
                  filePath: item.path,
                  username: server.username,
                  password: server.password,
                  domain: server.domain,
                },
              },
        }));
        setCurrentPath(path);
        setEntries(mapped);
      } else if (server.protocol === 'webdav') {
        const list = await listWebdavDirectory(server, path);
        setCurrentPath(path);
        setEntries(list);
      }
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not browse remote directory');
    } finally {
      setLoading(false);
    }
  }, []);

  const openServer = async (server: RemoteServerProfile) => {
    setActiveServer(server);
    setError(null);
    setDownloadNotice(null);
    setEntries([]);
    setAlbums([]);
    setNavPlaylists([]);
    setSelectedAlbum(null);
    setSelectedNavPlaylist(null);
    setNavTracks([]);
    setCurrentPath('');

    if (server.protocol === 'navidrome') {
      setLoading(true);
      try {
        await pingNavidrome(server);
        const [albumList, plList] = await Promise.all([
          getNavidromeAlbums(server, 'newest', 40),
          getNavidromePlaylists(server).catch(() => []),
        ]);
        setAlbums(albumList);
        setNavPlaylists(plList);
      } catch (e) {
        setError(e instanceof Error ? e.message : 'Could not connect to Navidrome');
      } finally {
        setLoading(false);
      }
    } else {
      await openDirectory(server, '');
    }
  };

  const handleOpenAlbum = async (album: NavidromeAlbum) => {
    if (!activeServer) return;
    setSelectedAlbum(album);
    setSelectedNavPlaylist(null);
    setLoading(true);
    setError(null);
    try {
      const tracks = await getNavidromeAlbumTracks(activeServer, album.id);
      setNavTracks(tracks);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Failed to load album tracks');
    } finally {
      setLoading(false);
    }
  };

  const handleOpenNavPlaylist = async (pl: NavidromePlaylist) => {
    if (!activeServer) return;
    setSelectedNavPlaylist(pl);
    setSelectedAlbum(null);
    setLoading(true);
    setError(null);
    try {
      const tracks = await getNavidromePlaylistTracks(activeServer, pl.id);
      setNavTracks(tracks);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Failed to load playlist tracks');
    } finally {
      setLoading(false);
    }
  };

  const handleNavSearch = async () => {
    if (!activeServer || !navSearch.trim()) return;
    setSelectedAlbum({ id: '__search__', name: `Search: "${navSearch.trim()}"`, artist: activeServer.name, songCount: 0 });
    setSelectedNavPlaylist(null);
    setLoading(true);
    setError(null);
    try {
      const tracks = await searchNavidromeTracks(activeServer, navSearch.trim());
      setNavTracks(tracks);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Search failed');
    } finally {
      setLoading(false);
    }
  };

  const goParentDir = () => {
    if (!activeServer) return;
    if (!currentPath) {
      setActiveServer(null);
      return;
    }
    const sep = activeServer.protocol === 'smb' ? '\\' : '/';
    const parts = currentPath.split(/[\\/]/).filter(Boolean);
    parts.pop();
    void openDirectory(activeServer, parts.join(sep));
  };

  const filteredServers = servers.filter((s) => s.protocol === selectedProtocol);
  const showingNavTrackList = Boolean(selectedAlbum || selectedNavPlaylist);

  // Fire TV Stick / Android TV D-Pad navigation inside Remote tab
  useEffect(() => {
    setTvIdx(0);
  }, [activeServer?.id, selectedProtocol, navSection, selectedAlbum?.id, selectedNavPlaylist?.id, currentPath, tvActive]);

  useEffect(() => {
    if (!tvActive) return;
    const sub = DeviceEventEmitter.addListener('HebigatTvContentKey', (key: string) => {
      const listLen = !activeServer
        ? filteredServers.length
        : activeServer.protocol === 'navidrome'
          ? showingNavTrackList
            ? navTracks.length
            : navSection === 'albums'
              ? albums.length
              : navPlaylists.length
          : entries.length;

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
        if (!activeServer) {
          const pIdx = PROTOCOLS.findIndex((p) => p.id === selectedProtocol);
          if (pIdx > 0) setSelectedProtocol(PROTOCOLS[pIdx - 1].id);
        } else if (activeServer.protocol === 'navidrome') {
          if (showingNavTrackList) {
            setSelectedAlbum(null);
            setSelectedNavPlaylist(null);
            setNavTracks([]);
          } else if (navSection === 'playlists') {
            setNavSection('albums');
          } else {
            setActiveServer(null);
          }
        } else {
          goParentDir();
        }
      } else if (key === 'RIGHT') {
        if (!activeServer) {
          const pIdx = PROTOCOLS.findIndex((p) => p.id === selectedProtocol);
          if (pIdx < PROTOCOLS.length - 1) setSelectedProtocol(PROTOCOLS[pIdx + 1].id);
        } else if (activeServer.protocol === 'navidrome' && !showingNavTrackList && navSection === 'albums') {
          setNavSection('playlists');
        }
      } else if (key === 'SELECT') {
        if (!activeServer) {
          const srv = filteredServers[tvIdx];
          if (srv) void openServer(srv);
        } else if (activeServer.protocol === 'navidrome') {
          if (showingNavTrackList) {
            if (tvIdx >= 0 && tvIdx < navTracks.length) void playQueue(navTracks, tvIdx);
          } else if (navSection === 'albums') {
            const alb = albums[tvIdx];
            if (alb) void handleOpenAlbum(alb);
          } else {
            const pl = navPlaylists[tvIdx];
            if (pl) void handleOpenNavPlaylist(pl);
          }
        } else {
          const entry = entries[tvIdx];
          if (entry) {
            if (entry.isDirectory) {
              void openDirectory(activeServer, entry.path);
            } else if (entry.track) {
              const fileTracks = entries
                .filter((e) => !e.isDirectory && e.track)
                .map((e) => e.track!);
              const idx = fileTracks.findIndex((t) => t.id === entry.track!.id);
              void playQueue(fileTracks, Math.max(0, idx));
            }
          }
        }
      }
    });
    return () => sub.remove();
  }, [
    tvActive,
    tvIdx,
    activeServer,
    selectedProtocol,
    filteredServers,
    showingNavTrackList,
    navSection,
    navTracks,
    albums,
    navPlaylists,
    entries,
    playQueue,
    openDirectory,
  ]);

  return (
    <View style={{ gap: 12 }}>
      <BitPerfectMiniPlayer />

      {activeServer ? (
        <View style={{ gap: 10 }}>
          {/* Browser Header */}
          <View style={{ flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' }}>
            <Pressable
              onPress={() => {
                if (activeServer.protocol === 'navidrome' && showingNavTrackList) {
                  setSelectedAlbum(null);
                  setSelectedNavPlaylist(null);
                  setNavTracks([]);
                } else if (activeServer.protocol !== 'navidrome' && currentPath) {
                  goParentDir();
                } else {
                  setActiveServer(null);
                }
              }}
              style={{ flexDirection: 'row', alignItems: 'center', gap: 4 }}
            >
              <ChevronLeft size={16} color={colors.accent} />
              <Text className="font-mono" style={{ fontSize: 11, color: colors.accent }}>
                {activeServer.protocol === 'navidrome' && showingNavTrackList
                  ? selectedNavPlaylist
                    ? 'Playlists'
                    : 'Albums'
                  : currentPath
                    ? 'Up folder'
                    : 'Servers'}
              </Text>
            </Pressable>
            <Text className="font-mono" numberOfLines={1} style={{ fontSize: 10, color: colors.muted }}>
              {activeServer.protocol.toUpperCase()} • {activeServer.name}
            </Text>
          </View>

          {error ? (
            <Text className="font-mono" style={{ fontSize: 11, color: '#ef4444' }}>
              {error}
            </Text>
          ) : null}

          {downloadNotice ? (
            <Text className="font-mono" style={{ fontSize: 11, color: colors.accent }}>
              ✓ {downloadNotice}
            </Text>
          ) : null}

          {loading ? (
            <View style={{ paddingVertical: 24, alignItems: 'center' }}>
              <ActivityIndicator color={colors.accent} />
            </View>
          ) : null}

          {/* NAVIDROME VIEW */}
          {activeServer.protocol === 'navidrome' && !loading ? (
            showingNavTrackList ? (
              <View style={{ gap: 8 }}>
                <View style={{ flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', gap: 8 }}>
                  <Text style={{ fontSize: 15, fontWeight: '700', color: colors.ink, flex: 1 }} numberOfLines={1}>
                    {selectedNavPlaylist?.name || selectedAlbum?.name}
                  </Text>
                  {selectedNavPlaylist ? (
                    <Pressable
                      onPress={() => void handleDownloadNavPlaylist()}
                      disabled={downloadingPlaylist || navTracks.length === 0}
                      style={{
                        flexDirection: 'row',
                        alignItems: 'center',
                        gap: 5,
                        paddingHorizontal: 10,
                        paddingVertical: 6,
                        borderRadius: 8,
                        backgroundColor: colors.accent,
                        opacity: downloadingPlaylist || navTracks.length === 0 ? 0.55 : 1,
                      }}
                    >
                      {downloadingPlaylist ? (
                        <ActivityIndicator size="small" color="#000" />
                      ) : (
                        <Download size={13} color="#000" />
                      )}
                      <Text className="font-mono" style={{ fontSize: 9, color: '#000', fontWeight: '700' }}>
                        DOWNLOAD PLAYLIST
                      </Text>
                    </Pressable>
                  ) : null}
                </View>

                {navTracks.map((track, idx) => {
                  const isCurrent = currentTrack?.id === track.id;
                  const isTvFocused = tvActive && showingNavTrackList && tvIdx === idx;
                  const liked = isTrackLiked(track);
                  return (
                    <Pressable
                      key={track.id}
                      onPress={() => void playQueue(navTracks, idx)}
                      style={{
                        flexDirection: 'row',
                        alignItems: 'center',
                        gap: 8,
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
                          {track.title}
                        </Text>
                        <Text numberOfLines={1} style={{ fontSize: 11, color: colors.muted }}>
                          {track.artist}
                          {track.year ? ` • ${track.year}` : ''}
                          {track.formatLabel ? ` • ${track.formatLabel}` : ''}
                          {track.durationMs ? ` • ${formatDuration(track.durationMs)}` : ''}
                        </Text>
                      </View>
                      <View style={{ flexDirection: 'row', alignItems: 'center', gap: 5 }}>
                        {liked ? (
                          <Heart size={12} color={colors.accent} fill={colors.accent} />
                        ) : null}
                        {track.userRating && track.userRating > 0 ? (
                          <View style={{ flexDirection: 'row', alignItems: 'center', gap: 2 }}>
                            <Star size={10} color={colors.accent} fill={colors.accent} />
                            <Text className="font-mono" style={{ fontSize: 9, color: colors.accent }}>
                              {track.userRating}
                            </Text>
                          </View>
                        ) : null}
                        <Pressable
                          onPress={(e) => {
                            e.stopPropagation();
                            setInfoTrack(track);
                          }}
                          hitSlop={6}
                          style={{ padding: 5, borderRadius: 6, backgroundColor: `${colors.ink}10` }}
                        >
                          <Info size={13} color={colors.muted} />
                        </Pressable>
                        <Pressable
                          onPress={(e) => {
                            e.stopPropagation();
                            void handleDownloadTrack(track);
                          }}
                          disabled={Boolean(downloadingIds[track.id])}
                          hitSlop={6}
                          accessibilityRole="button"
                          accessibilityLabel={`Download ${track.title}`}
                          style={{ padding: 5, borderRadius: 6, backgroundColor: `${colors.ink}10` }}
                        >
                          {downloadingIds[track.id] ? (
                            <ActivityIndicator size="small" color={colors.accent} />
                          ) : downloadedIds[track.id] ? (
                            <Check size={13} color={colors.accent} />
                          ) : (
                            <Download size={13} color={colors.muted} />
                          )}
                        </Pressable>
                      </View>
                    </Pressable>
                  );
                })}
              </View>
            ) : (
              <View style={{ gap: 10 }}>
                {/* Navidrome Albums / Playlists Switcher */}
                <View style={{ flexDirection: 'row', gap: 8 }}>
                  {(['albums', 'playlists'] as const).map((sec) => {
                    const active = navSection === sec;
                    return (
                      <Pressable
                        key={sec}
                        onPress={() => setNavSection(sec)}
                        style={{
                          flex: 1,
                          paddingVertical: 7,
                          borderRadius: 8,
                          alignItems: 'center',
                          borderWidth: 1,
                          borderColor: active ? colors.accent : colors.softBorder,
                          backgroundColor: active ? `${colors.accent}20` : 'transparent',
                        }}
                      >
                        <Text
                          className="font-mono"
                          style={{
                            fontSize: 10,
                            color: active ? colors.accent : colors.muted,
                            fontWeight: active ? '700' : '400',
                          }}
                        >
                          {sec === 'albums' ? `ALBUMS (${albums.length})` : `PLAYLISTS (${navPlaylists.length})`}
                        </Text>
                      </Pressable>
                    );
                  })}
                </View>

                <View style={{ flexDirection: 'row', gap: 8 }}>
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
                    }}
                  >
                    <Search size={14} color={colors.muted} />
                    <TextInput
                      value={navSearch}
                      onChangeText={setNavSearch}
                      onSubmitEditing={() => void handleNavSearch()}
                      placeholder="Search Navidrome songs..."
                      placeholderTextColor={colors.muted}
                      style={{ flex: 1, color: colors.ink, fontSize: 13, padding: 0 }}
                    />
                  </View>
                  <Pressable
                    onPress={() => void handleNavSearch()}
                    style={{
                      paddingHorizontal: 12,
                      justifyContent: 'center',
                      borderRadius: 10,
                      backgroundColor: colors.accent,
                    }}
                  >
                    <Text className="font-mono" style={{ fontSize: 10, color: '#000', fontWeight: '700' }}>
                      GO
                    </Text>
                  </Pressable>
                </View>

                {navSection === 'albums' ? (
                  <View style={{ gap: 6 }}>
                    {albums.map((album, idx) => {
                      const isTvFocused = tvActive && !showingNavTrackList && navSection === 'albums' && tvIdx === idx;
                      return (
                      <Pressable
                        key={album.id}
                        onPress={() => void handleOpenAlbum(album)}
                        style={{
                          flexDirection: 'row',
                          alignItems: 'center',
                          gap: 10,
                          padding: 10,
                          borderRadius: 10,
                          borderWidth: isTvFocused ? 2 : 1,
                          borderColor: isTvFocused ? colors.accent : colors.softBorder,
                          backgroundColor: isTvFocused ? `${colors.accent}2E` : `${colors.ink}06`,
                        }}
                      >
                        <Music size={16} color={colors.accent} />
                        <View style={{ flex: 1 }}>
                          <Text numberOfLines={1} style={{ fontSize: 13, fontWeight: '600', color: colors.ink }}>
                            {album.name}
                          </Text>
                          <Text numberOfLines={1} style={{ fontSize: 11, color: colors.muted }}>
                            {album.artist} • {album.songCount} tracks
                          </Text>
                        </View>
                      </Pressable>
                      );
                    })}
                  </View>
                ) : (
                  <View style={{ gap: 6 }}>
                    {navPlaylists.length === 0 ? (
                      <Text style={{ color: colors.muted, fontSize: 12, paddingVertical: 14 }}>
                        No playlists found on this Navidrome server.
                      </Text>
                    ) : (
                      navPlaylists.map((pl, idx) => {
                        const isTvFocused = tvActive && !showingNavTrackList && navSection === 'playlists' && tvIdx === idx;
                        return (
                        <Pressable
                          key={pl.id}
                          onPress={() => void handleOpenNavPlaylist(pl)}
                          style={{
                            flexDirection: 'row',
                            alignItems: 'center',
                            gap: 10,
                            padding: 10,
                            borderRadius: 10,
                            borderWidth: isTvFocused ? 2 : 1,
                            borderColor: isTvFocused ? colors.accent : colors.softBorder,
                            backgroundColor: isTvFocused ? `${colors.accent}2E` : `${colors.ink}06`,
                          }}
                        >
                          <ListMusic size={16} color={colors.accent} />
                          <View style={{ flex: 1 }}>
                            <Text numberOfLines={1} style={{ fontSize: 13, fontWeight: '600', color: colors.ink }}>
                              {pl.name}
                            </Text>
                            <Text numberOfLines={1} style={{ fontSize: 11, color: colors.muted }}>
                              {pl.songCount} tracks
                            </Text>
                          </View>
                        </Pressable>
                        );
                      })
                    )}
                  </View>
                )}
              </View>
            )
          ) : null}

          {/* SMB & WEBDAV DIRECTORY VIEW */}
          {activeServer.protocol !== 'navidrome' && !loading ? (
            <View style={{ gap: 6 }}>
              <Text className="font-mono" numberOfLines={1} style={{ fontSize: 10, color: colors.muted }}>
                /{currentPath}
              </Text>
              {entries.length === 0 ? (
                <Text style={{ color: colors.muted, fontSize: 12, paddingVertical: 16 }}>
                  No folders or audio files found in this directory.
                </Text>
              ) : null}
              {entries.map((entry, idx) => {
                const isCurrent = entry.track && currentTrack?.id === entry.track.id;
                const isTvFocused = tvActive && activeServer !== null && activeServer.protocol !== 'navidrome' && tvIdx === idx;
                return (
                  <Pressable
                    key={entry.id}
                    onPress={() => {
                      if (entry.isDirectory) {
                        void openDirectory(activeServer, entry.path);
                      } else if (entry.track) {
                        const fileTracks = entries
                          .filter((e) => !e.isDirectory && e.track)
                          .map((e) => e.track!);
                        const idx = fileTracks.findIndex((t) => t.id === entry.track!.id);
                        void playQueue(fileTracks, Math.max(0, idx));
                      }
                    }}
                    style={{
                      flexDirection: 'row',
                      alignItems: 'center',
                      gap: 8,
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
                    {entry.isDirectory ? (
                      <Folder size={17} color={colors.accent} />
                    ) : (
                      <Disc3 size={17} color={isCurrent ? colors.accent : colors.muted} />
                    )}
                    <Text
                      numberOfLines={1}
                      style={{
                        flex: 1,
                        fontSize: 13,
                        color: isCurrent ? colors.accent : colors.ink,
                        fontWeight: entry.isDirectory || isCurrent ? '600' : '400',
                      }}
                    >
                      {entry.name}
                    </Text>
                    {!entry.isDirectory && entry.track ? (
                      <View style={{ flexDirection: 'row', alignItems: 'center', gap: 5 }}>
                        {isTrackLiked(entry.track) ? (
                          <Heart size={12} color={colors.accent} fill={colors.accent} />
                        ) : null}
                        <Text className="font-mono" style={{ fontSize: 9, color: colors.accent }}>
                          {entry.name.split('.').pop()?.toUpperCase() || ''}
                        </Text>
                        <Pressable
                          onPress={(e) => {
                            e.stopPropagation();
                            setInfoTrack(entry.track!);
                          }}
                          hitSlop={6}
                          style={{ padding: 5, borderRadius: 6, backgroundColor: `${colors.ink}10` }}
                        >
                          <Info size={13} color={colors.muted} />
                        </Pressable>
                        <Pressable
                          onPress={(e) => {
                            e.stopPropagation();
                            void handleDownloadTrack(entry.track!, entry.name);
                          }}
                          disabled={Boolean(downloadingIds[entry.track.id])}
                          hitSlop={6}
                          accessibilityRole="button"
                          accessibilityLabel={`Download ${entry.name}`}
                          style={{ padding: 5, borderRadius: 6, backgroundColor: `${colors.ink}10` }}
                        >
                          {downloadingIds[entry.track.id] ? (
                            <ActivityIndicator size="small" color={colors.accent} />
                          ) : downloadedIds[entry.track.id] ? (
                            <Check size={13} color={colors.accent} />
                          ) : (
                            <Download size={13} color={colors.muted} />
                          )}
                        </Pressable>
                      </View>
                    ) : null}
                  </Pressable>
                );
              })}
            </View>
          ) : null}
        </View>
      ) : (
        /* SERVER LIST & ADD FORM */
        <View style={{ gap: 12 }}>
          <View style={{ flexDirection: 'row', gap: 8 }}>
            {PROTOCOLS.map((p) => {
              const active = selectedProtocol === p.id;
              return (
                <Pressable
                  key={p.id}
                  onPress={() => {
                    setSelectedProtocol(p.id);
                    setError(null);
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
                    {p.label.toUpperCase()}
                  </Text>
                </Pressable>
              );
            })}
          </View>

          <Pressable
            onPress={() => {
              if (showAddForm) {
                resetServerForm();
              } else {
                setEditingServerId(null);
                setShowAddForm(true);
              }
            }}
            style={{
              flexDirection: 'row',
              alignItems: 'center',
              justifyContent: 'center',
              gap: 6,
              paddingVertical: 10,
              borderRadius: 10,
              borderWidth: 1,
              borderColor: colors.accent,
              backgroundColor: `${colors.accent}16`,
            }}
          >
            <Plus size={15} color={colors.accent} />
            <Text className="font-mono" style={{ fontSize: 11, color: colors.accent, fontWeight: '700' }}>
              {showAddForm
                ? editingServerId
                  ? 'CANCEL EDIT'
                  : 'CLOSE FORM'
                : `ADD ${selectedProtocol.toUpperCase()} SERVER`}
            </Text>
          </Pressable>

          {showAddForm ? (
            <View
              style={{
                padding: 12,
                borderRadius: 12,
                borderWidth: 1,
                borderColor: colors.softBorder,
                backgroundColor: `${colors.ink}08`,
                gap: 8,
              }}
            >
              <TextInput
                value={nameInput}
                onChangeText={setNameInput}
                placeholder="Display Name (e.g. Home NAS)"
                placeholderTextColor={colors.muted}
                style={{
                  borderWidth: 1,
                  borderColor: colors.softBorder,
                  borderRadius: 8,
                  paddingHorizontal: 10,
                  paddingVertical: 8,
                  color: colors.ink,
                  fontSize: 13,
                }}
              />
              <TextInput
                value={hostInput}
                onChangeText={setHostInput}
                autoCapitalize="none"
                placeholder={
                  selectedProtocol === 'smb'
                    ? 'Host / IP (e.g. 192.168.1.10)'
                    : selectedProtocol === 'webdav'
                      ? 'WebDAV URL (e.g. http://192.168.1.10:5005/music)'
                      : 'Navidrome URL (e.g. https://music.example.com)'
                }
                placeholderTextColor={colors.muted}
                style={{
                  borderWidth: 1,
                  borderColor: colors.softBorder,
                  borderRadius: 8,
                  paddingHorizontal: 10,
                  paddingVertical: 8,
                  color: colors.ink,
                  fontSize: 13,
                }}
              />

              {selectedProtocol === 'smb' ? (
                <View style={{ flexDirection: 'row', gap: 8 }}>
                  <TextInput
                    value={shareInput}
                    onChangeText={setShareInput}
                    autoCapitalize="none"
                    placeholder="Share (e.g. Music)"
                    placeholderTextColor={colors.muted}
                    style={{
                      flex: 2,
                      borderWidth: 1,
                      borderColor: colors.softBorder,
                      borderRadius: 8,
                      paddingHorizontal: 10,
                      paddingVertical: 8,
                      color: colors.ink,
                      fontSize: 13,
                    }}
                  />
                  <TextInput
                    value={portInput}
                    onChangeText={setPortInput}
                    keyboardType="numeric"
                    placeholder="445"
                    placeholderTextColor={colors.muted}
                    style={{
                      flex: 1,
                      borderWidth: 1,
                      borderColor: colors.softBorder,
                      borderRadius: 8,
                      paddingHorizontal: 10,
                      paddingVertical: 8,
                      color: colors.ink,
                      fontSize: 13,
                    }}
                  />
                </View>
              ) : null}

              <TextInput
                value={userInput}
                onChangeText={setUserInput}
                autoCapitalize="none"
                placeholder="Username (leave blank for guest/public)"
                placeholderTextColor={colors.muted}
                style={{
                  borderWidth: 1,
                  borderColor: colors.softBorder,
                  borderRadius: 8,
                  paddingHorizontal: 10,
                  paddingVertical: 8,
                  color: colors.ink,
                  fontSize: 13,
                }}
              />
              <TextInput
                value={passInput}
                onChangeText={setPassInput}
                secureTextEntry
                placeholder="Password"
                placeholderTextColor={colors.muted}
                style={{
                  borderWidth: 1,
                  borderColor: colors.softBorder,
                  borderRadius: 8,
                  paddingHorizontal: 10,
                  paddingVertical: 8,
                  color: colors.ink,
                  fontSize: 13,
                }}
              />

              {error ? (
                <Text className="font-mono" style={{ fontSize: 11, color: '#ef4444' }}>
                  {error}
                </Text>
              ) : null}

              <Pressable
                onPress={() => void handleAddServer()}
                style={{
                  paddingVertical: 10,
                  borderRadius: 8,
                  alignItems: 'center',
                  backgroundColor: colors.accent,
                }}
              >
                <Text className="font-mono" style={{ fontSize: 11, color: '#000', fontWeight: '700' }}>
                  {editingServerId ? 'UPDATE SERVER' : 'SAVE SERVER'}
                </Text>
              </Pressable>
            </View>
          ) : null}

          {filteredServers.length === 0 ? (
            <View style={{ paddingVertical: 24, alignItems: 'center', gap: 8 }}>
              <HardDrive size={26} color={colors.muted} />
              <Text style={{ color: colors.muted, fontSize: 13, textAlign: 'center' }}>
                No {selectedProtocol.toUpperCase()} servers saved yet. Tap "Add" above to connect.
              </Text>
            </View>
          ) : (
            <View style={{ gap: 8 }}>
              {filteredServers.map((srv, idx) => {
                const isTvFocused = tvActive && activeServer === null && tvIdx === idx;
                return (
                <View
                  key={srv.id}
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
                    onPress={() => void openServer(srv)}
                    style={{ flex: 1, flexDirection: 'row', alignItems: 'center', gap: 10 }}
                  >
                    <Server size={18} color={colors.accent} />
                    <View style={{ flex: 1 }}>
                      <Text numberOfLines={1} style={{ fontSize: 14, fontWeight: '600', color: colors.ink }}>
                        {srv.name}
                      </Text>
                      <Text numberOfLines={1} className="font-mono" style={{ fontSize: 10, color: colors.muted }}>
                        {srv.hostOrUrl}
                        {srv.share ? ` / ${srv.share}` : ''}
                      </Text>
                    </View>
                  </Pressable>
                  <Pressable onPress={() => handleStartEditServer(srv)} hitSlop={8} style={{ padding: 6 }}>
                    <Edit3 size={15} color={colors.accent} />
                  </Pressable>
                  <Pressable onPress={() => void handleDeleteServer(srv.id)} hitSlop={8} style={{ padding: 6 }}>
                    <Trash2 size={15} color={colors.muted} />
                  </Pressable>
                </View>
                );
              })}
            </View>
          )}
        </View>
      )}

      <TrackInfoModal track={infoTrack} onClose={() => setInfoTrack(null)} />
    </View>
  );
}
