#!/usr/bin/env python3
"""把安卓版的圖示轉成 iPhone 用的 SVG。

python3 scripts/icons.py <安卓專案的 app/src>
"""
import json, re, sys
import xml.etree.ElementTree as ET
from pathlib import Path

FROM = Path(sys.argv[1]) / 'main/res/drawable'
TO = Path(__file__).resolve().parent.parent / 'iosApp/Icon.xcassets'
A = '{http://schemas.android.com/apk/res/android}'
SIGNS = set(re.findall(r'\d+\.toInt\(\)|"(\w+)", 0x', (Path(__file__).resolve().parent.parent / 'shared/src/commonMain/kotlin/kanlu/Sign.kt').read_text())) - {''}

for name in sorted(SIGNS | {'mode_car', 'mode_moto'}):
    v = ET.parse(FROM / f'ic_{name}.xml').getroot()
    out = []
    for p in v:
        fill, stroke = p.get(A + 'fillColor'), p.get(A + 'strokeColor')
        a = [f'd="{p.get(A + "pathData")}"', f'fill="#{fill[3:]}"' if fill else 'fill="none"']
        if stroke: a.append(f'stroke="#{stroke[3:]}" stroke-width="{p.get(A + "strokeWidth")}" stroke-linecap="round" stroke-linejoin="round"')
        out.append(f'<path {" ".join(a)}/>')
    w, h = (v.get(A + k).removesuffix('dp') for k in ('width', 'height'))
    box = TO / f'{name}.imageset'
    box.mkdir(exist_ok=True)
    (box / f'{name}.svg').write_text(f'<svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 {v.get(A + "viewportWidth")} {v.get(A + "viewportHeight")}">{"".join(out)}</svg>\n')
    (box / 'Contents.json').write_text(json.dumps({'images': [{'filename': f'{name}.svg', 'idiom': 'universal'}], 'info': {'author': 'xcode', 'version': 1},
                                                   'properties': {'preserves-vector-representation': True, 'template-rendering-intent': 'original' if name.startswith('mode') else 'template'}}, indent=1) + '\n')
    print(name, end=' ')
print()
