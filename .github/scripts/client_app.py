#!/usr/bin/env python3
"""Turn the Roy's Portal project into one client's own app before the build (run by build-client-apk.yml).
Inputs come as environment variables, never pasted into shell commands:
  C_ID (client id), C_NAME (app name on the phone), C_SLUG (a-z0-9), C_VC (version number), C_COLOR (#RRGGBB), C_ICON (base64 PNG, optional)
The client app: its own package (ng.drgl.client.<slug>) so it installs beside Roy's Portal; its own name, colour and icon;
it opens the portal in client mode for this client only; no background location permission."""
import os, re, base64, io, sys, urllib.parse, html

cid = os.environ.get('C_ID', '').strip(); name = os.environ.get('C_NAME', '').strip()[:40]; slug = re.sub(r'[^a-z0-9]', '', os.environ.get('C_SLUG', '').lower())[:30]
vc = int(re.sub(r'\D', '', os.environ.get('C_VC', '1')) or 1); color = os.environ.get('C_COLOR', '#0D1B4B').strip(); icon = os.environ.get('C_ICON', '').strip()
if not (cid and name and slug): sys.exit('client id, app name and slug are required')
if not re.fullmatch(r'#[0-9A-Fa-f]{6}', color): color = '#0D1B4B'
if not re.fullmatch(r'[A-Za-z0-9_-]{4,64}', cid): sys.exit('bad client id')
if slug[0].isdigit(): slug = 'c' + slug

g = open('app/build.gradle').read()
g = g.replace("applicationId 'ng.drgl.portal'", "applicationId 'ng.drgl.client.%s'" % slug)
g = re.sub(r"versionCode \d+", "versionCode %d" % vc, g); g = re.sub(r"versionName '[^']*'", "versionName '1.%d'" % vc, g)
open('app/build.gradle', 'w').write(g)

def xs(t): return html.escape(t, quote=False).replace("'", "\\'").replace('"', '\\"').replace('@', '\\@').replace('?', '\\?')
q = '?client=' + urllib.parse.quote(cid) + '&cn=' + urllib.parse.quote(name) + '&cc=' + urllib.parse.quote(color)
s = open('app/src/main/res/values/strings.xml').read()
s = re.sub(r'<string name="app_name">.*?</string>', '<string name="app_name">%s</string>' % xs(name), s)
s = re.sub(r'<string name="splash_sub">.*?</string>', '<string name="splash_sub">Client portal · Dexter Roy GeoConsult</string>', s)
s = re.sub(r'<string name="splash_color">.*?</string>', '<string name="splash_color">%s</string>' % color, s)
for k in ('portal_url', 'portal_url_alt'):
    s = re.sub(r'(<string name="%s">)(.*?)(</string>)' % k, lambda m: m.group(1) + m.group(2).split('?')[0] + html.escape(q, quote=False) + m.group(3), s)
open('app/src/main/res/values/strings.xml', 'w').write(s)

m = open('app/src/main/AndroidManifest.xml').read()
m = re.sub(r'\s*<uses-permission android:name="android.permission.ACCESS_BACKGROUND_LOCATION" />', '', m)
open('app/src/main/AndroidManifest.xml', 'w').write(m)

if icon:
    from PIL import Image
    im = Image.open(io.BytesIO(base64.b64decode(icon))).convert('RGBA')
    for d, px in (('mdpi', 48), ('hdpi', 72), ('xhdpi', 96), ('xxhdpi', 144), ('xxxhdpi', 192)):
        im.resize((px, px), Image.LANCZOS).save('app/src/main/res/mipmap-%s/ic_launcher.png' % d)
print('Client app ready:', name, 'ng.drgl.client.' + slug, '1.%d' % vc)
