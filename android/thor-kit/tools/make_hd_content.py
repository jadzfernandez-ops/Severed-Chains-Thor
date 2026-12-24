"""Builds the optional HD content for Severed Chains on the AYN Thor from YOUR OWN downloads.

usage:  python make_hd_content.py <downloads folder> <output folder>

<downloads folder> should hold what you downloaded yourself (see README.md):
  Limitless-Dragoon-2K-1-Characters-and-shared.zip, -2K-2-Disc-1.zip, -2K-3-Discs-2-4-part-1.zip, -2K-4-Discs-2-4-part-2.zip
      -> repainted backgrounds, title and townspeople            (optional)
  LOD-HD-Player-v0.1.6-beta-win64.zip
      -> HD party models (exactly v0.1.6: the app is built for it) (optional)
The three small mod files for the water, world-map sea and HD menus are downloaded by this script from the Limitless
Dragoon repository (pinned version, checked by SHA-256) unless they are already in <downloads folder>.

<output folder> gets:
  dragoon4k.tar       -> unpacks to Dragoon4K/ in the app's folder (repainted scenery, townspeople, mods)
  hd-characters.tar   -> unpacks to hd-characters/ in the app's folder (HD party models)
Then run push_to_thor.cmd. Needs Python 3.10+ with Pillow (pip install pillow). Nothing in the downloads is run.
"""
import hashlib
import io
import subprocess
import sys
import tarfile
import urllib.request
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
MTIME = 1766534400  # fixed, so the tar is the same every time

LD_ZIPS = {  # name -> SHA-256 (Limitless Dragoon release-2.0 assets)
    'Limitless-Dragoon-2K-1-Characters-and-shared.zip': '4bd95df660b963472193480e5cc3235d3bb651599c14fb2ec68909f950c0c1cb',
    'Limitless-Dragoon-2K-2-Disc-1.zip': 'c2a85c9ce918718f95d4e0bf89ddbb8a2a72ba317ec15fdb4954a36775867ee0',
    'Limitless-Dragoon-2K-3-Discs-2-4-part-1.zip': '8aab22f56b4151bee9c2b1ea9eb08e7309586acb0e853198f4060a3f3c4903db',
    'Limitless-Dragoon-2K-4-Discs-2-4-part-2.zip': '2fe9c9627e022347918a6a9c30306b4b89a563c91ff846ad88d14c633288b270',
}
# Packs the app reads: scenery (backgrounds, title) and townspeople. Arenas, props, legacy UI and the world map are not used.
PACKS = {'TitleBackground-4K', 'SelesVillage', 'SelesOverlook', 'SelesParents', 'FletzEntrance', 'FletzCanalBridge',
         'FletzCrystalShop', 'FletzCity', 'DonauCity',
         'Disc1NPCs', 'Discs2-4NPCs', 'SelesResidents', 'FletzResidents', 'DonauResidents', 'SelesDart'}
MOD_URL = 'https://raw.githubusercontent.com/qmqz/Limitless-Dragoon/543a9ad53a2f12947c9a2428da3c1808e100c77e/bundled-mods/'
MODS = {
    'WaterFX-v05.jar': '21dbafd31baeff79fe227130d14ca5116099e7f0c9917023a7195251de20be05',
    'WorldFX-v06.jar': 'fe707cfc3414740676e26b5509c3b2c234aed026bbe4076b4b94c2f2cb23dbc5',
    'HDMenus-v09.jar': 'ac5c1f2b1e04422a1c8bf3bc1f4a04585dfb888357e720e1717d67c965d7318b',
}
HD_PLAYER = ('LOD-HD-Player-v0.1.6-beta-win64.zip', '4717d10e50852bcc77e75c0659d0b27683e975d35d6741f47158bb649970ca6d')


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open('rb') as f:
        for chunk in iter(lambda: f.read(1 << 22), b''):
            h.update(chunk)
    return h.hexdigest()


def add(tar: tarfile.TarFile, name: str, data: bytes) -> None:
    entry = tarfile.TarInfo(name)
    entry.size = len(data)
    entry.mode = 0o644
    entry.mtime = MTIME
    tar.addfile(entry, io.BytesIO(data))


def mod_jar(downloads: Path, name: str) -> bytes:
    local = downloads / name
    if local.is_file():
        data = local.read_bytes()
    else:
        print(f'  downloading {name} ...', flush=True)
        with urllib.request.urlopen(MOD_URL + name) as response:
            data = response.read()
    if hashlib.sha256(data).hexdigest() != MODS[name]:
        sys.exit(f'{name}: checksum does not match the expected version')
    return data


def phone_menus_jar(full: bytes) -> bytes:
    """Data entries only (the app never loads the mod's code); the 3840 px parchment shrunk to 2560 px like Limitless Dragoon's phone build"""
    from PIL import Image
    out = io.BytesIO()
    with zipfile.ZipFile(io.BytesIO(full)) as src, zipfile.ZipFile(out, 'w', zipfile.ZIP_STORED) as dst:
        for info in src.infolist():
            if info.filename.endswith(('.class', '/')) or info.filename.startswith('META-INF/'):
                continue
            data = src.read(info)
            if info.filename == 'seraphim/hdmenus/sheet.png':
                image = Image.open(io.BytesIO(data))
                small = image.resize((2560, round(image.height * 2560 / image.width)), Image.BICUBIC)
                buffer = io.BytesIO()
                small.convert('RGB').save(buffer, 'PNG')
                data = buffer.getvalue()
            dst.writestr(info.filename, data)
    return out.getvalue()


def make_dragoon4k(downloads: Path, out: Path) -> None:
    zips = [downloads / name for name in LD_ZIPS if (downloads / name).is_file()]
    target = out / 'dragoon4k.tar'
    print(f'Building {target.name}')
    if not zips:
        print('  no Limitless-Dragoon-2K zips found: only the water / world-map sea / HD menus mods go in')
    with tarfile.open(target, 'w', format=tarfile.USTAR_FORMAT) as tar:
        for path in zips:
            print(f'  checking {path.name} ...', flush=True)
            if sha256_file(path) != LD_ZIPS[path.name]:
                sys.exit(f'{path.name}: checksum does not match the Limitless Dragoon release-2.0 download')
            count = 0
            with zipfile.ZipFile(path) as z:
                for info in z.infolist():
                    parts = info.filename.split('/')
                    if len(parts) != 3 or parts[0] != 'Dragoon4K' or not parts[2].endswith('.zip'):
                        continue
                    if parts[1] in ('Disc1-4K', 'Discs2-4-4K') or parts[1] == 'Packs' and parts[2][:-4] in PACKS:
                        entry = tarfile.TarInfo(info.filename)
                        entry.size = info.file_size
                        entry.mode = 0o644
                        entry.mtime = MTIME
                        with z.open(info) as data:
                            tar.addfile(entry, data)
                        count += 1
            print(f'  {count} files from {path.name}')
        add(tar, 'Dragoon4K/mods/WaterFX-v05.jar', mod_jar(downloads, 'WaterFX-v05.jar'))
        add(tar, 'Dragoon4K/mods/WorldFX-v06.jar', mod_jar(downloads, 'WorldFX-v06.jar'))
        add(tar, 'Dragoon4K/mods/HDMenus-v09-android.jar', phone_menus_jar(mod_jar(downloads, 'HDMenus-v09.jar')))
        print('  mods: water, world-map sea, HD menus')
    print(f'  -> {target} ({target.stat().st_size / 1e9:.2f} GB)')


def make_hd_characters(downloads: Path, out: Path) -> None:
    path = downloads / HD_PLAYER[0]
    if not path.is_file():
        print(f'No {HD_PLAYER[0]}: skipping the HD party models')
        return
    print(f'Building hd-characters.tar from {path.name}')
    if sha256_file(path) != HD_PLAYER[1]:
        sys.exit(f'{path.name}: checksum does not match LOD HD Player v0.1.6-beta')
    script = HERE / 'prepare-hd-characters.py'  # kit zip
    if not script.is_file():
        script = HERE.parents[1] / 'tools' / 'prepare-hd-characters.py'  # source tree: android/tools
    subprocess.run([sys.executable, '-I', str(script), str(path), str(out / 'hd-characters'),
                    '--tar', str(out / 'hd-characters.tar')], check=True)


def main() -> None:
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    try:
        import PIL  # noqa: F401
    except ImportError:
        sys.exit('Pillow is missing: run  python -m pip install pillow')
    downloads, out = Path(sys.argv[1]), Path(sys.argv[2])
    out.mkdir(parents=True, exist_ok=True)
    make_dragoon4k(downloads, out)
    make_hd_characters(downloads, out)
    print('Done. Next: push_to_thor.cmd "' + str(out) + '"')


if __name__ == '__main__':
    main()
