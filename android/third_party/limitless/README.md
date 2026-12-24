# Limitless Dragoon parts

Code from Limitless Dragoon (https://github.com/qmqz/Limitless-Dragoon, commit 543a9ad53, AGPL-3.0, same licence as
Severed Chains). The Java parts live in `android/app/src/main/java/seraphim/**`.

- `town.glsl`: fragment code of WaterFX's town reflections (`bundled-mods/src/WaterFX-v04/town/town.glsl`).
  `android/tools/make-town-shader.py` injects it into `gfx/shaders/standard.fsh` and writes
  `gfx/shaders/town_standard.fsh`, which the shader tool converts to GLSL ES like every other shader.
  Rerun the script whenever `standard.fsh` changes.

The pictures and data of the mods (WaterFX-v05.jar etc.) are not in this repository: they are copied to the device
into `<data root>/Dragoon4K/mods/`.
