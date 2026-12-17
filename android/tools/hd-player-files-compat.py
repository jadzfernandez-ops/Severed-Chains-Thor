"""Switch Files.readString / Files.writeString calls to legend.core.FilesCompat.

Android's android.jar has no Files.readString / writeString (Java 11), so the LOD HD Player sources, which use them a lot,
do not compile for Android. Run after merging a new LOD HD Player engine source, on the files that source brings or
changes, e.g. (Git Bash, repository root):

    git diff --name-only release-3.0.0 lod-hd-upstream -- src/main/java | py -3 -I android/tools/hd-player-files-compat.py

Reads paths from standard input, rewrites them in place (line endings kept) and prints the number of calls changed.
"""
import re
import sys

CALL = re.compile(r'(?<![\w.])(?:java\.nio\.file\.)?Files\.(readString|writeString)\(')
REFERENCE = re.compile(r'(?<![\w.])(?:java\.nio\.file\.)?Files::(readString|writeString)\b')

total = 0
for line in sys.stdin:
    path = line.strip()
    if not path.endswith('.java'):
        continue
    try:
        with open(path, encoding='utf-8', newline='') as f:
            text = f.read()
    except FileNotFoundError:
        continue
    changed, n1 = CALL.subn(r'legend.core.FilesCompat.\1(', text)
    changed, n2 = REFERENCE.subn(r'legend.core.FilesCompat::\1', changed)
    if n1 + n2:
        with open(path, 'w', encoding='utf-8', newline='') as f:
            f.write(changed)
        print(f'{n1 + n2:4} {path}')
        total += n1 + n2
print(f'{total} calls changed')
