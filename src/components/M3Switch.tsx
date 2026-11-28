import { MaterialCommunityIcons } from "@expo/vector-icons";
import { useEffect, useRef } from "react";
import { Animated, Easing, Pressable } from "react-native";
import { useAppPaperTheme } from "../theme";

const TRACK_W = 52;
const TRACK_H = 32;
const BORDER = 2;

/**
 * Material 3 switch. Paper's Switch wraps the platform switch, which on Android is the
 * pre-M3 SwitchCompat, so this draws the M3 spec directly: 52×32 track, outlined when off,
 * 16dp thumb that grows to 24dp (with a check icon) when on.
 */
export function M3Switch({
  value, onValueChange, disabled,
}: {
  value: boolean;
  onValueChange?: (v: boolean) => void;
  disabled?: boolean;
}) {
  const { colors } = useAppPaperTheme();
  const anim = useRef(new Animated.Value(value ? 1 : 0)).current;
  const press = useRef(new Animated.Value(0)).current;

  useEffect(() => {
    Animated.timing(anim, {
      toValue: value ? 1 : 0, duration: 180,
      easing: Easing.bezier(0.2, 0, 0, 1), useNativeDriver: false,
    }).start();
  }, [value, anim]);

  const pressTo = (v: number) =>
    Animated.timing(press, { toValue: v, duration: 100, useNativeDriver: false }).start();

  const offThumb = 16, onThumb = 24, pressedThumb = 28;
  const baseSize = anim.interpolate({ inputRange: [0, 1], outputRange: [offThumb, onThumb] });
  const size = Animated.add(baseSize, Animated.multiply(press, anim.interpolate({
    inputRange: [0, 1], outputRange: [pressedThumb - offThumb, pressedThumb - onThumb],
  })));
  const inner = TRACK_H - BORDER * 2;
  const left = Animated.add(
    anim.interpolate({ inputRange: [0, 1], outputRange: [inner / 2, TRACK_W - BORDER * 2 - inner / 2] }),
    Animated.multiply(size, -0.5),
  );
  const top = Animated.add(new Animated.Value(inner / 2), Animated.multiply(size, -0.5));

  const trackBg = anim.interpolate({
    inputRange: [0, 1], outputRange: [colors.surfaceContainerHighest, colors.primary],
  });
  const borderColor = anim.interpolate({
    inputRange: [0, 1], outputRange: [colors.outline, colors.primary],
  });
  const thumbBg = anim.interpolate({
    inputRange: [0, 1], outputRange: [colors.outline, colors.onPrimary],
  });

  return (
    <Pressable
      accessibilityRole="switch"
      accessibilityState={{ checked: value, disabled }}
      disabled={disabled}
      hitSlop={8}
      onPressIn={() => pressTo(1)}
      onPressOut={() => pressTo(0)}
      onPress={() => onValueChange?.(!value)}
      style={{ opacity: disabled ? 0.38 : 1 }}
    >
      <Animated.View style={{
        width: TRACK_W, height: TRACK_H, borderRadius: TRACK_H / 2,
        borderWidth: BORDER, borderColor, backgroundColor: trackBg,
      }}>
        <Animated.View style={{
          position: "absolute", left, top, width: size, height: size,
          borderRadius: 14, backgroundColor: thumbBg,
          alignItems: "center", justifyContent: "center",
        }}>
          {value && <MaterialCommunityIcons name="check" size={16} color={colors.onPrimaryContainer} />}
        </Animated.View>
      </Animated.View>
    </Pressable>
  );
}
