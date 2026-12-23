// AirPlay, Cast and DLNA outputs.

import { AudioLines, ChevronRight, FileText, Info, MoonStar, Palette, Radio, Server } from 'lucide-react-native';
import type { ReactNode } from 'react';
import { Platform, Pressable, Text, View } from 'react-native';
import { CastButton } from 'react-native-google-cast';
import AirplayButton from '../../../modules/airplay-route-picker';
import { fmtTime } from '@/lib/format';
import { useTheme } from '@/theme/ThemeContext';

export interface BackPanelDrawerProps {
  castAvailable: boolean;
  /** Cast device name while a session is active, else null. */
  castingTo: string | null;
  dlnaConnected?: boolean;
  dlnaDeviceName?: string | null;
  onOpenDlna?: () => void;
  maConnected?: boolean;
  maPlayerName?: string | null;
  onOpenMusicAssistant?: () => void;
  sleepActive: boolean;
  sleepRemainingSec: number | null;
  themeName: string | null;
  /** Label of the current stream format pick, or null to hide the SIGNAL row
   *  when there is nothing to choose. */
  formatLabel: string | null;
  onOpenSleep: () => void;
  onOpenThemes: () => void;
  onOpenFormat: () => void;
  onOpenAbout: () => void;
  onOpenLicenses?: () => void;
  /** Active TV remote highlight row index (0..N-1). */
  tvFocusIndex?: number | null;
}

export default function BackPanelDrawer({
  castAvailable,
  castingTo,
  dlnaConnected,
  dlnaDeviceName,
  onOpenDlna,
  maConnected,
  maPlayerName,
  onOpenMusicAssistant,
  sleepActive,
  sleepRemainingSec,
  themeName,
  formatLabel,
  onOpenSleep,
  onOpenThemes,
  onOpenFormat,
  onOpenAbout,
  onOpenLicenses,
  tvFocusIndex = null,
}: BackPanelDrawerProps) {
  const { colors } = useTheme();
  let rowIdx = 0;
  const idxDlna = rowIdx++;
  const idxMa = rowIdx++;
  const idxSleep = rowIdx++;
  const idxFormat = formatLabel != null ? rowIdx++ : -1;
  const idxThemes = rowIdx++;
  const idxAbout = rowIdx++;
  const idxLicenses = onOpenLicenses ? rowIdx++ : -1;

  return (
    <View>
      <View style={{ marginBottom: 18 }}>
        <SectionLabel text="OUTPUT" />
        <View className="flex-row" style={{ gap: 12, marginTop: 8, flexWrap: 'wrap' }}>
          {Platform.OS === 'ios' ? (
            <Socket label="AIRPLAY" sub="HomePod · Apple TV">
              <AirplayButton
                tint={colors.ink}
                activeTint={colors.accent}
                style={{ width: 30, height: 30 }}
              />
            </Socket>
          ) : null}
          {castAvailable ? (
            <Socket
              label="CAST"
              sub={castingTo ? `→ ${castingTo}` : 'Chromecast · TV'}
              active={!!castingTo}
            >
              <CastButton
                style={{ width: 30, height: 30, tintColor: castingTo ? colors.accent : colors.ink }}
              />
            </Socket>
          ) : null}
          <Socket
            label="DLNA"
            sub={dlnaDeviceName ? `→ ${dlnaDeviceName}` : 'Denon · UPnP'}
            active={!!dlnaConnected}
            tvFocused={tvFocusIndex === idxDlna}
            onPress={onOpenDlna}
          >
            <Radio size={22} color={dlnaConnected || tvFocusIndex === idxDlna ? colors.accent : colors.ink} />
          </Socket>
          <Socket
            label="MUSIC ASST"
            sub={maPlayerName ? `→ ${maPlayerName}` : 'Scan Servers'}
            active={!!maConnected}
            tvFocused={tvFocusIndex === idxMa}
            onPress={onOpenMusicAssistant}
          >
            <Server size={22} color={maConnected || tvFocusIndex === idxMa ? colors.accent : colors.ink} />
          </Socket>
        </View>
      </View>

      <SectionLabel text="TIMER" />
      <PanelRow
        icon={<MoonStar size={18} color={sleepActive || tvFocusIndex === idxSleep ? colors.accent : colors.muted} />}
        title="Sleep timer"
        value={sleepActive ? `${fmtTime(sleepRemainingSec)} left` : 'Off'}
        valueAccent={sleepActive}
        tvFocused={tvFocusIndex === idxSleep}
        onPress={onOpenSleep}
      />

      {formatLabel != null ? (
        <>
          <View style={{ height: 14 }} />
          <SectionLabel text="SIGNAL" />
          <PanelRow
            icon={<AudioLines size={18} color={tvFocusIndex === idxFormat ? colors.accent : colors.muted} />}
            title="Stream format"
            value={formatLabel}
            tvFocused={tvFocusIndex === idxFormat}
            onPress={onOpenFormat}
          />
        </>
      ) : null}

      <View style={{ height: 14 }} />

      <SectionLabel text="FASCIA" />
      <PanelRow
        icon={<Palette size={18} color={tvFocusIndex === idxThemes ? colors.accent : colors.muted} />}
        title="Theme"
        value={themeName ?? 'Station default'}
        tvFocused={tvFocusIndex === idxThemes}
        onPress={onOpenThemes}
      />

      <View style={{ height: 14 }} />

      <SectionLabel text="ABOUT" />
      <PanelRow
        icon={<Info size={18} color={tvFocusIndex === idxAbout ? colors.accent : colors.muted} />}
        title="Hebigat Radio"
        value="Station & Info"
        tvFocused={tvFocusIndex === idxAbout}
        onPress={onOpenAbout}
      />
      {onOpenLicenses ? (
        <PanelRow
          icon={<FileText size={18} color={tvFocusIndex === idxLicenses ? colors.accent : colors.muted} />}
          title="Open Source Licenses"
          value="MIT License"
          tvFocused={tvFocusIndex === idxLicenses}
          onPress={onOpenLicenses}
        />
      ) : null}

      <Text
        className="font-mono text-muted"
        style={{ fontSize: 8.5, letterSpacing: 2, textAlign: 'center', marginTop: 26, opacity: 0.7 }}
      >
        HEBIGAT RADIO · 100% LOSSLESS HI-FI · RADIO.DIDASKITCHEN.COM
      </Text>
    </View>
  );
}

function SectionLabel({ text }: { text: string }) {
  const { colors } = useTheme();
  return (
    <Text className="font-mono" style={{ fontSize: 9, letterSpacing: 3, color: colors.muted }}>
      {text}
    </Text>
  );
}

function Socket({
  label,
  sub,
  active,
  tvFocused,
  onPress,
  children,
}: {
  label: string;
  sub: string;
  active?: boolean;
  tvFocused?: boolean;
  onPress?: () => void;
  children: ReactNode;
}) {
  const { colors } = useTheme();
  const content = (
    <View style={{ alignItems: 'center', width: 104 }}>
      <View
        style={{
          width: 64,
          height: 64,
          borderWidth: tvFocused ? 2.5 : 1,
          borderColor: active || tvFocused ? colors.accent : `${colors.ink}59`,
          alignItems: 'center',
          justifyContent: 'center',
          backgroundColor: tvFocused ? `${colors.accent}28` : active ? `${colors.accent}14` : colors.field,
        }}
      >
        {children}
      </View>
      <Text
        className="font-mono text-ink"
        style={{ fontSize: 9, letterSpacing: 3, marginTop: 6, color: tvFocused ? colors.accent : colors.ink }}
      >
        {label}
      </Text>
      <Text
        className="font-mono"
        style={{ fontSize: 8.5, marginTop: 2, color: active || tvFocused ? colors.accent : colors.muted }}
        numberOfLines={1}
      >
        {sub}
      </Text>
    </View>
  );

  if (onPress) {
    return (
      <Pressable
        onPress={onPress}
        accessibilityRole="button"
        accessibilityLabel={label}
        hitSlop={8}
      >
        {content}
      </Pressable>
    );
  }

  return content;
}

function PanelRow({
  icon,
  title,
  value,
  valueAccent,
  tvFocused,
  onPress,
}: {
  icon: ReactNode;
  title: string;
  value: string;
  valueAccent?: boolean;
  tvFocused?: boolean;
  onPress: () => void;
}) {
  const { colors } = useTheme();
  return (
    <Pressable
      onPress={onPress}
      accessibilityRole="button"
      accessibilityLabel={`${title}: ${value}`}
      className="flex-row items-center justify-between"
      style={{
        borderWidth: tvFocused ? 2 : 1,
        borderColor: tvFocused ? colors.accent : colors.softBorder,
        backgroundColor: tvFocused ? `${colors.accent}24` : 'transparent',
        paddingHorizontal: 14,
        paddingVertical: 12,
        marginTop: 8,
      }}
    >
      <View className="flex-row items-center" style={{ gap: 10 }}>
        {icon}
        <Text className="font-body-semibold text-ink" style={{ fontSize: 14 }}>
          {title}
        </Text>
      </View>
      <View className="flex-row items-center" style={{ gap: 6 }}>
        <Text
          className="font-mono"
          style={{ fontSize: 11, color: valueAccent || tvFocused ? colors.accent : colors.muted }}
          numberOfLines={1}
        >
          {value}
        </Text>
        <ChevronRight size={14} color={tvFocused ? colors.accent : colors.muted} />
      </View>
    </Pressable>
  );
}
