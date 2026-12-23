import {
  Check,
  ChevronLeft,
  Minus,
  Play,
  Plus,
  RefreshCw,
  Server,
  Speaker,
  Square,
  Volume2,
} from 'lucide-react-native';
import { useCallback, useEffect, useState } from 'react';
import { ActivityIndicator, Pressable, Text, TextInput, View } from 'react-native';
import {
  type DiscoveredMaServer,
  scanMusicAssistantServers,
} from '../../../modules/bitperfect-audio';
import {
  fetchMusicAssistantPlayers,
  loadMusicAssistantConfig,
  type MusicAssistantPlayer,
  type MusicAssistantServerConfig,
  playRadioOnMusicAssistant,
  saveMusicAssistantConfig,
  setMusicAssistantVolume,
  stopMusicAssistantPlayer,
} from '@/remote/musicAssistantClient';
import { useTheme } from '@/theme/ThemeContext';

export interface MusicAssistantDrawerProps {
  /** Live radio stream URL to send to the selected Music Assistant player. */
  radioStreamUrl: string | null;
  stationName?: string;
  activePlayerName: string | null;
  onActivePlayerChange: (playerName: string | null) => void;
  onPauseLocalRadio: () => void;
  onBack?: () => void;
}

export default function MusicAssistantDrawer({
  radioStreamUrl,
  stationName,
  activePlayerName,
  onActivePlayerChange,
  onPauseLocalRadio,
  onBack,
}: MusicAssistantDrawerProps) {
  const { colors } = useTheme();

  const [scanning, setScanning] = useState(false);
  const [discovered, setDiscovered] = useState<DiscoveredMaServer[]>([]);
  const [server, setServer] = useState<MusicAssistantServerConfig | null>(null);
  const [urlInput, setUrlInput] = useState('');
  const [tokenInput, setTokenInput] = useState('');

  const [players, setPlayers] = useState<MusicAssistantPlayer[]>([]);
  const [loadingPlayers, setLoadingPlayers] = useState(false);
  const [activePlayerId, setActivePlayerId] = useState<string | null>(null);
  const [busyPlayerId, setBusyPlayerId] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const connectAndLoadPlayers = useCallback(async (cfg: MusicAssistantServerConfig) => {
    setLoadingPlayers(true);
    setError(null);
    setNotice(null);
    try {
      const list = await fetchMusicAssistantPlayers(cfg);
      setServer(cfg);
      setPlayers(list);
      setUrlInput(cfg.url);
      setTokenInput(cfg.token ?? '');
      await saveMusicAssistantConfig(cfg);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not connect to Music Assistant server');
    } finally {
      setLoadingPlayers(false);
    }
  }, []);

  const handleScan = useCallback(async () => {
    setScanning(true);
    setError(null);
    try {
      const found = await scanMusicAssistantServers();
      setDiscovered(found);
      if (found.length === 0) {
        setNotice('No Music Assistant servers found via scan. You can enter the server IP/URL below.');
      } else {
        setNotice(`Found ${found.length} Music Assistant ${found.length === 1 ? 'server' : 'servers'}.`);
      }
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Network scan failed');
    } finally {
      setScanning(false);
    }
  }, []);

  useEffect(() => {
    void loadMusicAssistantConfig().then((saved) => {
      if (saved) {
        setUrlInput(saved.url);
        setTokenInput(saved.token ?? '');
        void connectAndLoadPlayers(saved);
      } else {
        void handleScan();
      }
    });
  }, [connectAndLoadPlayers, handleScan]);

  const handleManualConnect = async () => {
    const clean = urlInput.trim();
    if (!clean) {
      setError('Enter your Music Assistant IP or URL (e.g. http://192.168.1.50:8095).');
      return;
    }
    await connectAndLoadPlayers({
      url: clean,
      name: clean.replace(/^https?:\/\//, ''),
      token: tokenInput.trim() || undefined,
    });
  };

  const handlePlayOnPlayer = async (player: MusicAssistantPlayer) => {
    if (!server) return;
    if (!radioStreamUrl) {
      setError('No active online radio stream URL available.');
      return;
    }
    setBusyPlayerId(player.playerId);
    setError(null);
    setNotice(null);
    try {
      onPauseLocalRadio();
      await playRadioOnMusicAssistant(server, player.playerId, radioStreamUrl);
      setActivePlayerId(player.playerId);
      onActivePlayerChange(player.displayName);
      setNotice(`Playing ${stationName || 'Hebigat Radio'} on ${player.displayName}`);
      const refreshed = await fetchMusicAssistantPlayers(server).catch(() => null);
      if (refreshed) setPlayers(refreshed);
    } catch (e) {
      setError(e instanceof Error ? e.message : `Failed to play on ${player.displayName}`);
    } finally {
      setBusyPlayerId(null);
    }
  };

  const handleStopPlayer = async (player: MusicAssistantPlayer) => {
    if (!server) return;
    setBusyPlayerId(player.playerId);
    setError(null);
    try {
      await stopMusicAssistantPlayer(server, player.playerId);
      if (activePlayerId === player.playerId) {
        setActivePlayerId(null);
        onActivePlayerChange(null);
      }
      setNotice(`Stopped ${player.displayName}`);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Failed to stop player');
    } finally {
      setBusyPlayerId(null);
    }
  };

  const handleAdjustVolume = async (player: MusicAssistantPlayer, delta: number) => {
    if (!server) return;
    const nextVol = Math.max(0, Math.min(100, player.volumeLevel + delta));
    setPlayers((prev) =>
      prev.map((p) => (p.playerId === player.playerId ? { ...p, volumeLevel: nextVol } : p)),
    );
    try {
      await setMusicAssistantVolume(server, player.playerId, nextVol);
    } catch {
      // Ignore transient volume errors
    }
  };

  return (
    <View style={{ gap: 14 }}>
      {/* Header row */}
      <View className="flex-row items-center justify-between">
        {onBack ? (
          <Pressable
            onPress={onBack}
            hitSlop={8}
            className="flex-row items-center"
            style={{ gap: 4 }}
          >
            <ChevronLeft size={16} color={colors.accent} />
            <Text className="font-mono" style={{ fontSize: 11, color: colors.accent }}>
              Back to panel
            </Text>
          </Pressable>
        ) : (
          <View />
        )}

        <Pressable
          onPress={() => void handleScan()}
          disabled={scanning}
          hitSlop={8}
          className="flex-row items-center"
          style={{
            gap: 5,
            paddingHorizontal: 10,
            paddingVertical: 5,
            borderRadius: 6,
            borderWidth: 1,
            borderColor: colors.accent,
            backgroundColor: `${colors.accent}18`,
          }}
        >
          {scanning ? (
            <ActivityIndicator size="small" color={colors.accent} />
          ) : (
            <RefreshCw size={12} color={colors.accent} />
          )}
          <Text className="font-mono" style={{ fontSize: 10, color: colors.accent, fontWeight: '700' }}>
            {scanning ? 'SCANNING...' : 'SCAN SERVERS'}
          </Text>
        </Pressable>
      </View>

      {error ? (
        <Text className="font-mono" style={{ fontSize: 11, color: '#ef4444' }}>
          {error}
        </Text>
      ) : null}

      {notice ? (
        <Text className="font-mono" style={{ fontSize: 11, color: colors.accent }}>
          {notice}
        </Text>
      ) : null}

      {/* Discovered Music Assistant Servers */}
      {discovered.length > 0 ? (
        <View style={{ gap: 6 }}>
          <Text className="font-mono" style={{ fontSize: 9, letterSpacing: 2, color: colors.muted }}>
            DISCOVERED MUSIC ASSISTANT SERVERS
          </Text>
          {discovered.map((srv) => {
            const isConnected = server?.url.replace(/\/+$/, '') === srv.url.replace(/\/+$/, '');
            return (
              <Pressable
                key={srv.url}
                onPress={() =>
                  void connectAndLoadPlayers({
                    url: srv.url,
                    name: srv.name,
                    token: tokenInput.trim() || server?.token,
                  })
                }
                style={{
                  flexDirection: 'row',
                  alignItems: 'center',
                  gap: 10,
                  padding: 10,
                  borderRadius: 8,
                  borderWidth: 1,
                  borderColor: isConnected ? colors.accent : colors.softBorder,
                  backgroundColor: isConnected ? `${colors.accent}18` : `${colors.ink}06`,
                }}
              >
                <Server size={16} color={colors.accent} />
                <View style={{ flex: 1 }}>
                  <Text style={{ fontSize: 13, fontWeight: '600', color: colors.ink }}>
                    {srv.name}
                  </Text>
                  <Text className="font-mono" style={{ fontSize: 10, color: colors.muted }}>
                    {srv.url}
                  </Text>
                </View>
                {isConnected ? <Check size={15} color={colors.accent} /> : null}
              </Pressable>
            );
          })}
        </View>
      ) : null}

      {/* Manual Server URL & Optional Access Token */}
      <View
        style={{
          padding: 12,
          borderRadius: 10,
          borderWidth: 1,
          borderColor: colors.softBorder,
          backgroundColor: `${colors.ink}06`,
          gap: 8,
        }}
      >
        <Text className="font-mono" style={{ fontSize: 9, letterSpacing: 2, color: colors.muted }}>
          MUSIC ASSISTANT SERVER
        </Text>
        <TextInput
          value={urlInput}
          onChangeText={setUrlInput}
          autoCapitalize="none"
          placeholder="http://192.168.1.50:8095"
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
          value={tokenInput}
          onChangeText={setTokenInput}
          autoCapitalize="none"
          secureTextEntry
          placeholder="Access Token (optional, for MA 2.7+)"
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
        <Pressable
          onPress={() => void handleManualConnect()}
          disabled={loadingPlayers}
          style={{
            paddingVertical: 9,
            borderRadius: 8,
            alignItems: 'center',
            backgroundColor: colors.accent,
          }}
        >
          {loadingPlayers ? (
            <ActivityIndicator size="small" color="#000" />
          ) : (
            <Text className="font-mono" style={{ fontSize: 11, color: '#000', fontWeight: '700' }}>
              {server ? 'RECONNECT & REFRESH PLAYERS' : 'CONNECT TO SERVER'}
            </Text>
          )}
        </Pressable>
      </View>

      {/* Music Assistant Output Players (Where to play online radio) */}
      {server ? (
        <View style={{ gap: 8 }}>
          <View className="flex-row items-center justify-between">
            <Text className="font-mono" style={{ fontSize: 9, letterSpacing: 2, color: colors.muted }}>
              PLAY ONLINE RADIO ON ({players.length} OUTPUTS)
            </Text>
            {activePlayerName ? (
              <Text className="font-mono" style={{ fontSize: 9, color: colors.accent }}>
                → {activePlayerName}
              </Text>
            ) : null}
          </View>

          {players.length === 0 && !loadingPlayers ? (
            <Text style={{ color: colors.muted, fontSize: 12 }}>
              Connected, but no players were returned by Music Assistant.
            </Text>
          ) : null}

          {players.map((pl) => {
            const isSelected = activePlayerId === pl.playerId || activePlayerName === pl.displayName;
            const isBusy = busyPlayerId === pl.playerId;
            return (
              <View
                key={pl.playerId}
                style={{
                  padding: 11,
                  borderRadius: 10,
                  borderWidth: 1,
                  borderColor: isSelected ? colors.accent : colors.softBorder,
                  backgroundColor: isSelected ? `${colors.accent}18` : `${colors.ink}06`,
                  opacity: pl.available ? 1 : 0.45,
                  gap: 8,
                }}
              >
                <View style={{ flexDirection: 'row', alignItems: 'center', gap: 10 }}>
                  <Speaker size={17} color={isSelected ? colors.accent : colors.muted} />
                  <View style={{ flex: 1 }}>
                    <Text
                      numberOfLines={1}
                      style={{
                        fontSize: 13,
                        fontWeight: '700',
                        color: isSelected ? colors.accent : colors.ink,
                      }}
                    >
                      {pl.displayName}
                    </Text>
                    <Text className="font-mono" style={{ fontSize: 10, color: colors.muted }}>
                      {pl.available ? pl.state.toUpperCase() : 'OFFLINE'}
                      {pl.provider ? ` • ${pl.provider}` : ''}
                    </Text>
                  </View>

                  <View style={{ flexDirection: 'row', alignItems: 'center', gap: 6 }}>
                    <Pressable
                      onPress={() => void handlePlayOnPlayer(pl)}
                      disabled={!pl.available || isBusy}
                      style={{
                        flexDirection: 'row',
                        alignItems: 'center',
                        gap: 4,
                        paddingHorizontal: 10,
                        paddingVertical: 6,
                        borderRadius: 8,
                        backgroundColor: colors.accent,
                      }}
                    >
                      {isBusy ? (
                        <ActivityIndicator size="small" color="#000" />
                      ) : (
                        <Play size={12} color="#000" />
                      )}
                      <Text className="font-mono" style={{ fontSize: 9, color: '#000', fontWeight: '700' }}>
                        PLAY
                      </Text>
                    </Pressable>
                    {isSelected || pl.state === 'playing' ? (
                      <Pressable
                        onPress={() => void handleStopPlayer(pl)}
                        disabled={isBusy}
                        style={{
                          padding: 6,
                          borderRadius: 8,
                          backgroundColor: `${colors.ink}14`,
                        }}
                      >
                        <Square size={12} color={colors.ink} />
                      </Pressable>
                    ) : null}
                  </View>
                </View>

                {isSelected && pl.available ? (
                  <View style={{ flexDirection: 'row', alignItems: 'center', gap: 8, paddingTop: 4 }}>
                    <Volume2 size={13} color={colors.muted} />
                    <Pressable
                      onPress={() => void handleAdjustVolume(pl, -5)}
                      style={{ padding: 5, borderRadius: 6, backgroundColor: `${colors.ink}14` }}
                    >
                      <Minus size={12} color={colors.ink} />
                    </Pressable>
                    <Text className="font-mono" style={{ fontSize: 11, color: colors.ink, minWidth: 38, textAlign: 'center' }}>
                      {pl.volumeLevel}%
                    </Text>
                    <Pressable
                      onPress={() => void handleAdjustVolume(pl, 5)}
                      style={{ padding: 5, borderRadius: 6, backgroundColor: `${colors.ink}14` }}
                    >
                      <Plus size={12} color={colors.ink} />
                    </Pressable>
                  </View>
                ) : null}
              </View>
            );
          })}
        </View>
      ) : null}
    </View>
  );
}
