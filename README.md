# firetv-sitewrap

Turn any website into its own app on an **Amazon Fire TV** (or any Android TV). Each app gets its own name, the site's own logo, a splash screen and an on-screen menu, and is built to be driven with the normal Fire TV remote.

No Android Studio and no Gradle: one small shell script builds a signed APK, and GitHub Actions can build it for you and put it straight onto the TV.

## What you get

- **Animated northern-lights intro** with its own opening sound (turn it off in the menu), which stays up until the site has drawn its content, a loading bar in the site's own colours, and a **"can't reach the site" page** with Try again / Home / Exit that reloads by itself when the network comes back.
- **Slide-in menu** (press **Menu**): home, back / forward, reload, remote mode, text size, intro sound, sleep timer, ad blocking, check for updates, clear cookies & data, exit.
- **Remembers the last page** you were on.
- **Screen stays on only while a video plays**, so the Fire TV screensaver still works on menus.
- **Press Back twice to exit**, so you don't leave by accident.
- **Mouse-style pointer** (hold **Menu**) for sites that don't work with arrow keys.
- **Updates itself**: apps published by GitHub Actions offer new versions on their own.
- Optional per app: show the site as a **TV, desktop or phone**; **text size**; **stay on one website**; **block ads and trackers**; a **browser build** with an address bar and bookmarks.

## Remote controls

| Button | Action |
|---|---|
| Arrow keys / Centre | Move between items / click, using the site's own TV navigation. While a video player is on screen the app moves between the player's buttons itself, so the player can't use the arrows to skip or change the volume. About 3.5 s after you stop pressing buttons during playback the controls fade away; the next press brings them back on the same button |
| Menu | Open the menu |
| Hold Menu | Switch between D-pad mode and the mouse-style pointer |
| Back | Close the menu, exit fullscreen video, go back a page (with no pages left: the site's home page); on the home page, press twice to exit |
| Play/Pause | Play or pause the page's video |
| Rewind / Fast-forward | Skip 10 s back / forward (with the pointer: scroll the page) |
| Previous / Next | Jump to start / end of the video |
| Volume | Changes the Fire TV volume |

### Browser build

The **browser build** (`browser` option) is meant for sites that were not designed for TVs. It adds:

- **Search or type address** and **bookmarks** in the menu (in the bookmark list, press Right to delete one).
- Items that only look clickable are made selectable with the arrows and outlined in the app's colour; Centre clicks the selected item, or plays/pauses the video if nothing is selected.
- The app moves between items itself and never passes the arrow keys to the page, so a site's video player can't take them over (for example Up / Down changing the volume). Video controls that hide themselves stay visible while you move around.
- When a site opens a menu or dialog (for example a player's Servers list), the arrows stay inside it, and Back closes it and returns to where you were.
- Centre sends a real tap to the selected item, so buttons such as Fullscreen work.
- Picture-in-picture buttons are hidden: picture-in-picture can't work inside an Android web view.

## Build an app with GitHub Actions (no tools needed)

1. Fork this repo, and set up a [signing key](#signing-key) so your apps can be updated later.
2. Open the **Actions** tab, choose **Build a website app (APK)**, click **Run workflow**.
3. Enter an app name and a URL (for example `YouTube TV` and `https://www.youtube.com/tv`), pick any options, and run it.
4. When it finishes, the run page shows a **download link for each app**.

To update an app, run the workflow again with **the same name**. Use **Run workflow**, not **Re-run**: a re-run rebuilds the old code.

| Option | What it does |
|---|---|
| Remote mode | Start with D-pad navigation (sites made for TVs) or the pointer |
| Browser build | Address bar, bookmarks and D-pad helpers |
| Show the site as | `tv`, `desktop` or `mobile`; some sites only work well in one of these |
| Text size | 85 % to 175 % |
| Stay on this website | Links to other websites are blocked (for kids or a kiosk) |
| Block ads | Blocks common ad and tracker servers; some sites may break, and it may go against a site's terms |
| Icon link | An image to use as the icon, if you don't want the site's own |
| Publish | Puts the APK on a GitHub release for installing from the TV and for in-app updates |

### Build several apps at once

List them in [`apps.txt`](apps.txt), one per line, and run **Build all apps (apps.txt)** (it also runs by itself whenever you change `apps.txt`):

```
YouTube TV | https://www.youtube.com/tv | mode=dpad
Browser    | https://www.google.com     | browser=true adblock=true
Wikipedia  | https://www.wikipedia.org  | agent=desktop zoom=130 lock=true
```

Options: `mode=dpad|cursor  browser=true|false  agent=tv|desktop|mobile  zoom=100  lock=true|false  adblock=true|false  icon=https://...  sound=https://.../intro.mp3`

## Install on the Fire TV

### From the TV, with Downloader (no computer)

1. Fire TV: Settings > My Fire TV > Developer Options > **Install unknown apps**: turn it on for **Downloader** (install Downloader from the Amazon Appstore first).
2. Open Downloader and type the link shown on the Actions run page, e.g. `https://github.com/<you>/firetv-sitewrap/releases/download/app-youtube_tv/youtube_tv.apk`.
3. Choose **Install**.

The first time an app installs one of its own updates, Fire TV asks you to allow that app to install apps: turn it on and press Back.

### From a computer, with adb

1. Fire TV: Settings > My Fire TV > Developer Options: turn on **ADB debugging**.
2. Find the TV's IP: Settings > My Fire TV > About > Network.
3. On your computer, with [adb](https://developer.android.com/tools/releases/platform-tools) installed (macOS: `brew install --cask android-platform-tools`):

```bash
adb connect TV_IP:5555        # accept the prompt on the TV
adb install -r youtube_tv.apk
```

Use `adb install -r` to update (needs the same signing key), and `adb uninstall com.sitewrap.<name>` to remove (the package name is printed by the build).

## Signing key

Android only lets an app be updated by an APK signed with the same key.

- **Locally**, a key is generated on the first build in `keys/sitewrap.jks` (git-ignored). Keep it.
- **On GitHub Actions**, nothing is kept between runs, so without a stored key every run signs with a new throwaway key and a later build cannot update an installed app. To keep one key, create it once and save it as repository secrets (Settings > Secrets and variables > Actions):

```bash
keytool -genkeypair -keystore sitewrap.jks -alias sw -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=SiteWrap"
base64 -w0 sitewrap.jks    # macOS: base64 -i sitewrap.jks | pbcopy
```

| Secret | Value |
|---|---|
| `KEYSTORE_B64` | the base64 output |
| `KEYSTORE_PASS` | the password you chose |
| `KEY_ALIAS` | `sw` (optional) |

Keep the key private: anyone who has it can sign APKs that replace your installed apps.

## Build locally (Ubuntu / Debian / WSL)

```bash
sudo apt install aapt apksigner zipalign dalvik-exchange libandroid-23-java python3-pil fonts-dejavu-core default-jdk-headless
bash build.sh "YouTube TV" "https://www.youtube.com/tv" dpad
URLBAR=true ADBLOCK=true bash build.sh "Browser" "https://www.google.com"
bash ci/build-list.sh apps.txt      # every app in the list
```

The APK is written to `out/`. Options are environment variables: `URLBAR`, `AGENT`, `ZOOM`, `LOCK`, `ADBLOCK`, `ICON_URL`, `UPDATE_REPO` (see the top of [`build.sh`](build.sh)), plus `KEYSTORE_B64` / `KEYSTORE_PASS` / `KEY_ALIAS` for the signing key.

## Build on a Mac (or any computer with Docker)

Builds inside Docker and signs with your own key, so nothing goes to GitHub. Use this for files you don't want in a public repo, such as your own intro sound.

```bash
bash ci/local-build.sh "Genius" "https://example.com"
INTRO_SOUND=~/Downloads/intro.mp3 bash ci/local-build.sh "Genius" "https://example.com"
adb install -r out/genius.apk
```

It asks for your key's password (key: `~/sitewrap.jks`, or set `KEYSTORE=`). The other options are the same environment variables as `build.sh`.

## Custom intro sound

`INTRO_SOUND` (a file or a link; `.mp3`, `.ogg`, `.wav` or `.m4a`, up to 5 MB) replaces the built-in opening sound. It plays while the northern lights are on screen and fades out when the site appears, so a long song is cut short smoothly. The menu's **Intro sound** switch turns it off. Only use sounds you have the rights to.

## Limits

- **Google sign-in does not work** inside any WebView-based app (Google blocks it). Sites with their own login or a TV-code sign-in are fine.
- Media buttons control standard HTML5 `<video>` elements. Players using custom or cross-origin frames may ignore them, and some players use the arrow keys themselves (for example Up / Down for volume).
- In-app updates and Downloader links need the repo to be **public**.
- Not affiliated with, or endorsed by, the websites you wrap. Respect each site's terms of use.

## How it works

`tpl/MainActivity.java` is a full-screen `WebView` with remote-key handling, fullscreen video support, and a native interface (intro, menu, error page, pointer) drawn in code with no libraries. `tpl/page.js` runs inside pages: D-pad navigation, focus outline, menu handling and the picture-in-picture blocker. `make_icons.py` fetches the site's logo and draws the icon and banner in matching colours. `build.sh` fills in the templates, compiles, dexes, packages, aligns and signs. `ci/publish.sh` uploads each APK to a GitHub release named `app-<name>`, whose notes carry the version number the apps check for updates.

## License

MIT
