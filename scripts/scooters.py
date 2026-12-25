#!/usr/bin/env python3
"""愛車的圖。同一份形狀輸出 iPhone 的 SVG 與安卓的 VectorDrawable。

python3 scripts/scooters.py <安卓專案的 app/src>
"""
import json, sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent / 'iosApp/Icon.xcassets'
W, H = 96, 64


def ring(x, y, r): return f'M{x - r:g},{y:g}a{r:g},{r:g} 0,1 1,{2 * r:g} 0a{r:g},{r:g} 0,1 1,{-2 * r:g} 0Z'


def wheel(x, y, r, rim, hub):
    """輪胎、輪圈、輻條"""
    spokes = 'M%g,%gL%g,%g' % (x, y - r * .5, x, y + r * .5) + 'M%g,%gL%g,%g' % (x - r * .43, y - r * .25, x + r * .43, y + r * .25) + 'M%g,%gL%g,%g' % (x - r * .43, y + r * .25, x + r * .43, y - r * .25)
    return [(ring(x, y, r - 1.6), '#20272C', '#0F1417', 3.4), (ring(x, y, r - 1.6), None, '#5A666E', .6), (spokes, None, rim, 1.5), (ring(x, y, r * .55), None, rim, 1.3), (ring(x, y, 1.7), hub, None, 0)]


def pulse(hi, mid, low):
    """運動車款：尖尾、雙層座墊、橫向燈組、小風鏡"""
    paint = (hi, mid, low)
    return wheel(20.5, 50.5, 10.6, '#C9D3D9', '#C9D3D9') + wheel(78, 50.5, 10.6, '#C9D3D9', '#C9D3D9') + [
        ('M20.5,50.5L38,45', None, '#56636B', 3.4),                                               # 搖臂
        ('M78,50.5L71.4,34', None, '#56636B', 3),                                                 # 前叉
        ('M29,34L51,27L56,40.4C56.6,42 57.6,42.6 59.2,42.4L68,41L67.2,48.6C66.8,51.4 65.4,52.6 62.6,52.6H41C38.6,52.6 37.4,51.4 36.8,49.2C35.4,43.8 33.4,39 29,36.4Z', '#3A454C', None, 0),   # 車身下半
        ('M40.6,48.4H62.4', None, '#66747D', 1),
        ('M4,27.2L16.6,21.8L47,24.6C51.4,25.2 53,27.6 52.4,31.2L50.4,40C49.8,42.6 48,43.8 45.2,43.6L37.6,43.2C35.2,38.2 29.6,34.8 22.6,34.8L13.6,32.6Z', paint, None, 0),   # 尾殼
        ('M19.4,29.4L45.6,31.6L43.4,38.6L38.8,38.4C35.4,34.2 29.8,31.8 22.8,31.6Z', '#222B31', None, 0),   # 尾殼的深色切面
        ('M46.8,31.8L49.6,32L48.2,38.6L44.6,38.6Z', '#6FD8FF', None, 0),                          # 側邊的藍色飾片
        ('M4,27.2L12.2,23.7L14.4,28.2L9.8,29.2Z', '#FF4A43', None, 0),                            # 尾燈
        ('M15,22L20,16.6C21,15.6 22,15.4 23.4,15.4L33.4,16.2C35.2,16.4 36.2,17.2 37,18.6L38.2,20.6L48,21.2C50.8,21.4 52.4,22.8 53,25.4L47,25.4Z', '#2B343A', '#63717A', .7),   # 雙層座墊
        ('M58.6,45.4L62.2,39L64.8,20.4C65.2,17.4 66.8,15.6 69.6,15L73.8,14.2C75.8,14 77.2,14.6 78.4,16.2L90,30.6C91.4,32.6 90.8,34.2 88.6,34.6L79,36.4C74.2,37.4 71.2,39.8 69.6,43.8L68,48C67,50 65.2,50.6 63,50Z', paint, None, 0),   # 前面板
        ('M68,23.4L79.4,35C75,36.2 71.6,38.6 69.8,42.6L68.8,45L65.4,42Z', '#222B31', None, 0),   # 面板的深色切面
        ('M77.4,18.2L89.4,32.2L85.4,33.2L74.8,20.8Z', '#F6FCFF', '#9FE6FF', .7),                  # 橫向燈組
        ('M70.4,14.8L73,8.2C73.4,7.2 74.2,7 75.2,7.6C77.4,9.2 78.8,12 79.6,17.4L77.6,15.2C76.2,13.8 74,13.8 70.4,14.8Z', '#7D919C', '#B9C8D0', .5),   # 風鏡
        ('M69.6,14.2L61.8,12.6', None, '#4A565E', 2.8), ('M68.8,13L66,7', None, '#66747D', 1), ('M61.6,5L67.2,3.8L67.4,7.2L62.6,7.8Z', '#4A565E', '#8593 9C'.replace(' ', ''), .5),   # 把手與後照鏡
        ('M66.4,45.4C67.8,39.6 72.2,36.8 78.4,37C84,37.2 87.4,39.6 89,43.6C84.2,40.8 78.4,40.2 73.6,42.2Z', '#3A454C', '#66747D', .5),   # 前土除
        ('M8,25.8L16.8,22.2L46.8,25C50.2,25.6 51.8,27.2 51.6,30', None, '#FFFFFF', .7), ('M65.6,20.4C66.2,17.6 67.8,16.2 70.2,15.7L74,15C75.6,14.8 76.6,15.4 77.8,16.8', None, '#FFFFFF', .7),   # 反光
    ]


def lx(hi, mid, low):
    """經典車款：圓頭燈、弧形前擋、飽滿的後車身、鍍鉻飾條"""
    paint = (hi, mid, low)
    chrome = '#F4F8FA'
    return wheel(22, 51.6, 9, '#DCE3E7', '#DCE3E7') + wheel(78, 51.6, 9, '#DCE3E7', '#DCE3E7') + [
        ('M78,51.6L73,38', None, '#AEBAC1', 2.8),
        ('M32,46H45L61,45.4L65.4,42V46.4C65.4,49.6 63.6,51.4 60.4,51.4H38C34.8,51.4 32.8,49.6 32,46Z', '#2B3339', None, 0),   # 踏板側緣
        ('M7.6,41C6,32.6 9.8,25.2 20,24.6L45.4,24.4C48.6,24.4 49.8,26.4 49,29.4L45.6,42.6C45,45.2 43.4,46.6 40.8,46.8L33.6,47.2C32.6,41 28,37.2 22,37.2C16.2,37.2 11.8,40.6 10.8,45.8C9,45 8,43.4 7.6,41Z', paint, None, 0),   # 後車身
        ('M14,34.6C15.4,30.6 19,28.8 25,28.8H37C41.4,28.8 42.8,31 41.4,34.4C39.8,38.6 37.6,41 34.4,42.4C31.6,37.4 27.4,34.8 22,34.8C19,34.8 16.4,35.4 14,37Z', (mid, mid, low), None, 0),   # 側蓋的弧面
        ('M13.4,34.4C15,30.2 19,28.4 25,28.4H37.4', None, '#FFFFFF', .8),
        ('M60,46.4C63.6,45.4 64.8,42 65.2,37.6L67.2,17.6C67.4,15.8 68.4,15 70,15H71.8C73.2,15 74,15.8 74.2,17.4C75,25.6 76.8,31.6 80,37.2C75.6,38.6 72,41.8 70,46.2C67.6,49.8 63.6,50.4 60,48.8Z', paint, None, 0),   # 弧形前擋
        ('M73.8,17.4C74.6,25.6 76.4,31.4 79.6,37', None, chrome, 1.1),
        ('M66.6,47C67.2,39.4 72,34.8 78.4,34.8C84.8,34.8 89,39 89.6,45C85.6,42.8 81.4,42.2 77,42.6C73,43 69.6,44.4 66.6,47Z', paint, None, 0),   # 圓弧前土除
        ('M69.4,41C71.4,37.6 74.6,35.8 78.4,35.8C81.6,35.8 84.2,36.8 86,38.6', None, '#FFFFFF', .8),
        ('M16.8,24.2C15.8,20.4 18.4,18 23,17.8C30,17.4 34,19 39.6,17.8C45.2,16.8 49.4,18.6 50,22C50.2,23.8 49.2,24.6 47.4,24.6H19.6C18,24.6 17,24.8 16.8,24.2Z', '#4A352B', '#2E211B', .6),   # 座墊
        ('M18.6,22.2H48.6', None, '#7A5A49', .6),
        ('M66,14.8C64.8,10.8 67.4,7.2 72,7C76.4,6.8 79,9.4 78.4,13C78,15.6 76,17 72.8,17.2C69.4,17.4 66.8,17 66,14.8Z', paint, None, 0),   # 龍頭
        (ring(77.6, 11.8, 3.6), '#FFF6DC', chrome, 1.3),                                          # 圓頭燈
        ('M66.6,11.6L59.6,12.8', None, '#232A2F', 2.8), ('M68.6,8L65.4,3.4', None, chrome, 1), (ring(63.8, 3.2, 2.5), '#6E7D86', chrome, .9),   # 把手與圓鏡
        ('M6.6,30.4C7.2,28.6 8.4,27.4 10,26.6L11.4,30.6L7.4,33Z', '#FF4A43', chrome, .5),         # 尾燈
        ('M69.6,24.6L72.4,24.2L72.8,28L70,28.4Z', '#FFB648', None, 0),                            # 方向燈
    ]


CARS = {'ride_pulse_1': pulse('#FBFDFE', '#C6D0D8', '#7E8C97'), 'ride_pulse_2': pulse('#B4C0C9', '#73818C', '#3F4B54'), 'ride_pulse_3': pulse('#FFFFFF', '#F4F7F8', '#BCC7CE'),
        'ride_lx': lx('#E6EFF1', '#B7C7CC', '#82969D')}


def svg(parts):
    defs, body = [], []
    for i, (d, fill, stroke, wide) in enumerate(parts):
        if isinstance(fill, tuple):
            defs.append(f'<linearGradient id="g{i}" gradientUnits="userSpaceOnUse" x1="40" y1="14" x2="52" y2="50"><stop offset="0" stop-color="{fill[0]}"/><stop offset=".48" stop-color="{fill[1]}"/><stop offset="1" stop-color="{fill[2]}"/></linearGradient>')
            fill = f'url(#g{i})'
        body.append(f'<path d="{d}" fill="{fill or "none"}"' + (f' stroke="{stroke}" stroke-width="{wide:g}" stroke-linecap="round" stroke-linejoin="round"' if stroke else '') + '/>')
    return f'<svg xmlns="http://www.w3.org/2000/svg" width="{W}" height="{H}" viewBox="0 0 {W} {H}"><defs>{"".join(defs)}</defs>{"".join(body)}</svg>\n'


def xml(parts):
    out = [f'<vector xmlns:android="http://schemas.android.com/apk/res/android" xmlns:aapt="http://schemas.android.com/aapt" android:width="{W}dp" android:height="{H}dp" android:viewportWidth="{W}" android:viewportHeight="{H}">']
    for d, fill, stroke, wide in parts:
        line = f' android:strokeColor="#FF{stroke[1:]}" android:strokeWidth="{wide:g}" android:strokeLineCap="round" android:strokeLineJoin="round"' if stroke else ''
        if isinstance(fill, tuple):
            out.append(f'    <path android:pathData="{d}"{line}><aapt:attr name="android:fillColor"><gradient android:type="linear" android:startX="40" android:startY="14" android:endX="52" android:endY="50">'
                       + ''.join(f'<item android:offset="{o}" android:color="#FF{c[1:]}"/>' for o, c in zip(('0', '0.48', '1'), fill)) + '</gradient></aapt:attr></path>')
        else: out.append(f'    <path android:pathData="{d}"' + (f' android:fillColor="#FF{fill[1:]}"' if fill else '') + line + '/>')
    return '\n'.join(out) + '\n</vector>\n'


if __name__ == '__main__':
    for name, parts in CARS.items():
        box = ROOT / f'{name}.imageset'
        box.mkdir(exist_ok=True)
        (box / f'{name}.svg').write_text(svg(parts))
        (box / 'Contents.json').write_text(json.dumps({'images': [{'filename': f'{name}.svg', 'idiom': 'universal'}], 'info': {'author': 'xcode', 'version': 1}, 'properties': {'preserves-vector-representation': True, 'template-rendering-intent': 'original'}}, indent=1) + '\n')
        if len(sys.argv) > 1: (Path(sys.argv[1]) / f'main/res/drawable/ic_{name}.xml').write_text(xml(parts))
