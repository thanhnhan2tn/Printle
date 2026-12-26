#!/usr/bin/env python3
"""
Generates synthetic test assets for TilePrint:
1. assets/a4_test_chart.png (1680x2376 @ 8 dots/mm = 210x297mm A4)
2. assets/test_document_2pages.pdf (2-page PDF with Vietnamese text & graphics)
"""

import os
from PIL import Image, ImageDraw, ImageFont


def find_unicode_font(size: int):
    candidates = [
        "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
        "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
        "/usr/share/fonts/truetype/liberation/LiberationSans-Regular.ttf",
        "/usr/share/fonts/truetype/freefont/FreeSans.ttf",
    ]
    for path in candidates:
        if os.path.exists(path):
            return ImageFont.truetype(path, size)
    return ImageFont.load_default()


def generate_a4_chart(out_path: str):
    # 210mm x 297mm at 8 dots/mm = 1680 x 2376
    W, H = 1680, 2376
    img = Image.new("RGB", (W, H), (255, 255, 255))
    draw = ImageDraw.Draw(img)

    # Outer border
    draw.rectangle([4, 4, W - 5, H - 5], outline=(0, 0, 0), width=4)

    # 10mm grid (80 dots)
    step_10mm = 80
    for x in range(0, W, step_10mm):
        draw.line([(x, 0), (x, H)], fill=(180, 180, 180), width=1)
        # 10mm ruler ticks at top
        draw.line([(x, 0), (x, 28)], fill=(0, 0, 0), width=3)
    for y in range(0, H, step_10mm):
        draw.line([(0, y), (W, y)], fill=(180, 180, 180), width=1)
        # 10mm ruler ticks at left
        draw.line([(0, y), (28, y)], fill=(0, 0, 0), width=3)

    # 1mm ticks along top & left
    for x in range(0, W, 8):
        tick_h = 16 if (x % 40 == 0) else 8
        draw.line([(x, 0), (x, tick_h)], fill=(0, 0, 0), width=1)
    for y in range(0, H, 8):
        tick_w = 16 if (y % 40 == 0) else 8
        draw.line([(0, y), (tick_w, y)], fill=(0, 0, 0), width=1)

    font_xl = find_unicode_font(48)
    font_md = find_unicode_font(32)
    font_sm = find_unicode_font(22)

    draw.text((80, 70), "TILEPRINT A4 CALIBRATION CHART (1:1 SCALE)", fill=(0, 0, 0), font=font_xl)
    draw.text((80, 140), "BẢNG KIỂM TRA IN NHIỆT — TỶ LỆ 1:1 (210×297mm @ 203 DPI)", fill=(0, 0, 0), font=font_md)
    draw.text((80, 195), "Tiếng Việt đầy đủ dấu: Hóa đơn bán lẻ • Cà phê sữa đá • Phở bò", fill=(0, 0, 0), font=font_md)

    # Strip boundary markers every 352 dots (58mm step with 4mm overlap)
    for idx, x in enumerate([0, 352, 704, 1056, 1408]):
        draw.line([(x, 260), (x, H - 60)], fill=(40, 40, 40), width=2)
        draw.text((x + 12, 270), f"STRIP {idx+1} (x={x})", fill=(0, 0, 0), font=font_sm)

    # Large geometric circle & crosshairs in center
    cx, cy = W // 2, H // 2
    draw.ellipse([cx - 320, cy - 320, cx + 320, cy + 320], outline=(0, 0, 0), width=6)
    draw.ellipse([cx - 160, cy - 160, cx + 160, cy + 160], outline=(0, 0, 0), width=4)
    draw.line([(cx - 360, cy), (cx + 360, cy)], fill=(0, 0, 0), width=4)
    draw.line([(cx, cy - 360), (cx, cy + 360)], fill=(0, 0, 0), width=4)

    # Grayscale gradient bar for dithering verification
    gx0, gy0, gx1, gy1 = 120, H - 360, W - 120, H - 220
    for x in range(gx0, gx1):
        v = int(255 * (x - gx0) / max(1, (gx1 - gx0)))
        draw.line([(x, gy0), (x, gy1)], fill=(v, v, v))
    draw.rectangle([gx0, gy0, gx1, gy1], outline=(0, 0, 0), width=3)
    draw.text((gx0, gy0 - 36), "DITHERING GRADIENT BAR (0% -> 100%)", fill=(0, 0, 0), font=font_sm)

    img.save(out_path)
    print(f"Saved {out_path} ({W}x{H})")


def generate_pdf_2pages(out_path: str):
    W, H = 1240, 1754  # 150 DPI A4
    font_lg = find_unicode_font(44)
    font_md = find_unicode_font(30)
    font_sm = find_unicode_font(24)

    p1 = Image.new("RGB", (W, H), (255, 255, 255))
    d1 = ImageDraw.Draw(p1)
    d1.rectangle([40, 40, W - 40, H - 40], outline=(0, 0, 0), width=6)
    d1.text((100, 120), "PAGE 1: TILEPRINT PDF COVER", fill=(0, 0, 0), font=font_lg)
    d1.text((100, 200), "Multi-page PDF Test Document", fill=(0, 0, 0), font=font_md)
    d1.rectangle([100, 320, W - 100, 720], fill=(220, 220, 220), outline=(0, 0, 0), width=4)
    d1.text((140, 480), "Select Page 2 in Tiling Studio for E2E-04", fill=(0, 0, 0), font=font_md)

    p2 = Image.new("RGB", (W, H), (255, 255, 255))
    d2 = ImageDraw.Draw(p2)
    d2.rectangle([40, 40, W - 40, H - 40], outline=(0, 0, 0), width=6)
    d2.text((100, 100), "PAGE 2: HÓA ĐƠN & ĐỒ HỌA", fill=(0, 0, 0), font=font_lg)
    d2.text((100, 180), "Cà phê sữa đá: 35.000đ | Bánh mì: 25.000đ", fill=(0, 0, 0), font=font_md)
    # Grayscale shading box to test dithering
    for y in range(280, 580):
        v = int(255 * (y - 280) / 300)
        d2.line([(100, y), (W - 100, y)], fill=(v, v, v))
    d2.rectangle([100, 280, W - 100, 580], outline=(0, 0, 0), width=4)
    d2.text((100, 620), "Dithering Verification: Threshold vs Atkinson vs Floyd-Steinberg", fill=(0, 0, 0), font=font_sm)
    # High contrast checkerboard & lines
    for i in range(10):
        d2.line([(100, 700 + i * 40), (W - 100, 700 + i * 40)], fill=(0, 0, 0), width=3)

    p1.save(out_path, "PDF", resolution=150.0, save_all=True, append_images=[p2])
    print(f"Saved {out_path} (2 pages)")


if __name__ == "__main__":
    os.makedirs("assets", exist_ok=True)
    generate_a4_chart("assets/a4_test_chart.png")
    generate_pdf_2pages("assets/test_document_2pages.pdf")
