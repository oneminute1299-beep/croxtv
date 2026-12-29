#!/usr/bin/env python3
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

ROOT = Path('/home/ubuntu/engplayer')
if not (ROOT / 'assets/fallback-authorized').exists() and not (ROOT / 'assets/assets-ready').exists():
    raise SystemExit('Wait until the ten-minute supplied-artwork retry window has finished.')

DARK = '#0B0F1A'
RED = '#FF3D57'
CYAN = '#00E5FF'


def fallback():
    size = 512
    scale = 4
    im = Image.new('RGBA', (size * scale, size * scale), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    d.rounded_rectangle((12*scale, 12*scale, 500*scale, 500*scale), radius=104*scale, fill=DARK)
    d.polygon([(224*scale, 144*scale), (374*scale, 244*scale), (224*scale, 344*scale)], fill=RED)
    d.polygon([(392*scale, 125*scale), (403*scale, 159*scale), (440*scale, 172*scale),
               (403*scale, 185*scale), (392*scale, 219*scale), (379*scale, 185*scale),
               (344*scale, 172*scale), (379*scale, 159*scale)], fill=CYAN)
    font_path = '/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf'
    font = ImageFont.truetype(font_path, 146*scale)
    d.text((256*scale, 387*scale), 'CX', font=font, fill='white', anchor='mm')
    return im.resize((size, size), Image.Resampling.LANCZOS)


def supplied(path):
    if not path.exists():
        return None
    try:
        im = Image.open(path).convert('RGBA')
        im.load()
        if im.width < 64 or im.height < 64:
            return None
        return im
    except Exception:
        return None


launcher = supplied(ROOT / 'assets/launcher-source.valid.webp') or fallback()
logo = supplied(ROOT / 'assets/logo-source.valid.webp') or fallback()


def square(im, size):
    result = Image.new('RGBA', (size, size), (0, 0, 0, 0))
    copy = im.copy()
    copy.thumbnail((size, size), Image.Resampling.LANCZOS)
    result.alpha_composite(copy, ((size-copy.width)//2, (size-copy.height)//2))
    return result

launcher.resize((512, 512), Image.Resampling.LANCZOS).save(ROOT / 'app/src/main/res/mipmap-xxxhdpi/ic_launcher.png')
# Android adaptive foreground is 108dp at xxxhdpi = 432px. Keep the source in a 288px safe zone.
foreground = Image.new('RGBA', (432, 432), (0, 0, 0, 0))
icon_safe = square(launcher, 288)
foreground.alpha_composite(icon_safe, (72, 72))
foreground.save(ROOT / 'app/src/main/res/mipmap-xxxhdpi/ic_launcher_foreground.png')
square(logo, 512).save(ROOT / 'app/src/main/res/drawable-nodpi/logo.png')
launcher.resize((256, 256), Image.Resampling.LANCZOS).save(ROOT / 'assets/icon-preview.png')
print('CROX TV launcher, adaptive foreground, and in-app logo prepared.')
