import { type ReactNode, useEffect, useState } from 'react';
import { Keyboard, ScrollView, Text, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { useTheme } from '@/theme/ThemeContext';

export interface PagePanelProps {
  title: string;
  sub?: string;
  children: ReactNode;
  /** Measured header height; defaults to the safe-area top. */
  topInset?: number;
  /** Measured transport height; defaults to the safe-area bottom. */
  bottomInset?: number;
}

export default function PagePanel({ title, sub, children, topInset, bottomInset }: PagePanelProps) {
  const insets = useSafeAreaInsets();
  const { colors } = useTheme();
  const [keyboardHeight, setKeyboardHeight] = useState(0);

  useEffect(() => {
    const showSub = Keyboard.addListener('keyboardDidShow', (e) => {
      setKeyboardHeight(e.endCoordinates?.height || 0);
    });
    const hideSub = Keyboard.addListener('keyboardDidHide', () => {
      setKeyboardHeight(0);
    });
    return () => {
      showSub.remove();
      hideSub.remove();
    };
  }, []);

  return (
    <ScrollView
      style={{ flex: 1 }}
      contentContainerStyle={{
        paddingHorizontal: 16,
        paddingTop: (topInset || insets.top) + 18,
        paddingBottom: (bottomInset || insets.bottom) + 18 + keyboardHeight,
      }}
      showsVerticalScrollIndicator={false}
      keyboardShouldPersistTaps="handled"
      automaticallyAdjustKeyboardInsets
    >
      <View
        style={{
          flexDirection: 'row',
          alignItems: 'flex-end',
          justifyContent: 'space-between',
          gap: 12,
          borderBottomWidth: 1,
          borderBottomColor: colors.ink,
          paddingBottom: 12,
          marginBottom: 16,
        }}
      >
        <Text className="font-display text-ink" style={{ fontSize: 22 }} numberOfLines={1}>
          {title}
        </Text>
        {sub ? (
          <Text
            className="font-mono text-muted"
            style={{ fontSize: 11, letterSpacing: 1.5, textTransform: 'uppercase' }}
            numberOfLines={1}
          >
            {sub}
          </Text>
        ) : null}
      </View>
      {children}
    </ScrollView>
  );
}
