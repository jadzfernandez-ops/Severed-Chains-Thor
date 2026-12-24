# Severed Chains for the AYN Thor (Android)

An Android port of [Severed Chains](https://github.com/Legend-of-Dragoon-Modding/Severed-Chains), the fan-made rebuild of
The Legend of Dragoon's engine, made for the AYN Thor and its second screen:

- **lower screen:** map with chests and Stardust, party, battle info, collection, bestiary and skills, plus a Turbo button;
  the field menu moves down there while it's open;
- **smoother motion:** battles at 60 fps, fields up to 120 fps (game speed and Addition timing unchanged);
- **optional HD content** from your own downloads: repainted scenery and townspeople, water and HD menus from
  [Limitless Dragoon](https://github.com/qmqz/Limitless-Dragoon), and HD party models from
  [LOD HD Player](https://github.com/daemon2007/LOD-HD-Player).

**No game data is included.** You need your own Legend of Dragoon discs (USA).

**Download:** [latest release](https://github.com/jadzfernandez-ops/Severed-Chains-Thor/releases/latest).
**Setup guide:** [android/thor-kit/GUIDE.md](android/thor-kit/GUIDE.md).

This is a private fan project, not connected to Sony Interactive Entertainment or the Severed Chains team. Like Severed
Chains, it is licensed under the [AGPL-3.0](LICENSE). It builds on the Android work of
[brettsidford-byte/Severed-Chains-Android](https://github.com/brettsidford-byte/Severed-Chains-Android). Building it:
[android/README.md](android/README.md).

The original Severed Chains README follows.

---

Like what you see? Send me a tip! You can also subscribe to our [YouTube channel](https://www.youtube.com/@legend-of-dragoon).

[![ko-fi](https://ko-fi.com/img/githubbutton_sm.svg)](https://ko-fi.com/W7W4HFVW9)

# Severed Chains

Legend of Dragoon reverse engineered into high-level code with a modding API. This is not an emulator, but assembly code disassembled and rewritten in Java. AI was not used to create this project.

### Current Progress

- The game is fully playable with no known crashes
- Many bugs in the original game have been fixed
- Many new features and options not in the original game
- A Modding API with many features and more features in development

### Interested in playing?

Visit our project page for downloads and a setup guide! https://legendofdragoon.org/projects/severed-chains/

### Controls ###

Controllers and gamepads are fully supported, including rumble. Keyboard controls are also supported, and mouse controls are available in menus. You can see the default controls in the options menu. Controllers and gamepads should be automatically detected.

**NOTE**: There are known issues with using DS4windows, and possibly other controller emulators. Severed Chains supports 1800+ controllers out of the box so it's very likely you can just plug in your controller, set it up, and play. If you find a controller that isn't in our controller database, please contact us and we'll work with you to get it added. If you do use DS4windows, make sure your controller isn't hidden and close DS4windows.

### Updating

When a new version is available, an "Update Available" button appears on the title screen. Clicking it downloads and applies the update automatically.

The automatic updater preserves your saves, mods, ISOs, and config. After the update completes, restart the game.

### GPU Selection

Severed Chains supports GPU preference settings for systems with multiple graphics cards (laptops with integrated and discrete GPUs).

**Linux/Steam Deck**: GPU preference is applied automatically based on your `launch.conf` setting. No additional setup required.

**Windows**: GPU preference requires one-time configuration. You have two options:

1. **Easy Setup (Recommended)**: After running launch.bat Run `gpu-optional-setup.bat` and follow the prompts. This is optional but makes GPU selection automatic.
   
2. **Manual Setup**: Add Severed Chains to Windows Graphics Settings:
   - Open Windows Settings > Display > Graphics
   - Click "Add desktop app" or "Browse"
   - Navigate to your Severed Chains folder and select `jdk25\bin\java.exe`
   - Click "Options" and choose your preferred GPU (Power saving or High performance)

To configure GPU preference in UNIX systems, edit `launch.conf` in your game folder:
- `GPU_PREFERENCE=0` - Auto (let the system decide)
- `GPU_PREFERENCE=1` - Discrete GPU (NVIDIA/AMD dedicated graphics)
- `GPU_PREFERENCE=2` - Integrated GPU (Intel/AMD integrated graphics)

### Interested in the code?

Visit our discord and drop into the [#modding channel](https://discord.com/channels/307164262063669248/318595603636551701)!

If you are interested in contributing (or just curious), the following steps should get you up and running:
1. Install a git client and ensure the installation includes command line integration
2. Clone this repository to your local computer using git
3. Copy your ISOs or BINs of the LoD disks into the `isos` directory.
4. Open your local copy of this repository in your IDE (IntelliJ recommended)
5. Gradle should automatically attempt to configure the project and download all dependencies. If it doesn't, expand the gradle tab and click refresh. This process should succeed; resolve any errors if it does not. (lack of command line git can cause issues here)
6. Run the project

Note: Java 25 is required.

### Copyright Information

Even though it is not an emulator, Severed Chains can not be played without the user providing the LoD disk images. Assets are extracted from the ROMs at runtime. This codebase does not include any official Legend of Dragoon code or assets.
