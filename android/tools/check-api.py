"""Lists java.* / javax.* / android.* method and field references in an APK's dex files that don't exist in a given
android.jar (e.g. API 33). Usage: python -I dexapi.py <apk> <android.jar>"""
import struct, sys, zipfile, collections
OPLEN = [1, 1, 2, 3, 1, 2, 3, 1, 2, 3, 1, 1, 1, 1, 1, 1, 1, 1, 1, 2, 3, 2, 2, 3, 5, 2, 2, 3, 2, 1, 1, 2, 2, 1, 2, 2, 3, 3, 3, 1, 1, 2, 3, 3, 3, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 1, 1, 1, 1, 1, 1, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 3, 3, 3, 3, 3, 1, 3, 3, 3, 3, 3, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 4, 4, 3, 3, 2, 2]

def uleb(b, o):
    r = s = 0
    while True:
        x = b[o]; o += 1
        r |= (x & 0x7f) << s; s += 7
        if x < 0x80: return r, o

def dex_refs(d):
    u4 = lambda o: struct.unpack_from('<I', d, o)[0]
    u2 = lambda o: struct.unpack_from('<H', d, o)[0]
    ns, os_ = u4(0x38), u4(0x3c)
    nt, ot = u4(0x40), u4(0x44)
    npr, opr = u4(0x48), u4(0x4c)
    nf, of = u4(0x50), u4(0x54)
    nm, om = u4(0x58), u4(0x5c)
    def string(i):
        p = u4(os_ + 4 * i); _, p = uleb(d, p); e = d.index(b'\0', p)
        return d[p:e].decode('utf-8', 'replace')
    types = [string(u4(ot + 4 * i)) for i in range(nt)]
    protos = []
    for i in range(npr):
        b = opr + 12 * i; ret = types[u4(b + 4)]; po = u4(b + 8); ps = []
        if po:
            n = u4(po); ps = [types[u2(po + 4 + 2 * k)] for k in range(n)]
        protos.append('(' + ''.join(ps) + ')' + ret)
    methods = [(types[u2(om + 8 * i)], string(u4(om + 8 * i + 4)), protos[u2(om + 8 * i + 2)]) for i in range(nm)]
    fields = [(types[u2(of + 8 * i)], string(u4(of + 8 * i + 4)), types[u2(of + 8 * i + 2)]) for i in range(nf)]
    return methods, fields

class Jar:
    def __init__(self, path):
        self.z = zipfile.ZipFile(path); self.names = set(self.z.namelist()); self.cache = {}
    def cls(self, name):
        if name in self.cache: return self.cache[name]
        fn = name + '.class'
        if fn not in self.names: self.cache[name] = None; return None
        b = self.z.read(fn); o = 10; n = struct.unpack_from('>H', b, 8)[0]; cp = [None] * n; i = 1
        while i < n:
            t = b[o]
            if t == 1:
                l = struct.unpack_from('>H', b, o + 1)[0]; cp[i] = b[o + 3:o + 3 + l].decode('utf-8', 'replace'); o += 3 + l
            elif t in (7, 8, 16, 19, 20): cp[i] = ('ref', struct.unpack_from('>H', b, o + 1)[0]); o += 3
            elif t in (3, 4, 9, 10, 11, 12, 17, 18): o += 5
            elif t in (5, 6): o += 9; i += 1
            elif t == 15: o += 4
            else: raise ValueError(t)
            i += 1
        o += 2
        this = cp[cp[struct.unpack_from('>H', b, o)[0]][1]]; sup_i = struct.unpack_from('>H', b, o + 2)[0]
        sup = cp[cp[sup_i][1]] if sup_i else None; o += 4
        ni = struct.unpack_from('>H', b, o)[0]; o += 2
        itf = [cp[cp[struct.unpack_from('>H', b, o + 2 * k)[0]][1]] for k in range(ni)]; o += 2 * ni
        members = set()
        for kind in ('f', 'm'):
            c = struct.unpack_from('>H', b, o)[0]; o += 2
            for _ in range(c):
                _, ni_, di, ac = struct.unpack_from('>HHHH', b, o); o += 8
                members.add((kind, cp[ni_], cp[di]))
                for _ in range(ac):
                    l = struct.unpack_from('>I', b, o + 2)[0]; o += 6 + l
        r = (sup, itf, members); self.cache[name] = r; return r
    def has(self, name, kind, mname, desc, seen=None):
        seen = seen or set()
        if name in seen: return False
        seen.add(name)
        c = self.cls(name)
        if c is None: return None
        sup, itf, members = c
        if kind == 'm' and any(k == 'm' and n == mname and (d == desc or d.split(')')[0] == desc.split(')')[0]) for k, n, d in members): return True
        if kind == 'f' and any(k == 'f' and n == mname for k, n, d in members): return True
        for p in ([sup] if sup else []) + itf:
            if self.has(p, kind, mname, desc, seen): return True
        return False

apk, jarp = sys.argv[1], sys.argv[2]
jar = Jar(jarp); z = zipfile.ZipFile(apk)
missing = collections.Counter(); missing_cls = collections.Counter()
for n in z.namelist():
    if not (n.startswith('classes') and n.endswith('.dex')): continue
    ms, fs = dex_refs(z.read(n))
    for kind, refs in (('m', ms), ('f', fs)):
        for c, name, desc in refs:
            if not c.startswith(('Ljava/', 'Ljavax/', 'Landroid/', 'Ldalvik/', 'Lsun/', 'Ljdk/')): continue
            cn = c[1:-1]
            r = jar.has(cn, kind, name, desc)
            if r is None: missing_cls[cn] += 1
            elif not r: missing[f'{cn}.{name}{desc if kind == "m" else ""}'] += 1
for k in sorted(missing): print('MEMBER', k)
for k in sorted(missing_cls): print('CLASS ', k)

# --- callers of the missing members (pass --callers) ---
if '--callers' in sys.argv:
    want = set(missing)
    for n in z.namelist():
        if not (n.startswith('classes') and n.endswith('.dex')): continue
        d = z.read(n)
        u4 = lambda o: struct.unpack_from('<I', d, o)[0]
        u2 = lambda o: struct.unpack_from('<H', d, o)[0]
        ms, fs = dex_refs(d)
        idx = {i for i, (c, name, desc) in enumerate(ms) if f'{c[1:-1]}.{name}{desc}' in want}
        ns, os_ = u4(0x38), u4(0x3c); nt, ot = u4(0x40), u4(0x44); ncd, ocd = u4(0x60), u4(0x64)
        def string(i):
            p = u4(os_ + 4 * i); _, p = uleb(d, p); e = d.index(b'\0', p); return d[p:e].decode('utf-8', 'replace')
        for k in range(ncd):
            b = ocd + 32 * k; cname = string(u4(ot + 4 * u4(b))); cdo = u4(b + 24)
            if not cdo: continue
            p = cdo; sf, p = uleb(d, p); inf, p = uleb(d, p); dm, p = uleb(d, p); vm, p = uleb(d, p)
            for _ in range(sf + inf): _, p = uleb(d, p); _, p = uleb(d, p)
            hits = set()
            for _ in range(dm + vm):
                _, p = uleb(d, p); _, p = uleb(d, p); co, p = uleb(d, p)
                if not co: continue
                ins = u4(co + 12); q = co + 16; end = q + ins * 2
                while q < end:
                    op = d[q]
                    if op in range(0x6e, 0x73) or op in range(0x74, 0x79):
                        mi = u2(q + 2)
                        if mi in idx: hits.add(f'{ms[mi][0][1:-1]}.{ms[mi][1]}')
                    # instruction lengths (code units) for formats we may meet
                    if op == 0x00 and q + 1 < end and d[q + 1] in (1, 2, 3):
                        ident = d[q + 1]
                        if ident == 1: sz = u2(q + 2); q += (4 + sz * 2) * 2; continue
                        if ident == 2: sz = u2(q + 2); q += (2 + sz * 4) * 2; continue
                        if ident == 3: w = u2(q + 2); sz = u4(q + 4); q += ((sz * w + 1) // 2 + 4) * 2; continue
                    L = OPLEN[op]; q += L * 2
            for h in sorted(hits): print('CALLER', cname, '->', h)
