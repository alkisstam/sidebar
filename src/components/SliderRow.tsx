import Slider from "@react-native-community/slider";
import { useState } from "react";
import { StyleSheet, View } from "react-native";
import { Text } from "react-native-paper";
import { AppColors, AppStyles } from "../theme";

const TRACK_H = 16;
const HANDLE_W = 4;
const HANDLE_H = 44;
const GAP = 6;
// The native slider's own (invisible) thumb width, used to map value → pixel position.
const NATIVE_THUMB = 28;

/**
 * Material 3 slider row: label, 16dp rounded track (active = primary, inactive =
 * secondaryContainer) split by a 4×44 handle bar. The native community slider sits on top
 * transparently and handles touch.
 */
export function SliderRow({
  label, min, max, step, value, display, leftEdge, rightEdge, onChange, colors, s,
}: {
  label: string; min: number; max: number; step: number; value: number;
  display: string; leftEdge?: string; rightEdge?: string;
  onChange: (v: number) => void;
  colors: AppColors;
  s: AppStyles;
}) {
  const [trackWidth, setTrackWidth] = useState(0);
  const ratio = Math.min(1, Math.max(0, (value - min) / (max - min)));
  const handleX = trackWidth > 0 ? NATIVE_THUMB / 2 + ratio * (trackWidth - NATIVE_THUMB) : 0;
  const activeW = Math.max(0, handleX - HANDLE_W / 2 - GAP);
  const inactiveL = handleX + HANDLE_W / 2 + GAP;
  return (
    <View style={s.settingRow}>
      <Text variant="bodyLarge" style={s.settingLabel}>{label}</Text>
      <View style={styles.wrap}>
        {leftEdge && <Text variant="labelMedium" style={{ color: colors.onSurfaceVariant }}>{leftEdge}</Text>}
        <View style={styles.trackWrap} onLayout={e => setTrackWidth(e.nativeEvent.layout.width)}>
          {trackWidth > 0 && <>
            <View pointerEvents="none" style={[styles.track, {
              left: 0, width: activeW, backgroundColor: colors.primary,
              borderTopRightRadius: 2, borderBottomRightRadius: 2,
            }]} />
            <View pointerEvents="none" style={[styles.track, {
              left: inactiveL, right: 0, backgroundColor: colors.secondaryContainer,
              borderTopLeftRadius: 2, borderBottomLeftRadius: 2,
            }]} />
            <View pointerEvents="none" style={[styles.handle, {
              left: handleX - HANDLE_W / 2, backgroundColor: colors.primary,
            }]} />
          </>}
          <Slider
            style={StyleSheet.absoluteFillObject}
            minimumValue={min}
            maximumValue={max}
            step={step}
            value={value}
            onValueChange={onChange}
            minimumTrackTintColor="transparent"
            maximumTrackTintColor="transparent"
            thumbTintColor="transparent"
          />
        </View>
        {rightEdge && <Text variant="labelMedium" style={{ color: colors.onSurfaceVariant }}>{rightEdge}</Text>}
        <Text variant="labelLarge" style={{ width: 36, textAlign: "right", color: colors.onSurfaceVariant }}>{display}</Text>
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  wrap: { flex: 1, flexDirection: "row", alignItems: "center", gap: 6 },
  trackWrap: { flex: 1, height: HANDLE_H, justifyContent: "center" },
  track: { position: "absolute", height: TRACK_H, borderRadius: TRACK_H / 2 },
  handle: { position: "absolute", width: HANDLE_W, height: HANDLE_H, borderRadius: HANDLE_W / 2 },
});
