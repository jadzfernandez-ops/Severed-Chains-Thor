# Severed Chains on the AYN Thor: setup guide

**The Legend of Dragoon**, running natively on Android through Severed Chains, a fan-made rebuild of the game's engine.
This version adds extras for the Thor:

- the lower screen shows a map, the party, battle info, a collection list, a bestiary and skills;
- motion is smoother (battles at 60 fps, towns up to 120 fps);
- optional HD art.

**The game itself is not included.** You need your own copy.

Everything below is on the [release page](https://github.com/jadzfernandez-ops/Severed-Chains-Thor/releases/latest):

- `SeveredChains-1.0.1.apk`: the app;
- `SeveredChains-Thor-kit-1.0.1.zip`: only for the optional HD content (scripts, plus this guide as a page, `Guide.html`).

---

## What you need

- An **AYN Thor** (Android 13).
- **Your own Legend of Dragoon discs (USA), all four**, each as one raw `.bin` image.
  - `.cue`, `.chd`, `.zip` and `.7z` don't work.
  - An `.iso` only works if it's a full raw copy.
- **Free space on the Thor:**
  - about 4 GB for the game;
  - about 7 GB more if you add all the HD content;
  - another 6.5 GB free while the HD content is being copied (each package is copied in whole, then unpacked).
- **For the optional HD content only:**
  - a Windows PC with [Python 3.10+](https://www.python.org/downloads/);
  - [Android platform-tools](https://developer.android.com/tools/releases/platform-tools) (`adb`).

## 1. Install the app

1. On the Thor, open the release page in the browser and download `SeveredChains-1.0.1.apk`.
   - Or download it on a PC and copy it to the Thor over USB (file transfer).
2. Open it on the Thor and install it. If Android asks, allow your browser or file manager to install apps.
   - Or install from a PC with `adb install SeveredChains-1.0.1.apk`.
3. Later updates install over it. **Don't uninstall the app: that deletes your saves.**

## 2. Add your discs

1. Copy your four `.bin` files to the Thor's **Download** folder with USB file transfer.
   - Don't use `adb push` for these: files pushed that way don't show up in Android's file picker.
2. Start **Severed Chains**. On a fresh install it opens the disc screen. Tap **Add discs** and pick the four files.
3. The app copies and unpacks them. The first start takes a few minutes.
4. To come back to this screen later, long-press the app icon and choose **Discs & saves**. That screen also has **Back up saves** and **Restore saves**.

The game is complete at this point. The HD content below is optional.

## 3. Optional HD content

### 3.1 Download it yourself

Put all of these in one folder, for example `C:\LoD-downloads`:

| What | Where | Files |
|---|---|---|
| Repainted backgrounds, title screen and townspeople (Limitless Dragoon, 7.4 GB) | https://github.com/qmqz/Limitless-Dragoon/releases/tag/release-2.0 | `Limitless-Dragoon-2K-1-Characters-and-shared.zip`, `…-2K-2-Disc-1.zip`, `…-2K-3-Discs-2-4-part-1.zip`, `…-2K-4-Discs-2-4-part-2.zip` |
| HD party models (LOD HD Player, 0.8 GB) | https://github.com/daemon2007/LOD-HD-Player/releases/tag/v0.1.6-beta | `LOD-HD-Player-v0.1.6-beta-win64.zip` (**exactly v0.1.6**: the app is built for it) |

The water, world-map sea and HD menus need three small mod files. The script below downloads those by itself.

### 3.2 Build the HD folders on the PC

Download `SeveredChains-Thor-kit-1.0.1.zip` from the release page and unzip it. Open a command prompt in the unzipped folder:

```
python -m pip install pillow
python tools\make_hd_content.py "C:\LoD-downloads" "C:\LoD-hd"
```

The script checks every download against its known checksum. It reads the zips without unpacking them. It writes:

- `C:\LoD-hd\dragoon4k.tar`: repainted scenery, townspeople, water, world-map sea and HD menus;
- `C:\LoD-hd\hd-characters.tar`: the HD party models.

Anything you didn't download is simply skipped.

### 3.3 Copy it to the Thor

1. On the Thor, turn on USB debugging:
   1. Go to Settings → About → tap **Build number** seven times.
   2. Go to Settings → System → Developer options → **USB debugging**.
2. Start Severed Chains once, then close it completely.
3. Connect the Thor to the PC and allow the PC when the Thor asks.
4. On the PC, run:

   ```
   tools\push_to_thor.cmd "C:\LoD-hd"
   ```

5. Start the game.
   - On the Thor, anything missing simply shows the original art.
   - You can delete `C:\LoD-hd` afterwards.

## 4. In the game

**Options → Graphics:**

| Setting | What it does |
|---|---|
| Battle Frame Rate / Field Frame Rate | Smoother motion. Game speed and Addition timing stay the same. |
| HD Scenery | Repainted backgrounds. |
| HD Townspeople | Repainted people in towns. |
| HD Reflective Water / HD World Map Water | Animated water. |
| HD Menus | Redrawn menus and lettering (applies at the next start). |
| HD Portraits | HD faces in the menus, on save cards, on the results screen and on the lower screen. |
| HD Characters | HD party models. |
| Scene Look, Anti-Aliasing, Battery Saver | Picture look and battery use. |

**Lower screen:**

- tabs: Auto, Map, Party, Collection, Bestiary, Skills;
- a **Turbo** button (x3 speed);
- the field menu moves to the lower screen while it's open.

## Please keep in mind

- **Don't pass on your disc images or the HD downloads.** Everyone uses their own copy and downloads the HD files themselves.
- **License:** Severed Chains and the Limitless Dragoon parts are AGPL-3.0. The complete source of this app is [this repository](https://github.com/jadzfernandez-ops/Severed-Chains-Thor) (each release also has it as Source code downloads). If you pass the app on, pass the source on with it.
- This is a private fan project. It's not connected to Sony Interactive Entertainment or the authors of the projects it builds on, and it comes without warranty.

## Support

If you enjoy this port on your Thor, you can buy me a coffee on Ko-fi:

[![Support me on Ko-fi](https://ko-fi.com/img/githubbutton_sm.svg)](https://ko-fi.com/jadsonfernandez)

## Credits

- **Severed Chains:** Legend of Dragoon Modding community.
- **Limitless Dragoon:** qmqz (repainted art, water, world-map sea, HD menus, frame smoothing).
- **LOD HD Player:** daemon2007 (HD party models).
- **Android port with Thor extras:** [jadzfernandez-ops](https://github.com/jadzfernandez-ops/Severed-Chains-Thor).
