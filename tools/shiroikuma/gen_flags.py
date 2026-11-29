#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Fork: the flags of the App language picker of 白い熊 暗記, as bundled images.

One PNG per country of a listed language and a globe for "System default" and for a language
without a country, drawn from Google's Noto Color Emoji (SIL Open Font License) — never left
to the phone's own emoji font, which may lack flags or draw them differently.

Run from the repository root:  python3 tools/shiroikuma/gen_flags.py
Run it again when a language joins the list in chrome/SkLanguage.kt: add its country here and
to SkLanguage.FLAGS.
"""
import os

from PIL import Image, ImageDraw, ImageFont

FONT = "/usr/share/fonts/truetype/noto/NotoColorEmoji.ttf"
OUT = "AnkiDroid/src/main/res/drawable-nodpi"
COUNTRIES = ["JP", "US", "EG", "BY", "CZ", "DE", "ES", "IR", "FI", "FR", "IL", "IT", "KR", "NL", "PL", "RU",
             "SE", "TR", "CN", "UA", "UZ"]
SIZE = (136, 128)


def render(text, name, font):
    image = Image.new("RGBA", SIZE, (0, 0, 0, 0))
    draw = ImageDraw.Draw(image)
    box = draw.textbbox((0, 0), text, font=font, embedded_color=True)
    x = (SIZE[0] - (box[2] - box[0])) // 2 - box[0]
    y = (SIZE[1] - (box[3] - box[1])) // 2 - box[1]
    draw.text((x, y), text, font=font, embedded_color=True)
    image.save(os.path.join(OUT, "sk_flag_%s.png" % name), optimize=True)


font = ImageFont.truetype(FONT, 109)
os.makedirs(OUT, exist_ok=True)
for country in COUNTRIES:
    render("".join(chr(0x1F1E6 + ord(c) - ord("A")) for c in country), country.lower(), font)
render("\U0001F310", "globe", font)
print(len(COUNTRIES), "flags and the globe")
