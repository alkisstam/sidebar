import { StyleSheet } from "react-native";
import { MD3DarkTheme, MD3LightTheme, useTheme, type MD3Theme } from "react-native-paper";
import type { M3Scheme } from "../modules/sidebar";

/**
 * Static M3 baseline (purple) schemes, used before the native dynamic palette loads and on
 * Android < 12 where Material You isn't available.
 */
export const BASELINE: Record<"light" | "dark", M3Scheme> = {
  light: {
    primary: "#6750A4", onPrimary: "#FFFFFF",
    primaryContainer: "#EADDFF", onPrimaryContainer: "#21005D",
    secondary: "#625B71", onSecondary: "#FFFFFF",
    secondaryContainer: "#E8DEF8", onSecondaryContainer: "#1D192B",
    tertiary: "#7D5260", onTertiary: "#FFFFFF",
    tertiaryContainer: "#FFD8E4", onTertiaryContainer: "#31111D",
    error: "#B3261E", onError: "#FFFFFF",
    errorContainer: "#F9DEDC", onErrorContainer: "#410E0B",
    background: "#FEF7FF", onBackground: "#1D1B20",
    surface: "#FEF7FF", onSurface: "#1D1B20",
    surfaceVariant: "#E7E0EC", onSurfaceVariant: "#49454F",
    surfaceContainerLowest: "#FFFFFF", surfaceContainerLow: "#F7F2FA",
    surfaceContainer: "#F3EDF7", surfaceContainerHigh: "#ECE6F0", surfaceContainerHighest: "#E6E0E9",
    inverseSurface: "#322F35", inverseOnSurface: "#F5EFF7", inversePrimary: "#D0BCFF",
    outline: "#79747E", outlineVariant: "#CAC4D0",
  },
  dark: {
    primary: "#D0BCFF", onPrimary: "#381E72",
    primaryContainer: "#4F378B", onPrimaryContainer: "#EADDFF",
    secondary: "#CCC2DC", onSecondary: "#332D41",
    secondaryContainer: "#4A4458", onSecondaryContainer: "#E8DEF8",
    tertiary: "#EFB8C8", onTertiary: "#492532",
    tertiaryContainer: "#633B48", onTertiaryContainer: "#FFD8E4",
    error: "#F2B8B5", onError: "#601410",
    errorContainer: "#8C1D18", onErrorContainer: "#F9DEDC",
    background: "#141218", onBackground: "#E6E0E9",
    surface: "#141218", onSurface: "#E6E0E9",
    surfaceVariant: "#49454F", onSurfaceVariant: "#CAC4D0",
    surfaceContainerLowest: "#0F0D13", surfaceContainerLow: "#1D1B20",
    surfaceContainer: "#211F26", surfaceContainerHigh: "#2B2930", surfaceContainerHighest: "#36343B",
    inverseSurface: "#E6E0E9", inverseOnSurface: "#322F35", inversePrimary: "#6750A4",
    outline: "#938F99", outlineVariant: "#49454F",
  },
};

export type AppPaperColors = MD3Theme["colors"] & {
  surfaceContainerLowest: string;
  surfaceContainerLow: string;
  surfaceContainer: string;
  surfaceContainerHigh: string;
  surfaceContainerHighest: string;
};
export type AppPaperTheme = Omit<MD3Theme, "colors"> & { colors: AppPaperColors };

function withAlpha(hex: string, alpha: number) {
  const a = Math.round(alpha * 255).toString(16).padStart(2, "0");
  return `${hex}${a}`;
}

/** Builds a react-native-paper MD3 theme from a scheme of M3 color roles. */
export function makePaperTheme(scheme: "light" | "dark", roles: M3Scheme): AppPaperTheme {
  const base = scheme === "dark" ? MD3DarkTheme : MD3LightTheme;
  return {
    ...base,
    colors: {
      ...base.colors,
      ...roles,
      surfaceDisabled: withAlpha(roles.onSurface, 0.12),
      onSurfaceDisabled: withAlpha(roles.onSurface, 0.38),
      backdrop: withAlpha(roles.inverseSurface, 0.4),
      // Paper models M3 tonal surfaces as elevation levels; map them onto the
      // surface-container roles so components match the native overlay.
      elevation: {
        level0: "transparent",
        level1: roles.surfaceContainerLow,
        level2: roles.surfaceContainer,
        level3: roles.surfaceContainerHigh,
        level4: roles.surfaceContainerHigh,
        level5: roles.surfaceContainerHighest,
      },
    },
  };
}

export const useAppPaperTheme = () => useTheme<AppPaperTheme>();

export type AppColors = AppPaperColors;

/** Layout styles for the custom (non-Paper) views; colors come from the Paper theme. */
export function makeStyles(colors: AppColors) {
  return StyleSheet.create({
    root: { flex: 1, backgroundColor: colors.surface },

    serviceCard: {
      flexDirection: "row",
      alignItems: "center",
      backgroundColor: colors.primaryContainer,
      borderRadius: 28,
      paddingHorizontal: 24,
      paddingVertical: 20,
      marginHorizontal: 16,
      marginTop: 8,
      marginBottom: 8,
      gap: 16,
    },

    scroll: { flex: 1 },
    scrollContent: { padding: 16, paddingBottom: 32, gap: 16 },

    // M3 list container (grouped list on surfaceContainer, large shape)
    section: { backgroundColor: colors.surfaceContainer, borderRadius: 28, overflow: "hidden", paddingVertical: 4 },
    sectionTitle: { color: colors.primary, marginHorizontal: 24, marginTop: 16, marginBottom: 4 },
    divider: { marginHorizontal: 16, backgroundColor: colors.outlineVariant },

    settingRow: {
      flexDirection: "row", alignItems: "center",
      paddingHorizontal: 24, paddingVertical: 12, gap: 16,
    },
    settingLabel: { color: colors.onSurface, width: 80 },

    controlStrip: { paddingHorizontal: 12, paddingVertical: 12, gap: 16 },
    controlCell: { alignItems: "center", width: 64 },
    controlCellActive: { opacity: 0.8 },
    controlIconCircle: {
      width: 56, height: 56, borderRadius: 16,
      backgroundColor: colors.primaryContainer,
      alignItems: "center", justifyContent: "center",
      position: "relative",
    },
    controlIconCircleOff: { backgroundColor: colors.surfaceContainerHighest },
    controlCellLabel: { color: colors.onSurface, textAlign: "center", marginTop: 6 },
    controlGrid: {
      flexDirection: "row", flexWrap: "wrap",
      paddingHorizontal: 12, paddingVertical: 12, paddingTop: 4,
    },
    controlGridCell: { width: "25%", alignItems: "center", paddingVertical: 10 },

    swatchRing: {
      width: 36, height: 36, borderRadius: 18, borderWidth: 2,
      justifyContent: "center", alignItems: "center",
    },
    swatch: { width: 26, height: 26, borderRadius: 13, overflow: "hidden" },

    permCount: { color: colors.onSurfaceVariant, textAlign: "center" },

    appsPane: { flex: 1, flexDirection: "row" },
    appsLeft: { flex: 6, paddingTop: 8 },
    paneDiv: { width: StyleSheet.hairlineWidth, backgroundColor: colors.outlineVariant },
    appsRight: { flex: 4, paddingTop: 8 },

    search: { marginHorizontal: 8, marginBottom: 8 },

    appGrid: { paddingHorizontal: 4, paddingBottom: 16 },
    appCell: {
      flex: 1, alignItems: "center",
      paddingVertical: 10, paddingHorizontal: 2, borderRadius: 16,
    },
    appIconWrap: { position: "relative", width: 52, height: 52 },
    appIcon: { width: 52, height: 52, borderRadius: 12 },
    checkBadge: {
      position: "absolute", bottom: -2, right: -2,
      width: 20, height: 20, borderRadius: 10,
      backgroundColor: colors.primary, alignItems: "center", justifyContent: "center",
      borderWidth: 2, borderColor: colors.surfaceContainer,
    },
    appCellName: { color: colors.onSurfaceVariant, textAlign: "center", marginTop: 4 },
    appCellNameSelected: { color: colors.primary },

    favHeader: { color: colors.primary, marginBottom: 6, marginHorizontal: 12 },
    favEmpty: { color: colors.onSurfaceVariant, marginHorizontal: 12, marginTop: 12 },
    favRow: {
      flexDirection: "row", alignItems: "center",
      paddingHorizontal: 12, height: 64,
      backgroundColor: colors.surface, gap: 12,
    },
    favRowActive: { backgroundColor: colors.surfaceContainerHigh, borderRadius: 16 },
    favIcon: { width: 40, height: 40, borderRadius: 10 },
    iconPlaceholder: { backgroundColor: colors.surfaceVariant },
    favName: { flex: 1, color: colors.onSurface },
    dragHandle: { width: 32, height: 32, alignItems: "center", justifyContent: "center" },
    saveBtn: { margin: 10 },
  });
}

export type AppStyles = ReturnType<typeof makeStyles>;
