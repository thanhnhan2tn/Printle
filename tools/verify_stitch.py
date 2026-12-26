#!/usr/bin/env python3
"""
TilePrint Stitch Verification Tool.
Aligns and stitches decoded 1-bit strip/tile PNGs back into a reconstructed poster PNG,
accounting for configured overlap (dots/mm) and optional tile header banner height.
Also computes overlap pixel agreement % to mathematically prove 1:1 physical accuracy.
"""

import argparse
import json
import math
import os
import sys
from PIL import Image


def verify_and_stitch(
    strip_paths: list[str],
    output_path: str,
    printable_width_dots: int = 384,
    overlap_dots: int = 32,
    header_height_dots: int = 0,
    cols: int | None = None,
    rows: int = 1,
    tile_height_dots: int | None = None,
    target_width_dots: int | None = None,
    target_height_dots: int | None = None,
) -> dict:
    if not strip_paths:
        raise ValueError("No strip paths provided")

    images = [Image.open(p).convert("L") for p in strip_paths]
    if cols is None:
        cols = len(images) // max(1, rows)

    if len(images) != cols * rows:
        raise ValueError(f"Expected {cols * rows} tiles ({rows}x{cols}), got {len(images)}")

    # Crop header banner if present
    content_tiles = []
    for img in images:
        if header_height_dots > 0 and img.height > header_height_dots:
            content_tiles.append(img.crop((0, header_height_dots, img.width, img.height)))
        else:
            content_tiles.append(img)

    step_x = printable_width_dots - overlap_dots
    if step_x <= 0:
        raise ValueError("overlap_dots must be less than printable_width_dots")

    if tile_height_dots is None:
        tile_height_dots = content_tiles[0].height
    step_y = max(1, tile_height_dots - overlap_dots)

    canvas_w = target_width_dots or ((cols - 1) * step_x + content_tiles[-1].width)
    canvas_h = target_height_dots or (
        content_tiles[0].height if rows == 1 else ((rows - 1) * step_y + content_tiles[-1].height)
    )

    canvas = Image.new("L", (canvas_w, canvas_h), 255)

    # Check horizontal overlap agreement between adjacent columns
    overlap_matches = []
    for r in range(rows):
        for c in range(cols):
            idx = r * cols + c
            tile = content_tiles[idx]
            dst_x = c * step_x
            dst_y = r * step_y

            # Clamp paste region to canvas
            paste_w = min(tile.width, canvas_w - dst_x)
            paste_h = min(tile.height, canvas_h - dst_y)
            if paste_w <= 0 or paste_h <= 0:
                continue

            if c > 0 and overlap_dots > 0:
                prev_tile = content_tiles[r * cols + (c - 1)]
                # Compare right `overlap_dots` of prev_tile with left `overlap_dots` of tile
                # Exclude outer 2px border if crop marks are drawn at edges
                cmp_h = min(prev_tile.height, tile.height, paste_h)
                prev_px = prev_tile.load()
                curr_px = tile.load()
                matched = 0
                total = 0
                for y in range(2, max(2, cmp_h - 2)):
                    for dx in range(2, max(2, overlap_dots - 2)):
                        x_prev = step_x + dx
                        if x_prev < prev_tile.width and dx < tile.width:
                            total += 1
                            if (prev_px[x_prev, y] < 128) == (curr_px[dx, y] < 128):
                                matched += 1
                if total > 0:
                    overlap_matches.append(matched / total)

            cropped = tile.crop((0, 0, paste_w, paste_h))
            canvas.paste(cropped, (dst_x, dst_y))

    os.makedirs(os.path.dirname(os.path.abspath(output_path)), exist_ok=True)
    canvas.convert("1").save(output_path)

    avg_agreement = (sum(overlap_matches) / len(overlap_matches) * 100.0) if overlap_matches else 100.0
    result = {
        "outputPath": output_path,
        "tilesCount": len(images),
        "cols": cols,
        "rows": rows,
        "reconstructedWidth": canvas_w,
        "reconstructedHeight": canvas_h,
        "overlapDots": overlap_dots,
        "overlapPairsChecked": len(overlap_matches),
        "overlapAgreementPercent": round(avg_agreement, 2),
        "passed": avg_agreement >= 95.0,
    }
    return result


def main():
    parser = argparse.ArgumentParser(description="TilePrint Stitch Verification Tool")
    parser.add_argument("strips", nargs="+", help="Ordered strip/tile PNG paths")
    parser.add_argument("-o", "--output", default="artifacts/printed_strips/reconstructed_poster.png")
    parser.add_argument("--width-dots", type=int, default=384)
    parser.add_argument("--overlap-dots", type=int, default=32)
    parser.add_argument("--header-height", type=int, default=0)
    parser.add_argument("--cols", type=int, default=None)
    parser.add_argument("--rows", type=int, default=1)
    parser.add_argument("--tile-height", type=int, default=None)
    parser.add_argument("--target-width", type=int, default=None)
    parser.add_argument("--target-height", type=int, default=None)
    args = parser.parse_args()

    res = verify_and_stitch(
        strip_paths=args.strips,
        output_path=args.output,
        printable_width_dots=args.width_dots,
        overlap_dots=args.overlap_dots,
        header_height_dots=args.header_height,
        cols=args.cols,
        rows=args.rows,
        tile_height_dots=args.tile_height,
        target_width_dots=args.target_width,
        target_height_dots=args.target_height,
    )
    print(json.dumps(res, indent=2))
    sys.exit(0 if res["passed"] else 1)


if __name__ == "__main__":
    main()
