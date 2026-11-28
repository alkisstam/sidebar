# Sidebar

An Android overlay sidebar for quick access to favorite apps. A pull-tab handle sits on the screen edge and opens a floating panel with quick controls and a grid of your chosen apps.

## Features

- **Pull-tab handle** on the screen edge — left, right, or both sides simultaneously — with configurable vertical position, size (down to 2 dp), and opacity (down to fully transparent)
- **Pill gestures**: swipe in, swipe up, swipe down, and double tap each map to a configurable action — open panel, expand notifications, expand quick settings, or open all apps
- **Slim sidebar panel** (64 dp column): Tools button at top, circular app icons below; tap any app to launch it
- **Tools panel**: opens beside the sidebar with quick-control tiles in a 3-column grid — Torch, Auto-rotate, Auto-brightness, Ringer, Quick Share, Power, QR scanner, Do Not Disturb; drag-to-reorder tiles from settings
- **Brightness and volume sliders** in the tools panel; volume panel with independent Media, Ring, Notification, and Alarm sliders
- **Recent apps**: top rows of the sidebar show the four most recently used apps (cached async for fast panel open); requires Usage Access permission
- **All Apps drawer**: centered overlay with a 4-column alphabetical grid of all installed apps, live search bar, optional auto-keyboard with first-result highlight and Enter-to-launch
- **Freeform windows** (optional, via [Shizuku](https://shizuku.rikka.app/)): launch apps as floating windows with an overlay title bar (drag to move, maximize, close) and a resize handle; choose whether a tap opens floating or fullscreen. Device-wide freeform settings are restored when the last window closes
- **Long-press context menu** on any app icon: Open, or Open in Fullscreen / Open Floating when freeform is enabled
- **Drag-to-reorder favorites** via long-press on the drag indicator in the open panel
- Persists across reboots via a foreground service and boot receiver
- Auto-hides in fullscreen apps (configurable); battery-friendly polling that pauses when the screen is off
- **Material 3 / Material You** throughout: the config UI (react-native-paper) and the overlay (Material Components) both use dynamic wallpaper colors on Android 12+; four tabs (Handle, Behavior, Control, Apps) with swipe navigation
- **Handle tab**: side (left / right / both), theme (dark / light / system), panel color picker (8 presets + color wheel), position, height, width, opacity
- **Behavior tab**: auto-hide in fullscreen, app labels, freeform windows and tap behavior, vibration feedback, panel outline, swipe sensitivity, pill gesture mapping, recent apps toggle, keyboard-on-All-Apps toggle
- **Control tab**: redesigned icon grid with Active Controls strip (drag-to-reorder) and All Controls grid (tap to toggle); permission management for overlay, Do Not Disturb, system settings, and Usage Access

## Gallery

<img src="https://github.com/alkisstam/sidebar/blob/master/assets/images/floating-panel.jpg" alt="Alt text" width="200"> <img src="https://github.com/alkisstam/sidebar/blob/master/assets/images/main-app.jpg" alt="Alt text" width="200"> <img src="https://github.com/alkisstam/sidebar/blob/master/assets/images/main-app3.jpg" alt="Alt text" width="200"> <img src="https://github.com/alkisstam/sidebar/blob/master/assets/images/all-apps-panel.jpg" alt="Alt text" width="200"> 

## Installation

Download the latest APK from the [Releases](https://github.com/alkisstam/sidebar/releases) page and sideload it onto your Android device. Enable "Install from unknown sources" in your device settings if prompted.

## Setup

1. Install dependencies
   ```
   npm install
   ```

2. Connect an Android device and run
   ```
   npx expo run:android
   ```

3. In the app, grant the "Display over other apps" permission, then toggle the service on.

4. Optionally grant **Do Not Disturb** and **Modify system settings** permissions (Control tab) to enable the ringer and brightness controls in the panel.

5. Optionally install and start [Shizuku](https://shizuku.rikka.app/), then enable **Open apps in freeform windows** (Behavior tab) and allow access in the Shizuku prompt.

## Development

Start the Metro bundler:
```
npx expo start
```

The debug build connects to Metro over USB or Wi-Fi. For a standalone build:
```
npx expo run:android --variant release
```

## Project structure

```
app/
  _layout.tsx       Root stack navigator
  index.tsx         Main settings screen (4 tabs: Handle, Behavior, Control, Apps)
modules/
  sidebar.ts        React Native bridge to the native Android module
android/
  app/src/main/java/com/alkisstam/sidebar/
    SidebarOverlayService.kt   Foreground service; floating panel and handle
    SidebarModule.kt           React Native native module
    SidebarPrefs.kt            SharedPreferences keys shared by module and service
    BootReceiver.kt            Auto-start on device boot
```

## License

[MIT](LICENSE) © 2026 alkisstam
