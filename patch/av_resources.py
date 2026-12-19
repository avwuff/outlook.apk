"""av_resources.py <decodedDir> <newPackage> <label> <badgePng>
Edits the apktool-decoded resources so the app installs beside the real Outlook and shows as its own app:
renames the package, every provider authority, the custom permission and the account type, sets the label,
and overlays badgePng as a top layer on the launcher icon. Authorities built from getPackageName() at runtime
are not touched here; they follow the package rename on their own (see av_rename.py for the few hard-coded ones)."""
import sys, shutil
from pathlib import Path

root, PKG, LABEL, badge = Path(sys.argv[1]), sys.argv[2], sys.argv[3], Path(sys.argv[4])
if PKG == 'net.avbrand.avoutlook.mailer':
    CLOUD = 'net.avbrand.avoutlook.cldsw'
else:
    sys.exit('av_resources: unexpected package; keep it in step with av_rename.py')
OLD = 'com.microsoft.office.outlook'

def sub(path, pairs, required=True):
    p = root / path
    t = t0 = p.read_text(encoding='utf-8')
    for a, b in pairs:
        if required and a not in t:
            sys.exit(f'{path}: expected to find {a!r}')
        t = t.replace(a, b)
    if t != t0:
        p.write_text(t, encoding='utf-8', newline='\n')
        print('edited', path)

# 1. Manifest: package and taskAffinity (bare value, so component class names with a suffix are untouched),
#    all authorities, the custom runtime-receiver permission, and the cloudswitcher permission.
sub('AndroidManifest.xml', [
    (f'="{OLD}"', f'="{PKG}"'),                                   # package= and taskAffinity=
    (f'authorities="{OLD}.', f'authorities="{PKG}.'),             # every outlook.* provider authority
    ('authorities="com.microsoft.cloudswitcher.provider"', f'authorities="{CLOUD}.provider"'),
    ('authorities="androidx.car.app.connection"', f'authorities="{PKG}.car.connection"'),
    (f'"{OLD}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"', f'"{PKG}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"'),
    ('"com.microsoft.cloudswitcher.PERMISSION_READ"', f'"{CLOUD}.PERMISSION_READ"'),
])

# 2. Label and the one authority stored as a string resource (used by both the manifest and the code).
sub('res/values/strings.xml', [
    ('<string name="app_name">Outlook</string>', f'<string name="app_name">{LABEL}</string>'),
    (f'{OLD}.contentprovider/blob', f'{PKG}.contentprovider/blob'),
])

# 3. Account type (must equal getPackageName()+".USER_ACCOUNT" at runtime).
for x in ('outlook_authenticator', 'calsyncadapter', 'contacts_syncadapter'):
    sub(f'res/xml/{x}.xml', [(f'accountType="{OLD}.USER_ACCOUNT"', f'accountType="{PKG}.USER_ACCOUNT"')])

# 4. Icon: drop the badge in as a drawable and add it as a top foreground layer over the Outlook icon.
dst = root / 'res/drawable-nodpi'; dst.mkdir(parents=True, exist_ok=True)
shutil.copyfile(badge, dst / 'av_badge.png')
# The badge covers about a quarter of the envelope, in its bottom-right corner, inside the 66dp safe zone of
# the 108dp adaptive-icon canvas: 40dp square, 20dp in from the right and bottom edges.
import re
icon = root / 'res/mipmap-anydpi/ic_launcher.xml'
t = icon.read_text(encoding='utf-8')
m = re.search(r'<foreground>(.*?)</foreground>', t, re.S)
if not m: sys.exit('ic_launcher.xml: no <foreground> element')
t = t[:m.start()] + ('<foreground>\n        <layer-list>\n            <item>' + m[1].strip() + '</item>\n'
     '            <item android:width="40dp" android:height="40dp" android:gravity="bottom|right"'
     ' android:right="20dp" android:bottom="20dp" android:drawable="@drawable/av_badge"/>\n'
     '        </layer-list>\n    </foreground>') + t[m.end():]
icon.write_text(t, encoding='utf-8', newline='\n')
print('edited res/mipmap-anydpi/ic_launcher.xml')
print('av_resources: done')
