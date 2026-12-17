"""find_dex.py <apk>  ->  "<dex numbers holding the classes we patch>|<next free number>", e.g. "3 5 8 9|13" """
import re, struct, sys, zipfile
from hook_targets import TARGETS
want = {'L' + t + ';': None for t in TARGETS}
with zipfile.ZipFile(sys.argv[1]) as z:
    nums = sorted(int(m[1] or 1) for m in (re.fullmatch(r'classes(\d*)\.dex', n) for n in z.namelist()) if m)
    for num in nums:
        b = z.read('classes%s.dex' % ('' if num == 1 else num))
        u = lambda o: struct.unpack_from('<I', b, o)[0]
        for i in range(u(96)):
            p = u(u(60) + 4 * u(u(68) + 4 * u(u(100) + 32 * i)))
            while b[p] & 0x80: p += 1
            name = b[p + 1:b.index(0, p + 1)].decode('utf-8', 'replace')
            if name in want: want[name] = num
missing = [n for n, v in want.items() if v is None]
if missing: sys.exit('Classes not found in this Outlook version (renamed or removed): ' + ', '.join(missing))
print(' '.join(map(str, sorted(set(want.values())))) + '|' + str(nums[-1] + 1))
