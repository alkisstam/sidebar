import { NativeModules } from 'react-native';

const { SidebarModule } = NativeModules;

if (!SidebarModule) {
  throw new Error(
    'SidebarModule native module is not available. ' +
    'Make sure you are running on Android and the native build is up to date (run `expo run:android`).'
  );
}

export interface InstalledApp {
  name: string;
  packageName: string;
  icon: string;
}

export interface PillSettings {
  height: number;
  width: number;
  position: number;
  side: 'left' | 'right' | 'both';
  opacity: number;
  theme: 'light' | 'dark';
  themeChoice: 'light' | 'dark' | 'system';
  panelColor: string;
}

export interface OverlaySettings {
  autoHideFullscreen: boolean;
  showLabels: boolean;
  vibration: boolean;
  sensitivity: number;
  quickControlsEnabled: boolean;
  showTorch: boolean;
  showAutoRotate: boolean;
  showAutoBrightness: boolean;
  showRingerMode: boolean;
  showAllApps: boolean;
  showEdit: boolean;
  gesturesEnabled: boolean;
  gestureSwipeIn: 'none' | 'panel' | 'notifications' | 'quick_settings' | 'all_apps';
  gestureSwipeUp: 'none' | 'panel' | 'notifications' | 'quick_settings' | 'all_apps';
  gestureSwipeDown: 'none' | 'panel' | 'notifications' | 'quick_settings' | 'all_apps';
  gestureDoubleTap: 'none' | 'panel' | 'notifications' | 'quick_settings' | 'all_apps';
  showBrightnessSlider: boolean;
  showQuickShare: boolean;
  showRecentApps: boolean;
  showKeyboardOnAllApps: boolean;
  showPower: boolean;
  showQr: boolean;
  showDnd: boolean;
  showVolume: boolean;
  controlTilesOrder: string[];
  freeformWindows: boolean;
  panelOutline: boolean;
  freeformOnTap: boolean;
}

/** Material 3 color roles as "#RRGGBB" strings (keys match MD3Colors in react-native-paper). */
export interface M3Scheme {
  primary: string; onPrimary: string;
  primaryContainer: string; onPrimaryContainer: string;
  secondary: string; onSecondary: string;
  secondaryContainer: string; onSecondaryContainer: string;
  tertiary: string; onTertiary: string;
  tertiaryContainer: string; onTertiaryContainer: string;
  error: string; onError: string;
  errorContainer: string; onErrorContainer: string;
  background: string; onBackground: string;
  surface: string; onSurface: string;
  surfaceVariant: string; onSurfaceVariant: string;
  surfaceContainerLowest: string; surfaceContainerLow: string;
  surfaceContainer: string; surfaceContainerHigh: string; surfaceContainerHighest: string;
  inverseSurface: string; inverseOnSurface: string; inversePrimary: string;
  outline: string; outlineVariant: string;
}

export interface M3Colors {
  /** True when roles come from the wallpaper (Material You, Android 12+). */
  dynamic: boolean;
  light: M3Scheme;
  dark: M3Scheme;
}

export default {
  getM3Colors(): Promise<M3Colors | null> {
    return SidebarModule.getM3Colors();
  },
  getInstalledApps(): Promise<InstalledApp[]> {
    return SidebarModule.getInstalledApps();
  },
  saveFavorites(packages: string[]): Promise<void> {
    return SidebarModule.saveFavorites(packages);
  },
  getFavorites(): Promise<string[]> {
    return SidebarModule.getFavorites();
  },
  hasOverlayPermission(): Promise<boolean> {
    return SidebarModule.hasOverlayPermission();
  },
  requestOverlayPermission(): Promise<void> {
    return SidebarModule.requestOverlayPermission();
  },
  startService(): Promise<void> {
    return SidebarModule.startService();
  },
  stopService(): Promise<void> {
    return SidebarModule.stopService();
  },
  isServiceEnabled(): Promise<boolean> {
    return SidebarModule.isServiceEnabled();
  },
  savePillSettings(settings: PillSettings): Promise<void> {
    return SidebarModule.savePillSettings(settings);
  },
  getPillSettings(): Promise<PillSettings> {
    return SidebarModule.getPillSettings();
  },
  getOverlaySettings(): Promise<OverlaySettings> {
    return SidebarModule.getOverlaySettings().then((s: any) => ({
      ...s,
      controlTilesOrder: typeof s.controlTilesOrder === 'string'
        ? JSON.parse(s.controlTilesOrder)
        : s.controlTilesOrder,
    }));
  },
  saveOverlaySettings(settings: OverlaySettings): Promise<void> {
    const payload = {
      ...settings,
      controlTilesOrder: JSON.stringify(settings.controlTilesOrder),
    };
    return SidebarModule.saveOverlaySettings(payload);
  },
  getLaunchTab(): Promise<string | null> {
    return SidebarModule.getLaunchTab();
  },
  hasDndPermission(): Promise<boolean> {
    return SidebarModule.hasDndPermission();
  },
  requestDndPermission(): Promise<void> {
    return SidebarModule.requestDndPermission();
  },
  hasWriteSettingsPermission(): Promise<boolean> {
    return SidebarModule.hasWriteSettingsPermission();
  },
  requestWriteSettingsPermission(): Promise<void> {
    return SidebarModule.requestWriteSettingsPermission();
  },
  hasUsageAccessPermission(): Promise<boolean> {
    return SidebarModule.hasUsageAccessPermission();
  },
  requestUsageAccessPermission(): Promise<void> {
    return SidebarModule.requestUsageAccessPermission();
  },
  hasShizukuPermission(): Promise<'granted' | 'denied' | 'not_running'> {
    return SidebarModule.hasShizukuPermission();
  },
  requestShizukuPermission(): Promise<'granted' | 'requested' | 'not_running' | 'error'> {
    return SidebarModule.requestShizukuPermission();
  },
};
