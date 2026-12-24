# Panda Launcher

A home screen launcher for Android phones and tablets (Android 8.0 and up). Written in Kotlin with
Android's own views and no third-party libraries.

## Using it

- **Swipe up** for all apps and search. Swipe down to close, or sideways to change tab.
- **Hold an app in the drawer** to move it to a tab or hide it. **Hold a tab** to rename or delete it.
- **Hold an icon** for its menu, or keep holding and move it to rearrange. Hold it at the screen edge to change page.
- **Hold an empty spot** for widgets, wallpaper, settings and locking the layout.
- **Double-tap an empty spot** to turn the screen off (Android 9 and up; switch it on in Panda Settings).
- **Hold a widget** and choose Resize, then drag the handles.
- **Settings** (hold an empty spot, or the button beside the drawer's search) has the default home app, light or dark theme, layout lock,
  double-tap, tabs, hidden apps and grid size.
- **Storage widget** is built in: find it under Panda Launcher in the widget list. Tap it to switch light or dark.
- **Home** returns to the first page.

## Building

Open the folder in Android Studio and press Run, or run `gradlew.bat assembleDebug`.
The APK ends up in `app/build/outputs/apk/debug/`.

Pushing to GitHub also builds it: see the Actions tab, then the `panda-launcher` artifact.

`app/debug.keystore` is a throwaway key kept in the repo so that builds from any computer install over
each other. Make a private key before publishing to an app store.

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
| `Widgets.kt` | Widget hosting, picker and resizing |
