import { Image } from 'expo-image';
import { router } from 'expo-router';
import { SlidersHorizontal } from 'lucide-react-native';
import { useMemo } from 'react';
import { Pressable, Text, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { buildTagline } from '@/lib/tagline';
import type { ActiveShow, StationContext } from '@/lib/types';
import { useTheme } from '@/theme/ThemeContext';

export interface TopBarProps {
  tunedIn: boolean;
  context: StationContext | null;
  stationName?: string;
  djName?: string;
  activeShow: ActiveShow | null;
  onOpenPanel: () => void;
  /** Show an accent dot when sleep or casting is active. */
  panelActive: boolean;
  /** Highlight the Back Panel button when focused via TV remote. */
  tvFocusedPanel?: boolean;
  /** Highlight the Station switcher when focused via TV remote. */
  tvFocusedStation?: boolean;
}

export default function TopBar({
  tunedIn,
  context,
  stationName,
  djName,
  activeShow,
  onOpenPanel,
  panelActive,
  tvFocusedPanel,
  tvFocusedStation,
}: TopBarProps) {
  const insets = useSafeAreaInsets();
  const { colors } = useTheme();
  const tagline = useMemo(() => buildTagline(context), [context]);
  const showName = activeShow?.name || null;
  const onAirName = activeShow?.persona?.name || djName;

  return (
    <View
      style={{ paddingTop: insets.top + 8, borderBottomWidth: 1, borderBottomColor: colors.softBorder }}
      className="px-5 pb-3"
    >
      <View className="flex-row items-center justify-between">
        <Pressable
          onPress={() => router.push('/stations')}
          accessibilityRole="button"
          accessibilityLabel="Switch station"
          className="flex-row items-center"
          style={[
            { gap: 8, flex: 1, paddingVertical: 3, paddingHorizontal: 6, borderRadius: 6 },
            tvFocusedStation
              ? {
                  borderWidth: 2,
                  borderColor: colors.accent,
                  backgroundColor: `${colors.accent}24`,
                }
              : null,
          ]}
        >
          <Image
            source={require('../../assets/icon.png')}
            style={{ width: 22, height: 22, borderRadius: 5 }}
            contentFit="cover"
          />
          <Text className="font-mono text-ink" style={{ fontSize: 12, letterSpacing: 2 }} numberOfLines={1}>
            {(stationName?.trim() || 'Hebigat Radio').toUpperCase()}
          </Text>
          <Text className="font-mono text-muted" style={{ fontSize: 12 }}>⌄</Text>
          {showName ? (
            <Text className="font-mono text-ink" style={{ fontSize: 10, letterSpacing: 1.4, flexShrink: 1, marginLeft: 2, opacity: 0.9 }} numberOfLines={1}>
              ▸ {showName.toUpperCase()}
            </Text>
          ) : null}
          {onAirName ? (
            <Text className="font-mono text-accent" style={{ fontSize: 10, letterSpacing: 1.4 }} numberOfLines={1}>
              WITH {onAirName.toUpperCase()}
            </Text>
          ) : null}
        </Pressable>
        <View className="flex-row items-center" style={{ paddingLeft: 12 }}>
          <Pressable
            onPress={onOpenPanel}
            hitSlop={10}
            accessibilityRole="button"
            accessibilityLabel={panelActive ? 'Back panel (active)' : 'Back panel'}
            accessibilityState={{ selected: panelActive }}
            style={
              tvFocusedPanel
                ? {
                    flexDirection: 'row',
                    alignItems: 'center',
                    gap: 6,
                    borderWidth: 2,
                    borderColor: colors.accent,
                    borderRadius: 6,
                    paddingHorizontal: 8,
                    paddingVertical: 4,
                    backgroundColor: `${colors.accent}2e`,
                  }
                : { padding: 4 }
            }
          >
            <View>
              <SlidersHorizontal size={18} color={panelActive || tvFocusedPanel ? colors.accent : colors.muted} />
              {panelActive ? (
                <View
                  style={{
                    position: 'absolute',
                    top: -2,
                    right: -4,
                    width: 5,
                    height: 5,
                    borderRadius: 2.5,
                    backgroundColor: colors.accent,
                  }}
                />
              ) : null}
            </View>
            {tvFocusedPanel ? (
              <Text className="font-mono" style={{ fontSize: 9, fontWeight: '700', color: colors.accent, letterSpacing: 1 }}>
                MENU (OK)
              </Text>
            ) : null}
          </Pressable>
        </View>
      </View>

      {tagline ? (
        <Text className="font-mono text-muted mt-1.5" style={{ fontSize: 11 }} numberOfLines={1}>
          {tagline}
        </Text>
      ) : null}
    </View>
  );
}
