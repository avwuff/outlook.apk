"""repack.py <orig.apk> <out.apk> <name=file>...   Copies every entry as is, replacing/adding the named ones."""
import sys, zipfile
src, dst, subs = sys.argv[1], sys.argv[2], dict(a.split('=', 1) for a in sys.argv[3:])
SIG = ('.SF', '.RSA', '.DSA', '.EC')
with zipfile.ZipFile(src) as zi, zipfile.ZipFile(dst, 'w') as zo:
    for i in zi.infolist():
        n = i.filename
        if n == 'META-INF/MANIFEST.MF' or (n.startswith('META-INF/') and n.count('/') == 1 and n.endswith(SIG)):
            continue
        data = open(subs.pop(n), 'rb').read() if n in subs else zi.read(i)
        z = zipfile.ZipInfo(n, (1981, 1, 1, 1, 1, 2)); z.compress_type = i.compress_type; z.external_attr = i.external_attr
        zo.writestr(z, data)
    for n, f in subs.items():
        z = zipfile.ZipInfo(n, (1981, 1, 1, 1, 1, 2)); z.compress_type = zipfile.ZIP_DEFLATED
        zo.writestr(z, open(f, 'rb').read())
