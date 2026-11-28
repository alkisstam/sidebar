import { Stack } from "expo-router";
import * as SplashScreen from "expo-splash-screen";
import { StatusBar } from "expo-status-bar";
import { useEffect, useMemo, useState } from "react";
import { AppState, useColorScheme } from "react-native";
import { GestureHandlerRootView } from "react-native-gesture-handler";
import { PaperProvider } from "react-native-paper";
import Sidebar, { M3Colors } from "../modules/sidebar";
import { BASELINE, makePaperTheme } from "../src/theme";
import { ThemeChoice, ThemeContext } from "../src/ThemeContext";

SplashScreen.preventAutoHideAsync();

export default function RootLayout() {
  const systemScheme = useColorScheme();
  const [themeChoice, setThemeChoice] = useState<ThemeChoice>('system');
  const [m3, setM3] = useState<M3Colors | null>(null);

  useEffect(() => {
    const load = () => Sidebar.getM3Colors().then(setM3).catch(() => setM3(null));
    load().finally(() => SplashScreen.hideAsync());
    // Wallpaper (and so the dynamic palette) may change while the app is in the background.
    const sub = AppState.addEventListener("change", next => { if (next === "active") load(); });
    return () => sub.remove();
  }, []);

  const appTheme = themeChoice === 'system' ? (systemScheme ?? 'dark') : themeChoice;
  const paperTheme = useMemo(
    () => makePaperTheme(appTheme, m3?.[appTheme] ?? BASELINE[appTheme]),
    [appTheme, m3],
  );

  return (
    <ThemeContext.Provider value={{ appTheme, themeChoice, setThemeChoice }}>
      <PaperProvider theme={paperTheme}>
        <GestureHandlerRootView style={{ flex: 1 }}>
          <StatusBar style={appTheme === "dark" ? "light" : "dark"} />
          <Stack
            screenOptions={{
              headerShown: false,
              contentStyle: { backgroundColor: paperTheme.colors.surface },
            }}
          />
        </GestureHandlerRootView>
      </PaperProvider>
    </ThemeContext.Provider>
  );
}
