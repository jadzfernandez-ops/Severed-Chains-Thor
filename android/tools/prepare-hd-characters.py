"""Prepare the HD Characters pack for the Android app from the owner's LOD HD Player release zip.

    <venv with Pillow>/python -I android/tools/prepare-hd-characters.py <LOD-HD-Player-...-win64.zip> <out folder>
        [--catalog src/main/resources/legend/game/release/release-catalog-v1.json] [--max-size 2048] [--tar <file>]

The zip is read in place (never extracted, nothing in it is run). Its files are content-addressed
(objects/sha256/<2>/<hash>, named by distribution-index.json); each one is checked against its hash. The pack holds only the
model folders the engine's release catalog points to (properties and lineage), with textures larger than --max-size scaled
down (the Thor's screen is 1080p; a 4096x4096 texture needs 64 MB of graphics memory, 2048x2048 16 MB). Each changed
folder's manifest.json gets the new file hashes and catalog.json the new manifest hashes, so the engine's own checks
(HdBattleFiles.verify, ReleaseRuntime.matchesLineage) still hold. Result:

    <out>/catalog.json            the release catalog with this pack's hashes
    <out>/assets/pNNN/<folder>/   model folders

On the device it goes to <data root>/hd-characters (ReleaseRuntime.activateEmbedded). --tar writes an uncompressed tar of
the pack with hd-characters/ as its top folder, for the adb push + tar -xf method.
"""
import argparse
import hashlib
import io
import json
import sys
import tarfile
import zipfile
from pathlib import Path

from PIL import Image


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def main() -> int:
    repo = Path(__file__).resolve().parents[2]
    ap = argparse.ArgumentParser()
    ap.add_argument('zip', type=Path)
    ap.add_argument('out', type=Path)
    beside = Path(__file__).resolve().parent / 'release-catalog-v1.json'  # in the Thor kit zip
    ap.add_argument('--catalog', type=Path, default=beside if beside.is_file() else repo / 'src/main/resources/legend/game/release/release-catalog-v1.json')
    ap.add_argument('--max-size', type=int, default=2048)
    ap.add_argument('--tar', type=Path)
    a = ap.parse_args()

    if a.out.exists() and any(a.out.iterdir()):
        sys.exit(f'{a.out} is not empty')

    catalog = json.loads(a.catalog.read_text(encoding='utf-8'))
    if catalog.get('schema') != 'sc-hd-release-catalog-v1':
        sys.exit('unexpected catalog schema')
    assets: dict[str, str] = catalog['assets']

    folders = {v['value'] for v in catalog['properties'].values() if v['kind'] == 'path'} | set(catalog['lineage'])
    wanted = sorted(p for p in assets if any(p == f or p.startswith(f + '/') for f in folders))
    for f in folders:
        if not any(p.startswith(f + '/') for p in assets) and f not in assets:
            sys.exit(f'catalog folder {f} has no files')

    z = zipfile.ZipFile(a.zip)
    index = json.loads(z.read('distribution-index.json'))
    by_path = {e['path']: e for e in index['files']}

    new_hash: dict[str, str] = {}      # catalog path -> sha256 of the file written
    done: dict[str, tuple[bytes, str]] = {}   # original sha -> (bytes, note), so shared files are converted once
    scaled = kept = 0
    bytes_in = bytes_out = 0

    for rel in wanted:
        entry = by_path.get('runtime/' + rel)
        if entry is None:
            sys.exit(f'{rel} is not in the zip')
        want = assets[rel]
        if entry['sha256'] != want:
            sys.exit(f'{rel}: zip index and catalog disagree')
        if rel.endswith('/manifest.json'):
            continue  # written below, after the folder's files

        if want not in done:
            data = z.read(f'objects/sha256/{want[:2]}/{want}')
            if sha256(data) != want:
                sys.exit(f'{rel}: content does not match its hash')
            note = ''
            if rel.lower().endswith('.png'):
                img = Image.open(io.BytesIO(data))
                w, h = img.size
                if max(w, h) > a.max_size:
                    scale = a.max_size / max(w, h)
                    size = (max(1, round(w * scale)), max(1, round(h * scale)))
                    img.load()
                    small = img.resize(size, Image.Resampling.LANCZOS)
                    buf = io.BytesIO()
                    small.save(buf, 'PNG', compress_level=6)
                    note = f'{w}x{h} -> {size[0]}x{size[1]}'
                    data = buf.getvalue()
                    scaled += 1
            done[want] = (data, note)
            bytes_in += entry['bytes']
            bytes_out += len(data)
            if not note:
                kept += 1

        data, note = done[want]
        target = a.out / rel
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(data)
        new_hash[rel] = sha256(data)
        if note:
            print(f'scaled  {rel}  {note}')

    # Manifests: the folder's file hashes, then the catalog's hash of the manifest itself
    changed_old = {assets[r]: new_hash[r] for r in new_hash if assets[r] != new_hash[r]}
    manifests = 0
    for rel in wanted:
        if not rel.endswith('/manifest.json'):
            continue
        want = assets[rel]
        data = z.read(f'objects/sha256/{want[:2]}/{want}')
        if sha256(data) != want:
            sys.exit(f'{rel}: content does not match its hash')
        folder = rel[:-len('/manifest.json')]
        m = json.loads(data)
        files = m.get('files', {})
        touched = False
        for name, old in list(files.items()):
            member = f'{folder}/{name}'
            if member in new_hash and new_hash[member] != old:
                if old != assets.get(member):
                    sys.exit(f'{rel}: lists {name} with a hash the catalog does not have')
                files[name] = new_hash[member]
                touched = True
        if touched:
            data = (json.dumps(m, indent=2) + '\n').encode('utf-8')
            manifests += 1
        target = a.out / rel
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(data)
        new_hash[rel] = sha256(data)

    # Old hashes of changed files must not be referenced anywhere else in the pack (other JSON pinning a texture)
    for rel in wanted:
        if rel.endswith('.json') and not rel.endswith('/manifest.json'):
            text = (a.out / rel).read_text(encoding='utf-8', errors='replace')
            for old in changed_old:
                if old in text:
                    sys.exit(f'{rel} pins {old}, which this pack changed')

    out_catalog = {
        'schema': catalog['schema'],
        'note': f'HD Characters pack for Android: {a.zip.name}, textures at most {a.max_size} px, hashes of this pack',
        'properties': catalog['properties'],
        'lineage': catalog['lineage'],
        'assets': {rel: new_hash[rel] for rel in wanted},
    }
    (a.out / 'catalog.json').write_text(json.dumps(out_catalog, indent=2) + '\n', encoding='utf-8')

    total = sum(p.stat().st_size for p in a.out.rglob('*') if p.is_file())
    print(f'{len(wanted)} files in {len(folders)} folders; {scaled} textures scaled, {kept} kept, {manifests} manifests updated; '
          f'unique data {bytes_in / 2**20:.0f} MiB -> {bytes_out / 2**20:.0f} MiB; pack on disk {total / 2**20:.0f} MiB')

    if a.tar:
        with tarfile.open(a.tar, 'w', format=tarfile.GNU_FORMAT) as t:
            t.add(a.out, arcname='hd-characters')
        print(f'tar {a.tar} {a.tar.stat().st_size / 2**20:.0f} MiB')
    return 0


if __name__ == '__main__':
    sys.exit(main())
