#!/usr/bin/env python3
# Генератор шрифтов экрана моста: Roboto (Apache 2.0, tools/fonts) → src/ui_fonts.h
# Сглаженные глифы 4 бита на пиксель, латиница + украинская кириллица + типографские знаки.
# Запуск: python3 tools/gen_fonts.py   (нужен Pillow)
import pathlib
from PIL import Image, ImageDraw, ImageFont

ROOT = pathlib.Path(__file__).resolve().parent.parent
FONTS = [("S", "Roboto-Regular.ttf", 15), ("M", "Roboto-Medium.ttf", 24)]
CHARS = [chr(c) for c in range(0x20, 0x7F)]
CHARS += [chr(c) for c in range(0xA0, 0x100)]                           # Latin-1: назви мереж з é, ü, ×, °, µ…
CHARS += [chr(c) for c in range(0x0400, 0x0460)]                        # уся кирилиця: Ё ё Є І Ї Ґ…
CHARS += [chr(c) for c in (0x0490, 0x0491)]                             # Ґ ґ
CHARS += [chr(c) for c in range(0x2010, 0x2016)]                        # дефіси й тире
CHARS += [chr(c) for c in range(0x2018, 0x201F)]                        # лапки ‘ ’ ‚ “ ” „
CHARS += [chr(c) for c in (0x2020, 0x2021, 0x2022, 0x2026, 0x2030, 0x2039, 0x203A, 0x20AC, 0x2116, 0x2122)]   # † ‡ • … ‰ ‹ › € № ™ (₴ у Roboto немає)
CHARS += [chr(c) for c in range(0x2190, 0x2194)]                        # ← ↑ → ↓ (↔ ↕ у Roboto немає)
CHARS += [chr(c) for c in (0x2212, 0x2248, 0x2260, 0x2264, 0x2265)]     # − ≈ ≠ ≤ ≥
CHARS = sorted(set(CHARS), key=ord)

out = ["// Сгенерировано tools/gen_fonts.py из Roboto (Apache License 2.0) — не править руками.", "#pragma once", "#include <stdint.h>", "",
       "struct UiGlyph { uint16_t cp; uint8_t w, h; int8_t dx, dy; uint8_t adv; uint32_t off; };",
       "struct UiFont { const UiGlyph* g; uint16_t n; const uint8_t* bits; uint8_t ascent, descent; };", ""]
fonts = []

def notdef_bytes(f):
    m = f.getmask("\ue000")                                      # точно відсутній символ → .notdef («коробка»)
    return m.size, bytes(Image.Image()._new(m).getdata())

def missing(f, ch, nd):
    m = f.getmask(ch)
    return ch.strip() and (m.size, bytes(Image.Image()._new(m).getdata())) == nd

def arrow(f, size, ch, weight):
    """Стрілки ← ↑ → ↓: у Roboto їх немає (на екрані були «коробки»), малюємо самі — товщина як у шрифту, згладжено."""
    ss = 4
    x0, y0, x1, y1 = f.getbbox("-", anchor="ls")                  # середня лінія шрифту (як у дефіса)
    axis = -(y0 + y1) / 2
    adv = int(round(size * 0.9))
    box = int(round(size * 0.72))
    w = h = box
    img = Image.new("L", (w * ss, h * ss), 0)
    d = ImageDraw.Draw(img)
    t = weight * size * ss                                        # товщина лінії
    m = t / 2 + ss
    c = w * ss / 2
    if ch in "←→":
        tip, tail = (m, w * ss - m) if ch == "←" else (w * ss - m, m)
        d.line([(tail, c), (tip, c)], fill=255, width=int(round(t)))
        k = (h * ss / 2 - m) * 0.95
        s1 = 1 if ch == "←" else -1
        d.line([(tip, c), (tip + s1 * k, c - k)], fill=255, width=int(round(t)))
        d.line([(tip, c), (tip + s1 * k, c + k)], fill=255, width=int(round(t)))
        for p in [(tip, c), (tail, c)]:
            d.ellipse([p[0] - t / 2, p[1] - t / 2, p[0] + t / 2, p[1] + t / 2], fill=255)
    else:
        tip, tail = (m, h * ss - m) if ch == "↑" else (h * ss - m, m)
        d.line([(c, tail), (c, tip)], fill=255, width=int(round(t)))
        k = (w * ss / 2 - m) * 0.95
        s1 = 1 if ch == "↑" else -1
        d.line([(c, tip), (c - k, tip + s1 * k)], fill=255, width=int(round(t)))
        d.line([(c, tip), (c + k, tip + s1 * k)], fill=255, width=int(round(t)))
        for p in [(c, tip), (c, tail)]:
            d.ellipse([p[0] - t / 2, p[1] - t / 2, p[0] + t / 2, p[1] + t / 2], fill=255)
    img = img.resize((w, h), Image.LANCZOS)
    dx = (adv - w) // 2
    dy = int(round(-axis - h / 2))
    return img, dx, dy, adv

for tag, file, size in FONTS:
    f = ImageFont.truetype(str(ROOT / "tools" / "fonts" / file), size)
    weight = 0.1 if "Medium" in file else 0.09
    ascent, descent = f.getmetrics()
    nd = notdef_bytes(f)
    glyphs, bits = [], bytearray()
    dropped = []
    for ch in CHARS:
        if ch in "←↑→↓":
            im, ox, oy, adv = arrow(f, size, ch, weight)
            w, h = im.size
            px = list(im.getdata())
        elif missing(f, ch, nd):
            dropped.append(f"U+{ord(ch):04X}")                    # нема в шрифті — не беремо (інакше на екрані «коробка»)
            continue
        else:
            adv = int(round(f.getlength(ch)))
            mask, (ox, oy) = f.getmask2(ch, mode="L", anchor="ls")   # (ox, oy) — от начала строки на базовой линии
            w, h = mask.size
            px = list(Image.Image()._new(mask).getdata()) if w and h else []
        off = len(bits)
        nib = [min(15, (v + 8) // 17) for v in px]
        if len(nib) % 2:
            nib.append(0)
        for i in range(0, len(nib), 2):
            bits.append((nib[i] << 4) | nib[i + 1])
        glyphs.append((ord(ch), w, h, ox, oy, adv, off))
    if dropped:
        print(f"{tag}: у шрифті немає {', '.join(dropped)} — пропущено")
    out.append(f"static const UiGlyph FONT_{tag}_G[] = {{")
    out += [f"  {{{cp}, {w}, {h}, {dx}, {dy}, {adv}, {off}}}," for cp, w, h, dx, dy, adv, off in glyphs]
    out.append("};")
    out.append(f"static const uint8_t FONT_{tag}_B[] = {{" + ",".join(str(b) for b in bits) + "};")
    out.append("")
    fonts.append(f"  {{FONT_{tag}_G, {len(glyphs)}, FONT_{tag}_B, {ascent}, {descent}}}")
    print(f"{tag}: {file} {size}px — {len(glyphs)} глифов, {len(bits)} байт")
out.append("static const UiFont UI_FONTS[] = {\n" + ",\n".join(fonts) + "\n};")
(ROOT / "src" / "ui_fonts.h").write_text("\n".join(out) + "\n")
