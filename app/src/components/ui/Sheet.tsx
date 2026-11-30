// Core Modal on iOS; in-window overlay on Android so TV remote D-Pad events
// continue to flow through MainActivity.dispatchKeyEvent instead of getting
// trapped by an Android Dialog window.

import { useEffect } from 'react';
import { BackHandler, Modal, Platform, Pressable, ScrollView, StyleSheet, Text, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { useTheme } from '@/theme/ThemeContext';

export interface SheetProps {
  open: boolean;
  onClose: () => void;
  title?: string;
  children?: React.ReactNode;
}

export function Sheet({ open, onClose, title, children }: SheetProps) {
  const { colors } = useTheme();
  const insets = useSafeAreaInsets();

  useEffect(() => {
    if (!open || Platform.OS !== 'android') return;
    const sub = BackHandler.addEventListener('hardwareBackPress', () => {
      onClose();
      return true;
    });
    return () => sub.remove();
  }, [open, onClose]);

  const inner = (
    <View style={{ flex: 1, justifyContent: 'flex-end' }}>
      <Pressable
        style={[StyleSheet.absoluteFill, { backgroundColor: 'rgba(0,0,0,0.55)' }]}
        onPress={onClose}
        accessibilityRole="button"
        accessibilityLabel="Close"
      />
      <View
        style={{
          maxHeight: '88%',
          backgroundColor: colors.bg,
          borderTopLeftRadius: 16,
          borderTopRightRadius: 16,
          borderTopWidth: 1,
          borderColor: colors.softBorder,
          paddingBottom: insets.bottom + 8,
        }}
      >
        <View style={{ alignItems: 'center', paddingTop: 10, paddingBottom: 4 }}>
          <View style={{ width: 40, height: 4, borderRadius: 2, backgroundColor: colors.muted }} />
        </View>
        <ScrollView contentContainerStyle={{ paddingHorizontal: 20, paddingBottom: 48 }}>
          {title ? (
            <Text
              className="font-display text-ink"
              style={{ fontSize: 22, marginTop: 4, marginBottom: 16 }}
            >
              {title}
            </Text>
          ) : null}
          <View>{children}</View>
        </ScrollView>
      </View>
    </View>
  );

  if (Platform.OS === 'android') {
    if (!open) return null;
    return (
      <View style={[StyleSheet.absoluteFill, { zIndex: 200, elevation: 200 }]}>
        {inner}
      </View>
    );
  }

  return (
    <Modal
      visible={open}
      transparent
      animationType="slide"
      onRequestClose={onClose}
      statusBarTranslucent
      navigationBarTranslucent
    >
      {inner}
    </Modal>
  );
}
