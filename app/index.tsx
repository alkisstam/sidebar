import { MaterialCommunityIcons } from "@expo/vector-icons";
import { Image } from "expo-image";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import {
  Alert,
  Animated,
  AppState,
  AppStateStatus,
  Easing,
  FlatList,
  Linking,
  PanResponder,
  Pressable,
  ScrollView,
  View,
} from "react-native";
import DraggableFlatList, {
  RenderItemParams,
  ScaleDecorator,
} from "react-native-draggable-flatlist";
import {
  ActivityIndicator,
  Appbar,
  BottomNavigation,
  Button,
  Card,
  Divider,
  Icon,
  List,
  Menu,
  Searchbar,
  SegmentedButtons,
  Text,
  TextInput,
  TouchableRipple,
} from "react-native-paper";
import ColorPicker, { HueCircular, Panel1 } from "reanimated-color-picker";
import Sidebar, { InstalledApp, OverlaySettings, PillSettings } from "../modules/sidebar";
import { M3Switch } from "../src/components/M3Switch";
import { SliderRow } from "../src/components/SliderRow";
import { BASELINE, makeStyles, useAppPaperTheme } from "../src/theme";
import { useAppTheme } from "../src/ThemeContext";

type Tab = "handle" | "behavior" | "control" | "apps";
type FavItem = { key: string; name: string; icon: string | null };
type IconName = keyof typeof MaterialCommunityIcons.glyphMap;

const TABS: { key: Tab; title: string; focusedIcon: IconName; unfocusedIcon: IconName }[] = [
  { key: "handle",   title: "Handle",   focusedIcon: "tune-variant",    unfocusedIcon: "tune-variant" },
  { key: "behavior", title: "Behavior", focusedIcon: "cog",             unfocusedIcon: "cog-outline" },
  { key: "control",  title: "Control",  focusedIcon: "view-grid",       unfocusedIcon: "view-grid-outline" },
  { key: "apps",     title: "Apps",     focusedIcon: "apps",            unfocusedIcon: "apps" },
];

const DEFAULT_PILL: PillSettings = {
  height: 80, width: 10, position: 0.5, side: "right", opacity: 0.5, theme: "dark", themeChoice: "system", panelColor: "",
};

const PANEL_COLORS: { key: string }[] = [
  { key: "" },
  { key: "#1B1B2F" },
  { key: "#2D1B4E" },
  { key: "#1A2F2B" },
  { key: "#2F1F1A" },
  { key: "#E8DEF8" },
  { key: "#CDE7F5" },
  { key: "#CCE8DC" },
  { key: "#F5E6CC" },
];
const DEFAULT_OVERLAY: OverlaySettings = {
  autoHideFullscreen: false, showLabels: true, vibration: true, sensitivity: 16,
  quickControlsEnabled: true, showTorch: true, showAutoRotate: true, showAutoBrightness: true, showRingerMode: true,
  showAllApps: true, showEdit: true,
  gesturesEnabled: true, gestureSwipeIn: 'panel',
  gestureSwipeUp: 'none', gestureSwipeDown: 'notifications', gestureDoubleTap: 'none',
  showBrightnessSlider: true, showQuickShare: true,
  showPower: true, showQr: true, showDnd: true,
  showRecentApps: false,
  showKeyboardOnAllApps: false,
  showVolume: true,
  controlTilesOrder: ['torch','rotate','brightness','ringer','share','power','qr','dnd'],
  freeformWindows: false,
  panelOutline: true,
  freeformOnTap: true,
};

const CONTROL_TILES = [
  { id: 'torch',      label: 'Torch',            key: 'showTorch',          icon: 'flashlight'            },
  { id: 'rotate',     label: 'Auto-rotate',      key: 'showAutoRotate',     icon: 'screen-rotation'       },
  { id: 'brightness', label: 'Auto-brightness',  key: 'showAutoBrightness', icon: 'brightness-auto'       },
  { id: 'ringer',     label: 'Ringer mode',       key: 'showRingerMode',    icon: 'volume-high'           },
  { id: 'share',      label: 'Quick Share',       key: 'showQuickShare',    icon: 'share-variant-outline' },
  { id: 'power',      label: 'Power menu',        key: 'showPower',         icon: 'power'                 },
  { id: 'qr',         label: 'QR scanner',        key: 'showQr',            icon: 'qrcode-scan'           },
  { id: 'dnd',        label: 'Do Not Disturb',    key: 'showDnd',           icon: 'minus-circle-outline'  },
] as const;

const EXTRA_CONTROLS = [
  { label: 'Brightness slider', key: 'showBrightnessSlider', icon: 'brightness-6'  },
  { label: 'Volume',            key: 'showVolume',           icon: 'tune-vertical' },
] as const;

const ALL_CONTROLS = [...CONTROL_TILES, ...EXTRA_CONTROLS];

const GESTURE_ACTIONS = [
  { value: 'none',           label: 'Off'            },
  { value: 'panel',          label: 'Panel'          },
  { value: 'notifications',  label: 'Notifications'  },
  { value: 'quick_settings', label: 'Quick Settings' },
  { value: 'all_apps',       label: 'All Apps'       },
] as const;

const GESTURES = [
  { key: 'gestureSwipeIn',   label: 'Swipe in'   },
  { key: 'gestureSwipeUp',   label: 'Swipe up'   },
  { key: 'gestureSwipeDown', label: 'Swipe down' },
  { key: 'gestureDoubleTap', label: 'Double tap' },
] as const;

type TileKey = typeof CONTROL_TILES[number]['key'];
type AllKey = typeof ALL_CONTROLS[number]['key'];

export default function Index() {
  const { appTheme, themeChoice, setThemeChoice } = useAppTheme();
  const [activeTab, setActiveTab] = useState<Tab>("handle");
  const activeTabRef = useRef<Tab>("handle");

  const slideAnim = useRef(new Animated.Value(0)).current;

  const changeTab = useCallback((tab: Tab) => {
    const tabOrder: Tab[] = ["handle", "behavior", "control", "apps"];
    const fromIdx = tabOrder.indexOf(activeTabRef.current);
    const toIdx = tabOrder.indexOf(tab);
    if (fromIdx === toIdx) return;
    const fwd = toIdx > fromIdx;
    Animated.timing(slideAnim, {
      toValue: fwd ? -60 : 60, duration: 55,
      easing: Easing.in(Easing.cubic), useNativeDriver: true,
    }).start(() => {
      slideAnim.setValue(fwd ? 180 : -180);
      activeTabRef.current = tab;
      setActiveTab(tab);
      Animated.timing(slideAnim, {
        toValue: 0, duration: 200,
        easing: Easing.out(Easing.back(1.4)), useNativeDriver: true,
      }).start();
    });
  }, [slideAnim]);

  const swipeResponder = useMemo(() =>
    PanResponder.create({
      // Run in bubbling phase so native components (Slider/SeekBar) can claim first.
      onMoveShouldSetPanResponder: (_evt, gs) =>
        Math.abs(gs.dx) > 20 && Math.abs(gs.dx) > Math.abs(gs.dy) * 1.5,
      onPanResponderRelease: (_evt, gs) => {
        if (Math.abs(gs.dx) < 40) return;
        const tabOrder: Tab[] = ["handle", "behavior", "control", "apps"];
        const idx = tabOrder.indexOf(activeTabRef.current);
        if (gs.dx < 0 && idx < tabOrder.length - 1) changeTab(tabOrder[idx + 1]);
        else if (gs.dx > 0 && idx > 0) changeTab(tabOrder[idx - 1]);
      },
    }),
    [changeTab]
  );

  const [permissionGranted, setPermissionGranted] = useState<boolean | null>(null);
  const [serviceEnabled, setServiceEnabled] = useState(false);
  const [dndPerm, setDndPerm] = useState(true);
  const [writePerm, setWritePerm] = useState(true);
  const [usagePerm, setUsagePerm] = useState(true);

  const [pill, setPill] = useState<PillSettings>(DEFAULT_PILL);
  const [overlay, setOverlay] = useState<OverlaySettings>(DEFAULT_OVERLAY);
  const pillInitRef = useRef(false);
  const overlayInitRef = useRef(false);
  const [hexInput, setHexInput] = useState("");
  const [showHexInput, setShowHexInput] = useState(false);
  const [gestureMenuOpen, setGestureMenuOpen] = useState<string | null>(null);
  const [quickControlsExpanded, setQuickControlsExpanded] = useState(false);
  const expandAnim = useRef(new Animated.Value(0)).current;

  const toggleQuickControls = useCallback(() => {
    setQuickControlsExpanded(prev => {
      Animated.timing(expandAnim, {
        toValue: prev ? 0 : 1,
        duration: 200,
        easing: Easing.out(Easing.quad),
        useNativeDriver: false,
      }).start();
      return !prev;
    });
  }, [expandAnim]);

  const applyHex = useCallback(() => {
    const hex = hexInput.startsWith("#") ? hexInput : "#" + hexInput;
    if (/^#[0-9A-Fa-f]{6}$/.test(hex)) {
      setPill(p => ({ ...p, panelColor: hex.toUpperCase() }));
      setShowHexInput(false);
    }
  }, [hexInput]);

  const [allApps, setAllApps] = useState<InstalledApp[]>([]);
  const [listData, setListData] = useState<FavItem[]>([]);
  const [query, setQuery] = useState("");
  const [appsLoading, setAppsLoading] = useState(false);
  const [appsSaving, setAppsSaving] = useState(false);
  const appsTabMountedRef = useRef(false);
  const appsLoadedRef = useRef(false);
  // Holds the saved package list until apps finish loading so we can seed listData.
  const pendingFavsRef = useRef<string[]>([]);

  const appState = useRef<AppStateStatus>(AppState.currentState);

  // Initial data fetch — runs once on mount.
  useEffect(() => {
    Promise.all([
      Sidebar.hasOverlayPermission(),
      Sidebar.isServiceEnabled(),
      Sidebar.getPillSettings(),
      Sidebar.getOverlaySettings(),
      Sidebar.hasDndPermission(),
      Sidebar.hasWriteSettingsPermission(),
      Sidebar.hasUsageAccessPermission(),
      Sidebar.getFavorites(),
    ]).then(([perm, svc, pillSettings, overlaySettings, dnd, write, usage, favs]) => {
      setPermissionGranted(perm);
      setServiceEnabled(svc);
      setPill(pillSettings);
      setThemeChoice(pillSettings.themeChoice ?? pillSettings.theme);
      setOverlay(overlaySettings);
      if (overlaySettings.quickControlsEnabled) {
        setQuickControlsExpanded(true);
        expandAnim.setValue(1);
      }
      setDndPerm(dnd);
      setWritePerm(write);
      setUsagePerm(usage);
      pendingFavsRef.current = favs;
    });
  }, []);

  // AppState listener — re-registered whenever changeTab changes (it's memoised, so rarely).
  useEffect(() => {
    const sub = AppState.addEventListener("change", (next) => {
      if (appState.current !== "active" && next === "active") {
        Promise.all([
          Sidebar.hasOverlayPermission(),
          Sidebar.hasDndPermission(),
          Sidebar.hasWriteSettingsPermission(),
          Sidebar.hasUsageAccessPermission(),
          Sidebar.getLaunchTab(),
        ]).then(([perm, dnd, write, usage, launchTab]) => {
          setPermissionGranted(perm);
          setDndPerm(dnd);
          setWritePerm(write);
          setUsagePerm(usage);
          if (launchTab) changeTab(launchTab as Tab);
        });
      }
      appState.current = next;
    });
    return () => sub.remove();
  }, [changeTab]);

  useEffect(() => {
    if (activeTab === "apps") appsTabMountedRef.current = true;
    if (activeTab === "apps" && !appsLoadedRef.current) {
      appsLoadedRef.current = true;
      setAppsLoading(true);
      Sidebar.getInstalledApps()
        .then(apps => {
          setAllApps(apps);
          // Seed the favorites list from saved packages now that we have app data.
          const map = new Map(apps.map(a => [a.packageName, a]));
          setListData(
            pendingFavsRef.current.map(pkg => {
              const app = map.get(pkg);
              return { key: pkg, name: app?.name ?? pkg.split(".").pop() ?? pkg, icon: app?.icon ?? null };
            })
          );
        })
        .catch(() => Alert.alert("Error", "Failed to load installed apps."))
        .finally(() => setAppsLoading(false));
    }
  }, [activeTab]);

  async function toggleService(value: boolean) {
    setServiceEnabled(value);
    try {
      if (value) {
        await Sidebar.startService();
      } else {
        await Sidebar.stopService();
      }
    } catch {
      setServiceEnabled(!value);
      Alert.alert("Error", `Failed to ${value ? "start" : "stop"} the sidebar service.`);
    }
  }

  useEffect(() => {
    if (!pillInitRef.current) { pillInitRef.current = true; return; }
    const resolvedTheme = themeChoice === 'system' ? appTheme : pill.theme;
    const t = setTimeout(() => Sidebar.savePillSettings({ ...pill, theme: resolvedTheme, themeChoice }), 600);
    return () => clearTimeout(t);
  }, [pill, themeChoice, appTheme]);

  useEffect(() => {
    if (!overlayInitRef.current) { overlayInitRef.current = true; return; }
    const t = setTimeout(() => Sidebar.saveOverlaySettings(overlay), 600);
    return () => clearTimeout(t);
  }, [overlay]);

  const toggleFav = useCallback((app: InstalledApp) => {
    setListData(prev =>
      prev.some(i => i.key === app.packageName)
        ? prev.filter(i => i.key !== app.packageName)
        : [...prev, { key: app.packageName, name: app.name, icon: app.icon }]
    );
  }, []);

  async function saveFavs() {
    setAppsSaving(true);
    try { await Sidebar.saveFavorites(listData.map(i => i.key)); }
    catch { Alert.alert("Error", "Failed to save favorites."); }
    finally { setAppsSaving(false); }
  }

  const filteredApps = useMemo(() => {
    const q = query.toLowerCase();
    return q ? allApps.filter(a => a.name.toLowerCase().includes(q)) : allApps;
  }, [allApps, query]);

  const favSet = useMemo(() => new Set(listData.map(i => i.key)), [listData]);


  const { colors } = useAppPaperTheme();

  const s = useMemo(() => makeStyles(colors), [colors]);

  const orderedTiles = useMemo(() => {
    const order = overlay.controlTilesOrder ?? [];
    const seen = new Set(order);
    const rest = CONTROL_TILES.filter(t => !seen.has(t.id));
    return [
      ...order.map(id => CONTROL_TILES.find(t => t.id === id)).filter((t): t is typeof CONTROL_TILES[number] => !!t),
      ...rest,
    ];
  }, [overlay.controlTilesOrder]);

  const renderFavItem = useCallback(
    ({ item, drag, isActive }: RenderItemParams<FavItem>) => (
      <ScaleDecorator>
        <View style={[s.favRow, isActive && s.favRowActive]}>
          {item.icon
            ? <Image source={{ uri: `data:image/png;base64,${item.icon}` }} style={s.favIcon} contentFit="contain" />
            : <View style={[s.favIcon, s.iconPlaceholder]} />
          }
          <Text variant="bodyMedium" style={s.favName} numberOfLines={1}>{item.name}</Text>
          <Pressable onLongPress={drag} delayLongPress={150} style={s.dragHandle} hitSlop={8}>
            <MaterialCommunityIcons name="drag-horizontal-variant" size={24} color={colors.onSurfaceVariant} />
          </Pressable>
        </View>
      </ScaleDecorator>
    ),
    [s, colors]
  );

  const renderAppCell = useCallback(
    ({ item }: { item: InstalledApp }) => {
      const selected = favSet.has(item.packageName);
      return (
        <TouchableRipple style={s.appCell} borderless onPress={() => toggleFav(item)}>
          <View style={{ alignItems: "center" }}>
            <View style={s.appIconWrap}>
              <Image
                source={{ uri: `data:image/png;base64,${item.icon}` }}
                style={s.appIcon}
                contentFit="contain"
              />
              {selected && (
                <View style={s.checkBadge}>
                  <MaterialCommunityIcons name="check" size={12} color={colors.onPrimary} />
                </View>
              )}
            </View>
            <Text variant="labelSmall" style={[s.appCellName, selected && s.appCellNameSelected]} numberOfLines={2}>
              {item.name}
            </Text>
          </View>
        </TouchableRipple>
      );
    },
    [favSet, s, colors, toggleFav]
  );

  const switchRow = (
    title: string,
    value: boolean,
    onValueChange: (v: boolean) => void,
    description?: string,
  ) => (
    <List.Item
      title={title}
      description={description}
      descriptionNumberOfLines={3}
      onPress={() => onValueChange(!value)}
      style={{ paddingHorizontal: 8 }}
      right={() => <View style={{ justifyContent: "center" }}><M3Switch value={value} onValueChange={onValueChange} /></View>}
    />
  );

  const permissionRow = (title: string, granted: boolean, missingText: string, onGrant: () => void) => (
    <List.Item
      title={title}
      description={granted ? "Permission granted" : missingText}
      style={{ paddingHorizontal: 8 }}
      right={() => (
        <View style={{ justifyContent: "center" }}>
          {granted
            ? <Icon source="check-circle" size={24} color={colors.primary} />
            : <Button mode="contained-tonal" onPress={onGrant}>Grant</Button>}
        </View>
      )}
    />
  );

  const navState = useMemo(
    () => ({ index: TABS.findIndex(t => t.key === activeTab), routes: TABS }),
    [activeTab],
  );

  return (
    <View style={s.root}>
      <Appbar.Header mode="small" style={{ backgroundColor: colors.surface }}>
        <Appbar.Content title="Sidebar" />
      </Appbar.Header>

      {permissionGranted === false && (
        <Card mode="contained" style={{ backgroundColor: colors.errorContainer, marginHorizontal: 16, marginBottom: 8, borderRadius: 28 }}>
          <Card.Title
            title="Overlay permission required"
            titleVariant="titleMedium"
            titleStyle={{ color: colors.onErrorContainer }}
            left={props => <Icon {...props} source="alert-circle-outline" color={colors.onErrorContainer} />}
          />
          <Card.Content>
            <Text variant="bodyMedium" style={{ color: colors.onErrorContainer }}>
              This app needs {'"'}Display over other apps{'"'} permission to show the sidebar handle.
            </Text>
          </Card.Content>
          <Card.Actions>
            <Button mode="contained" onPress={Sidebar.requestOverlayPermission}>Grant permission</Button>
          </Card.Actions>
        </Card>
      )}

      <Pressable style={s.serviceCard} onPress={() => permissionGranted && toggleService(!serviceEnabled)}>
        <View style={{ flex: 1 }}>
          <Text variant="titleMedium" style={{ color: colors.onPrimaryContainer }}>Sidebar overlay</Text>
          <Text variant="bodyMedium" style={{ color: colors.onPrimaryContainer, opacity: 0.8 }}>Show pull-tab on screen edge</Text>
        </View>
        <M3Switch
          value={serviceEnabled}
          onValueChange={toggleService}
          disabled={!permissionGranted}
        />
      </Pressable>

      <Animated.View style={{ flex: 1, transform: [{ translateX: slideAnim }] }} {...swipeResponder.panHandlers}>

        {/* Handle tab */}
        <View style={{ display: activeTab === "handle" ? "flex" : "none", flex: 1 }}>
          <ScrollView style={s.scroll} contentContainerStyle={s.scrollContent}>
            <View style={s.section}>
              <View style={s.settingRow}>
                <Text variant="bodyLarge" style={s.settingLabel}>Side</Text>
                <SegmentedButtons
                  style={{ flex: 1 }}
                  density="small"
                  value={pill.side}
                  onValueChange={v => setPill(p => ({ ...p, side: v as PillSettings["side"] }))}
                  buttons={[
                    { value: "left", label: "Left" },
                    { value: "right", label: "Right" },
                    { value: "both", label: "Both" },
                  ]}
                />
              </View>
              <Divider style={s.divider} />
              <View style={s.settingRow}>
                <Text variant="bodyLarge" style={s.settingLabel}>Theme</Text>
                <SegmentedButtons
                  style={{ flex: 1 }}
                  density="small"
                  value={themeChoice}
                  onValueChange={v => {
                    const t = v as typeof themeChoice;
                    setThemeChoice(t);
                    const resolved = t === 'system' ? appTheme : t;
                    setPill(p => ({ ...p, theme: resolved, themeChoice: t }));
                  }}
                  buttons={[
                    { value: "dark", label: "Dark" },
                    { value: "light", label: "Light" },
                    { value: "system", label: "System" },
                  ]}
                />
              </View>
              <Divider style={s.divider} />
              <View style={[s.settingRow, { alignItems: "flex-start" }]}>
                <Text variant="bodyLarge" style={[s.settingLabel, { paddingTop: 6 }]}>Color</Text>
                <View style={{ flex: 1 }}>
                  <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8 }}>
                    {PANEL_COLORS.map(c => {
                      const sel = pill.panelColor === c.key;
                      return (
                        <Pressable
                          key={c.key}
                          accessibilityLabel={c.key === "" ? "Theme color" : c.key}
                          onPress={() => { setPill(p => ({ ...p, panelColor: c.key })); setShowHexInput(false); }}
                        >
                          <View style={[s.swatchRing, { borderColor: sel ? colors.primary : "transparent" }]}>
                            {c.key === "" ? (
                              <View style={[s.swatch, { flexDirection: "row" }]}>
                                <View style={{ flex: 1, backgroundColor: BASELINE.dark.surfaceContainer }} />
                                <View style={{ flex: 1, backgroundColor: colors.primary }} />
                                <View style={{ flex: 1, backgroundColor: BASELINE.light.surfaceContainer }} />
                              </View>
                            ) : (
                              <View style={[s.swatch, { backgroundColor: c.key }]} />
                            )}
                          </View>
                        </Pressable>
                      );
                    })}
                    {/* Custom swatch */}
                    {(() => {
                      const isCustom = pill.panelColor !== "" && !PANEL_COLORS.some(c => c.key === pill.panelColor);
                      return (
                        <Pressable
                          accessibilityLabel="Custom color"
                          onPress={() => { setHexInput(isCustom ? pill.panelColor : ""); setShowHexInput(v => !v); }}
                        >
                          <View style={[s.swatchRing, { borderColor: isCustom ? colors.primary : "transparent" }]}>
                            {isCustom ? (
                              <View style={[s.swatch, { backgroundColor: pill.panelColor }]} />
                            ) : (
                              <View style={[s.swatch, { backgroundColor: colors.surfaceContainerHighest, justifyContent: "center", alignItems: "center" }]}>
                                <MaterialCommunityIcons name="pencil-outline" size={14} color={colors.onSurfaceVariant} />
                              </View>
                            )}
                          </View>
                        </Pressable>
                      );
                    })()}
                  </View>
                  {showHexInput && (
                    <View style={{ marginTop: 12 }}>
                      <ColorPicker
                        value={/^#[0-9A-Fa-f]{6}$/.test(pill.panelColor) ? pill.panelColor : colors.primary}
                        onChangeJS={({ hex }) => setHexInput(hex.toUpperCase())}
                        onCompleteJS={({ hex }) => {
                          const h = hex.toUpperCase();
                          setPill(p => ({ ...p, panelColor: h }));
                          setHexInput(h);
                        }}
                      >
                        <HueCircular style={{ alignSelf: "center", height: 220 }} containerStyle={{ backgroundColor: colors.surfaceContainer, justifyContent: "center", alignItems: "center" }}>
                          <Panel1 style={{ height: 114, width: 114 }} />
                        </HueCircular>
                      </ColorPicker>
                      <View style={{ flexDirection: "row", alignItems: "center", marginTop: 10, gap: 8 }}>
                        <TextInput
                          mode="outlined"
                          dense
                          label="Hex"
                          value={hexInput}
                          onChangeText={setHexInput}
                          placeholder="#RRGGBB"
                          autoCapitalize="characters"
                          maxLength={7}
                          style={{ flex: 1, backgroundColor: colors.surfaceContainer }}
                          onSubmitEditing={applyHex}
                        />
                        <Button mode="contained-tonal" onPress={applyHex}>Apply</Button>
                      </View>
                    </View>
                  )}
                </View>
              </View>
              <Divider style={s.divider} />
              <SliderRow label="Position" min={0} max={1} step={0.01}
                value={pill.position} display={pill.position.toFixed(2)}
                leftEdge="Top" rightEdge="Bot"
                onChange={v => setPill(p => ({ ...p, position: v }))}
                colors={colors} s={s} />
              <Divider style={s.divider} />
              <SliderRow label="Height" min={40} max={200} step={1}
                value={pill.height} display={`${Math.round(pill.height)}`}
                onChange={v => setPill(p => ({ ...p, height: Math.round(v) }))}
                colors={colors} s={s} />
              <Divider style={s.divider} />
              <SliderRow label="Width" min={2} max={40} step={1}
                value={pill.width} display={`${Math.round(pill.width)}`}
                onChange={v => setPill(p => ({ ...p, width: Math.round(v) }))}
                colors={colors} s={s} />
              <Divider style={s.divider} />
              <SliderRow label="Opacity" min={0} max={1} step={0.05}
                value={pill.opacity} display={pill.opacity.toFixed(2)}
                onChange={v => setPill(p => ({ ...p, opacity: parseFloat(v.toFixed(2)) }))}
                colors={colors} s={s} />
            </View>
          </ScrollView>
        </View>

        {/* Behavior tab */}
        <View style={{ display: activeTab === "behavior" ? "flex" : "none", flex: 1 }}>
          <ScrollView style={s.scroll} contentContainerStyle={s.scrollContent}>
            <View style={s.section}>
              {switchRow("Auto-hide in fullscreen", overlay.autoHideFullscreen,
                v => setOverlay(p => ({ ...p, autoHideFullscreen: v })),
                "Hide pull-tab when an app is fullscreen")}
              <Divider style={s.divider} />
              {switchRow("Show app labels", overlay.showLabels,
                v => setOverlay(p => ({ ...p, showLabels: v })))}
              <Divider style={s.divider} />
              {switchRow("Recent apps", overlay.showRecentApps,
                v => {
                  if (v && !usagePerm) {
                    Sidebar.requestUsageAccessPermission();
                    return;
                  }
                  setOverlay(p => ({ ...p, showRecentApps: v }));
                },
                "Show 4 most recently used apps at the top of the panel (requires Usage Access)")}
              <Divider style={s.divider} />
              {switchRow("Show keyboard on All Apps", overlay.showKeyboardOnAllApps,
                v => setOverlay(p => ({ ...p, showKeyboardOnAllApps: v })),
                "Auto-focus the search field and pop up the keyboard when All Apps opens")}
              <Divider style={s.divider} />
              {switchRow("Open apps in freeform windows", overlay.freeformWindows,
                async v => {
                  if (v) {
                    const status = await Sidebar.hasShizukuPermission();
                    if (status === 'not_running') {
                      Alert.alert('Shizuku not running', 'Start Shizuku, then turn this on again.');
                      return;
                    }
                    if (status !== 'granted') {
                      await Sidebar.requestShizukuPermission();
                      Alert.alert('Shizuku permission needed', 'Allow access in the Shizuku prompt, then turn this on again.');
                      return;
                    }
                  }
                  setOverlay(p => ({ ...p, freeformWindows: v }));
                },
                "Launch apps as floating windows via Shizuku")}
              {overlay.freeformWindows && (
                <>
                  <Divider style={s.divider} />
                  {switchRow("Open in freeform on tap", overlay.freeformOnTap,
                    v => setOverlay(p => ({ ...p, freeformOnTap: v })),
                    "Off: tap opens fullscreen, long-press to open floating")}
                </>
              )}
              <Divider style={s.divider} />
              {switchRow("Vibration feedback", overlay.vibration,
                v => setOverlay(p => ({ ...p, vibration: v })))}
              <Divider style={s.divider} />
              {switchRow("Panel outline", overlay.panelOutline,
                v => setOverlay(p => ({ ...p, panelOutline: v })))}
              <Divider style={s.divider} />
              <SliderRow label="Sensitivity" min={8} max={48} step={1}
                value={overlay.sensitivity} display={`${overlay.sensitivity}`}
                leftEdge="High" rightEdge="Low"
                onChange={v => setOverlay(p => ({ ...p, sensitivity: Math.round(v) }))}
                colors={colors} s={s} />
            </View>

            <View style={s.section}>
              {switchRow("Pill gestures", overlay.gesturesEnabled,
                v => setOverlay(p => ({ ...p, gesturesEnabled: v })))}
              {overlay.gesturesEnabled && GESTURES.map(({ key, label }) => {
                const current = GESTURE_ACTIONS.find(a => a.value === overlay[key])?.label ?? 'Off';
                return (
                  <View key={key}>
                    <Divider style={s.divider} />
                    <Menu
                      visible={gestureMenuOpen === key}
                      onDismiss={() => setGestureMenuOpen(null)}
                      anchorPosition="bottom"
                      contentStyle={{ backgroundColor: colors.surfaceContainer }}
                      style={{ marginLeft: 180 }}
                      anchor={
                        <List.Item
                          title={label}
                          style={{ paddingHorizontal: 8, paddingLeft: 24 }}
                          onPress={() => setGestureMenuOpen(key)}
                          right={() => (
                            <View style={{ flexDirection: "row", alignItems: "center", gap: 4 }}>
                              <Text variant="labelLarge" style={{ color: colors.primary }}>{current}</Text>
                              <Icon source="menu-down" size={24} color={colors.onSurfaceVariant} />
                            </View>
                          )}
                        />
                      }
                    >
                      {GESTURE_ACTIONS.map(a => (
                        <Menu.Item
                          key={a.value}
                          title={a.label}
                          trailingIcon={overlay[key] === a.value ? "check" : undefined}
                          titleStyle={overlay[key] === a.value ? { color: colors.primary } : undefined}
                          onPress={() => { setOverlay(p => ({ ...p, [key]: a.value })); setGestureMenuOpen(null); }}
                        />
                      ))}
                    </Menu>
                  </View>
                );
              })}
            </View>
          </ScrollView>
        </View>

        {/* Control tab */}
        <View style={{ display: activeTab === "control" ? "flex" : "none", flex: 1 }}>
          <ScrollView style={s.scroll} contentContainerStyle={s.scrollContent}>
            <View style={s.section}>
              {/* Quick controls header — enable toggle + expand/collapse */}
              <List.Item
                title="Quick Controls"
                titleStyle={{ fontWeight: "500" }}
                onPress={toggleQuickControls}
                style={{ paddingHorizontal: 8 }}
                right={() => (
                  <View style={{ flexDirection: "row", alignItems: "center", gap: 8 }}>
                    <M3Switch
                      value={overlay.quickControlsEnabled}
                      onValueChange={v => setOverlay(p => ({ ...p, quickControlsEnabled: v }))}
                    />
                    <Animated.View style={{
                      transform: [{ rotate: expandAnim.interpolate({ inputRange: [0, 1], outputRange: ['0deg', '180deg'] }) }],
                    }}>
                      <Icon source="chevron-down" size={24} color={colors.onSurfaceVariant} />
                    </Animated.View>
                  </View>
                )}
              />
              {/* Animated accordion body */}
              <Animated.View style={{ overflow: 'hidden', maxHeight: expandAnim.interpolate({ inputRange: [0, 1], outputRange: [0, 2000] }) }}>
                <Divider style={s.divider} />
                <Text variant="titleSmall" style={s.sectionTitle}>Active controls · long-press to reorder</Text>
                <DraggableFlatList
                  horizontal
                  data={orderedTiles.filter(t => overlay[t.key as TileKey])}
                  keyExtractor={item => item.id}
                  scrollEnabled
                  showsHorizontalScrollIndicator={false}
                  contentContainerStyle={s.controlStrip}
                  renderItem={({ item, drag, isActive }: RenderItemParams<typeof CONTROL_TILES[number]>) => (
                    <ScaleDecorator>
                      <Pressable onLongPress={drag} delayLongPress={150} style={[s.controlCell, isActive && s.controlCellActive]}>
                        <View style={s.controlIconCircle}>
                          <MaterialCommunityIcons name={item.icon} size={24} color={colors.onPrimaryContainer} />
                        </View>
                        <Text variant="labelSmall" style={s.controlCellLabel} numberOfLines={1}>{item.label}</Text>
                      </Pressable>
                    </ScaleDecorator>
                  )}
                  onDragEnd={({ data }) => {
                    const disabledIds = orderedTiles.filter(t => !overlay[t.key as TileKey]).map(t => t.id);
                    setOverlay(p => ({ ...p, controlTilesOrder: [...data.map(t => t.id), ...disabledIds] }));
                  }}
                />
                <Divider style={s.divider} />
                <Text variant="titleSmall" style={s.sectionTitle}>All controls</Text>
                <View style={s.controlGrid}>
                  {ALL_CONTROLS.map(item => {
                    const enabled = !!overlay[item.key as AllKey];
                    return (
                      <Pressable
                        key={item.key}
                        style={s.controlGridCell}
                        accessibilityRole="checkbox"
                        accessibilityState={{ checked: enabled }}
                        onPress={() => setOverlay(p => ({ ...p, [item.key]: !enabled }))}
                      >
                        <View style={[s.controlIconCircle, !enabled && s.controlIconCircleOff]}>
                          <MaterialCommunityIcons name={item.icon} size={24} color={enabled ? colors.onPrimaryContainer : colors.onSurfaceVariant} />
                          {enabled && (
                            <View style={s.checkBadge}>
                              <MaterialCommunityIcons name="check" size={12} color={colors.onPrimary} />
                            </View>
                          )}
                        </View>
                        <Text variant="labelSmall" style={s.controlCellLabel} numberOfLines={1}>{item.label}</Text>
                      </Pressable>
                    );
                  })}
                </View>
              </Animated.View>
            </View>

            <View style={s.section}>
              {(() => {
                const granted = [permissionGranted, dndPerm, writePerm, usagePerm].filter(Boolean).length;
                return (
                  <List.Subheader style={{ color: colors.primary }}>
                    {`Permissions · ${granted} of 4 granted`}
                  </List.Subheader>
                );
              })()}
              {permissionRow("Display over other apps", !!permissionGranted, "Required to show the sidebar handle", Sidebar.requestOverlayPermission)}
              <Divider style={s.divider} />
              {permissionRow("Do Not Disturb", dndPerm, "Required for DND control tile", Sidebar.requestDndPermission)}
              <Divider style={s.divider} />
              {permissionRow("Auto-rotate & Brightness", writePerm, "Required to modify system settings", Sidebar.requestWriteSettingsPermission)}
              <Divider style={s.divider} />
              {permissionRow("Usage Access", usagePerm, "Required for Recent apps", Sidebar.requestUsageAccessPermission)}
            </View>
            <Button mode="contained" icon="cog-outline" onPress={() => Linking.openSettings()}>
              Open app settings
            </Button>
          </ScrollView>
        </View>

        {/* Apps tab — lazy-mounted so DraggableFlatList first renders while visible */}
        {appsTabMountedRef.current && <View style={{ display: activeTab === "apps" ? "flex" : "none", flex: 1 }}>
          <View style={s.appsPane}>
            {/* Left: all apps grid */}
            <View style={s.appsLeft}>
              <Searchbar
                style={s.search}
                placeholder="Search apps"
                value={query}
                onChangeText={setQuery}
                elevation={0}
              />
              {appsLoading ? (
                <ActivityIndicator style={{ marginTop: 32 }} />
              ) : (
                <FlatList
                  data={filteredApps}
                  keyExtractor={item => item.packageName}
                  renderItem={renderAppCell}
                  numColumns={3}
                  extraData={favSet}
                  contentContainerStyle={s.appGrid}
                  showsVerticalScrollIndicator={false}
                />
              )}
            </View>

            <View style={s.paneDiv} />

            {/* Right: favorites */}
            <View style={s.appsRight}>
              <Text variant="titleSmall" style={s.favHeader}>Favorites</Text>
              <DraggableFlatList
                data={listData}
                keyExtractor={item => item.key}
                renderItem={renderFavItem}
                onDragEnd={({ data }) => setListData(data)}
                containerStyle={{ flex: 1 }}
                showsVerticalScrollIndicator={false}
                ListEmptyComponent={
                  <Text variant="bodyMedium" style={s.favEmpty}>Tap apps on the left to add.</Text>
                }
              />
              <Button
                mode="contained"
                style={s.saveBtn}
                onPress={saveFavs}
                loading={appsSaving}
                disabled={appsSaving}
              >
                {appsSaving ? "Saving…" : "Save"}
              </Button>
            </View>
          </View>
        </View>}

      </Animated.View>

      {/* M3 Navigation Bar */}
      <BottomNavigation.Bar
        navigationState={navState}
        onTabPress={({ route }) => changeTab(route.key as Tab)}
        style={{ backgroundColor: colors.surfaceContainer }}
      />
    </View>
  );
}
