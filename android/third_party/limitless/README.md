# Limitless Dragoon parts

Code from Limitless Dragoon (https://github.com/qmqz/Limitless-Dragoon, commit 543a9ad53, AGPL-3.0, same licence as
Severed Chains). The Java parts live in `android/app/src/main/java/seraphim/**`.

- `town.glsl`: fragment code of WaterFX's town reflections (`bundled-mods/src/WaterFX-v04/town/town.glsl`).
- `ocean.glsl`: fragment code of WorldFX's world-map sea (`bundled-mods/src/WorldFX-v06/ocean.glsl`).

`android/tools/make-limitless-shaders.py` builds `gfx/shaders/town_standard.fsh` and `gfx/shaders/ocean_tmd.{vsh,gsh,fsh}`
from our own shaders plus these files, the way the mods do it at run time on desktop. The shader tool then converts them to
GLSL ES like every other shader. Rerun the script whenever `standard.fsh` or `tmd.*` change (`--check` tells).

The pictures and data of the mods (WaterFX-v05.jar, WorldFX-v06.jar) are not in this repository: they are copied to the
device into `<data root>/Dragoon4K/mods/`, and only their data entries are read.
