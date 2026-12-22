<img src="docs/logo.svg" width="96" alt="Littlefoot logo: a pixel footprint">

# Littlefoot

A minimal Android launcher with a tiny footprint: it uses very little RAM. It shows your apps as a 3×3 checkerboard of single-color icons, inspired by old Nokia phones, and works with a keypad or a touchscreen.

<p>
  <img src="docs/grid.png" width="200" alt="Grid of nine app icons with the selected app highlighted in white">
  <img src="docs/menu.png" width="200" alt="App menu with Move, Hide, App info, Search and Hidden apps">
  <img src="docs/move.png" width="200" alt="An app highlighted in amber while it is being moved">
  <img src="docs/search.png" width="200" alt="Search results for the letter c">
</p>

## Install

**[Download the latest version](https://github.com/mamen/littlefoot/releases/latest)** on your phone and open the APK file. Android may ask you to allow installing apps from your browser.

Then press Home and choose Littlefoot, or set it in Android's settings under default apps.

It is built for Android 5.0 and newer, but has only been tested on Android 14.

## Features

- Open apps with the arrow keys, number keys or touch
- Search by name
- Move apps into any order
- Hide apps without uninstalling them
- Work profile apps are included
- About 33 KB installed
- No permissions, ads or tracking

## Controls

| Key | Action |
|---|---|
| Arrows, then OK | Select and open an app |
| `1`–`9` | Open the app at that place on the screen |
| `*` or `#` | Search |
| Hold OK, or Menu | Open the app's menu: move, hide, app info, search |
| Back | Cancel a move or close search |

With touch, tap an app to open it and long-press it for the menu.

While moving an app, use the arrows to carry it and OK to place it. You can also tap a square or press `1`–`9` to put it there.

## RAM use

Littlefoot used **13–32 MB** in our readings, usually around 20 MB. The stock launcher on the same phone used about 80 MB in a single reading.

These are total PSS values from `dumpsys meminfo` on one Android 14 phone with a 480×640 screen. Expect different numbers on other phones, especially ones with sharper screens.

It stays small because it:

- is plain Java with no libraries
- keeps icons as small one-byte-per-pixel images
- has no background services or widgets
- draws without the GPU

If scrolling is not smooth on your phone, set `android:hardwareAccelerated` to `true` in `AndroidManifest.xml`. This uses more RAM.

## Size

The app file is about 25 KB and takes up about 33 KB once installed. Your saved app order and Android's own optimized copy of the code can add a little to that.

## Privacy

Littlefoot asks for no permissions, not even internet access, so it cannot send your data anywhere itself.

Like any launcher, it can see which apps are installed, because it has to list them. It stores only your app order and hidden apps, on your phone, and leaves them out of Android's backups.

## Build

You need a JDK (11 or newer) and the Android SDK with build tools 36.0.0 and platform `android-36`. Gradle is not needed.

```bash
./build.sh
```

This creates `build/littlefoot.apk`. The script looks for the SDK in `~/Library/Android/sdk`; set `ANDROID_HOME` if yours is somewhere else. To use other versions, set `BUILD_TOOLS` and `PLATFORM`.

To install your build, turn on USB debugging on your phone, connect it and run:

```bash
adb install -r build/littlefoot.apk
```

An APK you build yourself has a different signature from the released one, so uninstall one before installing the other.

The first build creates `debug.keystore`, which signs the app. Keep a backup: Android only installs updates signed with the same key.

## Good to know

- The grid is always 3×3. On tall screens the squares stretch.
- Apps without their own single-color icon get a converted one, which can look rougher.
- New apps are added at the end once you have moved an app. Until then, the list is alphabetical.
