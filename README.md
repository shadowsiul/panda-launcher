# Panda Launcher

A home screen launcher for Android phones, tablets, TVs and projectors (Android 8.0 and up). Written in Kotlin with
Android's own views and no third-party libraries.

## Tested on

- OnePlus 8T
- Samsung Galaxy S20+

## Using it

- **Swipe up** for all apps and search. Swipe down to close, or sideways to change tab.
- **Hold an app in the drawer** to move it to a tab or hide it. **Hold a tab** to rename or delete it.
- **Hold an icon** for its menu, or keep holding and move it to rearrange. Hold it at the screen edge to change page.
- **Hold an empty spot** for widgets, wallpaper, settings and locking the layout.
- **Double-tap an empty spot** to turn the screen off (Android 9 and up; switch it on in Panda Settings).
- **Hold a widget** and choose Resize, then drag the handles.
- **Settings** (hold an empty spot, or the button beside the drawer's search) has the default home app, light or dark theme, wallpaper scrolling, layout lock,
  double-tap, tabs, hidden apps and grid size.
- **Storage widget** is built in: find it under Panda Launcher in the widget list. Tap it to switch light or dark.
- **Wallpaper** (hold an empty spot): choose a photo, then drag and zoom it to fit. On a tablet, turn it to adjust
  each direction separately. More wallpapers opens the ones on your device.
- **Updates**: Panda looks for a new version once a day. You can also check from Settings, Check for updates.
- **Home** returns to the first page.

## On a TV or projector

Panda switches to a TV layout by itself: a clock, your favorites and all your apps as big tiles, used with a remote.
If it doesn't, press an arrow button and it offers to. You can also set it in Settings (or Options), TV layout.

- **OK** opens an app. **Hold OK** (or press Menu) for favorites, move, hide, app info and uninstall.
- **Move** a favorite with the arrows, then press OK.
- **Options** has the background, tiles per row, hidden apps, other home screens and updates.
- **Other home screens** opens the one your device came with. On a projector, that can be the only way to its HDMI
  input, keystone or focus settings, so don't disable it before you've checked.

### If the Home button keeps opening the old launcher

Choose Options, Make this my home screen, Take over the Home button. It uses an accessibility service that brings Panda
forward when the old launcher appears. It is told which screen opens, but can't see what's on it.

If the device hides its accessibility settings, turn on USB or network debugging and run one of these from a computer.
The first makes Panda the home app. The second turns on the Home button service, replacing any other accessibility service:

```
adb shell cmd package set-home-activity com.shadowsiul.pandalauncher/.LauncherActivity
adb shell settings put secure enabled_accessibility_services com.shadowsiul.pandalauncher/com.shadowsiul.pandalauncher.tv.HomeButtonService
```

## Building

Open the folder in Android Studio and press Run, or run `gradlew.bat assembleDebug`.
The APK ends up in `app/build/outputs/apk/debug/`.

Pushing to GitHub also builds it: see the Actions tab.

`app/debug.keystore` is a throwaway key for test builds only. Anyone can read it, so published versions are
signed with a private key instead. Android won't install one over the other.

## Publishing an update

1. Change `appVersion` at the top of `app/build.gradle.kts`, for example from 1.7 to 1.8.
2. Commit and push to `main`. The commit message is what people see as the release notes.

GitHub then builds, signs and publishes the release, and the app finds it. Pushes that don't change the
version are only built, not published.

First-time setup:

1. Run `tools/make-signing-key.bat`. It makes the private key in `panda-launcher-key` in your user folder.
2. Add the repository secrets `SIGNING_KEY` and `SIGNING_PASSWORD` from the two text files there
   (Settings, Secrets and variables, Actions).
3. Make the repository public, or the app can't see its releases.

Keep a backup of the `panda-launcher-key` folder. Without the key, you can't update installed copies.

## Code

| File | What it does |
| --- | --- |
| `LauncherActivity.kt` | Ties everything together: menus, dragging, adding widgets |
| `HomeLayout.kt` | Where items sit on the grid. Pure logic, unit tested |
| `LayoutStore.kt` | Saves the home screen |
| `SettingsActivity.kt` | The settings screen and saved preferences |
| `ScreenOff.kt` | Accessibility service that turns the screen off, and double-tap detection |
| `ThemedActivity.kt` | Light and dark theme for every screen |
| `Apps.kt` | Loads apps and icons, notices installs and uninstalls |
| `HomeViews.kt` | Icons, grid pages, page swiping |
| `DragLayer.kt` | Touch handling for dragging and the swipe up |
| `Panels.kt` | App drawer and search |
| `DrawerConfig.kt` | Drawer tabs and hidden apps. Pure logic, unit tested |
| `StorageInfo.kt`, `StorageWidgetProvider.kt`, `StorageLook.kt` | The built-in storage widget |
| `WallpaperActivity.kt` | Choosing a photo and setting it as the wallpaper |
| `Framing.kt` | Which part of the photo to show. Pure logic, unit tested |
| `tv/SettingsPages.kt` | Finds Android's settings pages on TVs |
| `tv/HomeButton.kt` | Brings Panda back when a projector opens its own home screen |
| `tv/TvMode.kt` | Decides whether to use the TV layout |
| `tv/TvHome.kt` | The TV home screen, its menus and remote control |
| `tv/TvArrangement.kt` | Favorites, order and hidden apps on a TV. Pure logic, unit tested |
| `tv/TvApps.kt`, `tv/TvViews.kt` | Finding apps, and drawing their tiles |
| `tv/BackgroundActivity.kt`, `tv/Backgrounds.kt` | The TV background |
| `Updates.kt` | Finds, downloads and installs new versions |
| `Widgets.kt` | Widget hosting, picker and resizing |
