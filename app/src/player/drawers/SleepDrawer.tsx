import { Check, MoonStar } from 'lucide-react-native';
import * as Haptics from 'expo-haptics';
import { Pressable, Text, View } from 'react-native';
import { fmtTime } from '@/lib/format';
import { useTheme } from '@/theme/ThemeContext';

export const SLEEP_OPTIONS_MIN = [15, 30, 45, 60, 90];

export interface SleepDrawerProps {
  active: boolean;
  armedMinutes: number | null;
  remainingSec: number | null;
  onStart: (minutes: number) => void;
  onCancel: () => void;
  tvFocusIndex?: number | null;
}

export default function SleepDrawer({
  active,
  armedMinutes,
  remainingSec,
  onStart,
  onCancel,
  tvFocusIndex = null,
}: SleepDrawerProps) {
  const { colors } = useTheme();

  return (
    <View>
      {active ? (
        <View
          className="flex-row items-center justify-between"
          style={{
            borderWidth: 1,
            borderColor: colors.accent,
            paddingHorizontal: 14,
            paddingVertical: 12,
            marginBottom: 14,
          }}
        >
          <View className="flex-row items-center" style={{ gap: 10 }}>
            <MoonStar size={18} color={colors.accent} />
            <View>
              <Text className="font-mono text-accent" style={{ fontSize: 9, letterSpacing: 3 }}>
                TUNING OUT IN
              </Text>
              <Text className="font-body-semibold text-ink" style={{ fontSize: 22, marginTop: 2 }}>
                {fmtTime(remainingSec)}
              </Text>
            </View>
          </View>
          <Pressable
            onPress={() => {
              Haptics.selectionAsync().catch(() => {});
              onCancel();
            }}
            accessibilityRole="button"
            accessibilityLabel="Cancel sleep timer"
            style={{
              borderWidth: tvFocusIndex === SLEEP_OPTIONS_MIN.length ? 2 : 1,
              borderColor: tvFocusIndex === SLEEP_OPTIONS_MIN.length ? colors.accent : colors.softBorder,
              backgroundColor: tvFocusIndex === SLEEP_OPTIONS_MIN.length ? `${colors.accent}24` : 'transparent',
              paddingHorizontal: 12,
              paddingVertical: 7,
            }}
          >
            <Text className="font-mono text-muted" style={{ fontSize: 10, letterSpacing: 2 }}>
              CANCEL
            </Text>
          </Pressable>
        </View>
      ) : (
        <Text className="font-body text-muted" style={{ fontSize: 13, marginBottom: 12 }}>
          The radio tunes itself out when the timer lapses — drift off without
          playing all night.
        </Text>
      )}

      {SLEEP_OPTIONS_MIN.map((min, idx) => {
        const selected = active && armedMinutes === min;
        const tvFocused = tvFocusIndex === idx;
        return (
          <Pressable
            key={min}
            onPress={() => {
              Haptics.selectionAsync().catch(() => {});
              onStart(min);
            }}
            accessibilityRole="button"
            accessibilityLabel={`Sleep in ${min} minutes`}
            accessibilityState={{ selected }}
            className="flex-row items-center justify-between"
            style={{
              paddingVertical: 14,
              paddingHorizontal: tvFocused ? 12 : 4,
              borderWidth: tvFocused ? 2 : 0,
              borderBottomWidth: tvFocused ? 2 : 1,
              borderColor: tvFocused ? colors.accent : colors.softBorder,
              backgroundColor: tvFocused ? `${colors.accent}24` : 'transparent',
            }}
          >
            <Text className="font-body-medium text-ink" style={{ fontSize: 15 }}>
              {min} minutes
            </Text>
            {selected ? <Check size={18} color={colors.accent} /> : null}
          </Pressable>
        );
      })}
    </View>
  );
}
