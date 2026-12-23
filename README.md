# firetv-sitewrap

Turn any website into its own app on an **Amazon Fire TV** (or any Android TV). Each app gets its own name and icon, shows up in the launcher, and is built to be driven with the normal Fire TV remote.

No Android Studio and no Gradle: one small shell script builds a signed APK.

## Remote controls

| Button | Action |
|---|---|
| Arrow keys / Centre | Move between items / click (items that only look clickable are made selectable and outlined in blue) |
| Back | Exit fullscreen video, then go back a page, then close the app |
| Play/Pause | Play or pause the page's video |
| Rewind / Fast-forward | Skip 10 s back / forward |
| Previous / Next | Jump to start / end of the video |
| Left / Right while a video plays (browser build) | Skip 10 s |
| Volume | Changes the Fire TV volume |
| Menu | Switch between D-pad mode and a mouse-style cursor |
| Hold Menu (browser build) | Type an address or search |

The **browser build** (`browser` option below) also remembers the last page you visited.

## Get an APK (no tools needed): GitHub Actions

1. Fork this repo.
2. Open the **Actions** tab, choose **Build a website app (APK)**, click **Run workflow**.
3. Enter an app name and a URL (for example `YouTube TV` and `https://www.youtube.com/tv`), then run it.
4. When it finishes, download the `apk` artifact from the run page and unzip it.

## Build locally (Ubuntu / Debian / WSL)

```bash
sudo apt install aapt apksigner zipalign dalvik-exchange libandroid-23-java python3-pil default-jdk-headless
bash build.sh "YouTube TV" "https://www.youtube.com/tv" dpad
URLBAR=true bash build.sh "Browser" "https://www.google.com" dpad   # address bar + remembers last page
```

The APK is written to `out/`. A signing key is generated on first build in `keys/` (keep it if you want to update installed apps later; it is git-ignored).

## Install on the Fire TV

1. Fire TV: Settings > My Fire TV > Developer Options: turn on **ADB debugging** and **Install unknown apps**.
2. Find the TV's IP: Settings > My Fire TV > About > Network.
3. On your computer, with [adb](https://developer.android.com/tools/releases/platform-tools) installed:

```bash
adb connect TV_IP:5555        # accept the prompt on the TV
adb install -r out/youtube_tv.apk
```

The app appears in the apps row. Use `adb install -r` to update, and `adb uninstall com.sitewrap.<name>` to remove (the package name is printed by the build).

## Limits

- **Google sign-in does not work** inside any WebView-based app (Google blocks it). Sites with their own login or a TV-code sign-in are fine.
- Websites' own ads still show; this only makes a site open like an app.
- Media buttons control standard HTML5 `<video>` elements. Players using custom or cross-origin frames may ignore them.
- Not affiliated with, or endorsed by, the websites you wrap. Respect each site's terms of use.

## How it works

`tpl/MainActivity.java` is a full-screen `WebView` with a TV user agent, remote-key handling, fullscreen video support and a small script that makes clickable page elements focusable. `build.sh` fills in the manifest, generates an icon and banner, compiles, dexes, aligns and signs with the packages above.

## License

MIT
