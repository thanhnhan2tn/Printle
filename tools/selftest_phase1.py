#!/usr/bin/env python3
"""
Phase 1 Self-Test:
1. Verifies mock_printer_server.py decodes all golden vectors from spec/escpos_golden_vectors.json over real TCP.
2. Verifies verify_stitch.py reconstructs assets/a4_test_chart.png from 5 overlapping strips with >= 99% overlap agreement.
"""

import json
import os
import shutil
import socket
import tempfile
import threading
import time
from PIL import Image

from mock_printer_server import MockPrinterServer
from verify_stitch import verify_and_stitch


def test_mock_server():
    with open("spec/escpos_golden_vectors.json", "r", encoding="utf-8") as f:
        spec = json.load(f)

    tmp_dir = tempfile.mkdtemp(prefix="tileprint_mock_test_")
    port = 19100
    server = MockPrinterServer("127.0.0.1", port, tmp_dir)
    t = threading.Thread(target=server.serve, daemon=True)
    t.start()
    time.sleep(0.3)

    try:
        for idx, vec in enumerate(spec["vectors"], start=1):
            payload = bytes.fromhex(vec["expectedHex"])
            with socket.create_connection(("127.0.0.1", port), timeout=5.0) as s:
                s.sendall(payload)
            time.sleep(0.2)

            png_path = os.path.join(tmp_dir, f"job_{idx:04d}.png")
            assert os.path.exists(png_path), f"Missing decoded PNG for {vec['id']}"
            img = Image.open(png_path).convert("L")
            w, h = vec["width"], vec["height"]
            expected_w = ((w + 7) // 8) * 8
            assert img.width == expected_w, f"{vec['id']}: width {img.width} != {expected_w}"
            assert img.height == h, f"{vec['id']}: height {img.height} != {h}"

            px = img.load()
            for y in range(h):
                for x in range(w):
                    is_black = px[x, y] < 128
                    expected_black = vec["pixels"][y * w + x] == 1
                    assert is_black == expected_black, (
                        f"{vec['id']} pixel mismatch at ({x},{y}): got {is_black}, expected {expected_black}"
                    )
        print(f"[PASS] MockPrinterServer decoded all {len(spec['vectors'])} ESC/POS golden vectors over TCP.")
    finally:
        server.stop()
        t.join(timeout=2.0)
        shutil.rmtree(tmp_dir, ignore_errors=True)


def test_stitcher():
    chart = Image.open("assets/a4_test_chart.png").convert("1")
    tmp_dir = tempfile.mkdtemp(prefix="tileprint_stitch_test_")
    try:
        strip_paths = []
        width_dots = 384
        overlap_dots = 32
        step_x = width_dots - overlap_dots
        for c in range(5):
            src_x = c * step_x
            src_w = min(width_dots, chart.width - src_x)
            strip = Image.new("1", (width_dots, chart.height), 1)
            crop = chart.crop((src_x, 0, src_x + src_w, chart.height))
            strip.paste(crop, (0, 0))
            p = os.path.join(tmp_dir, f"strip_{c+1}.png")
            strip.save(p)
            strip_paths.append(p)

        out_path = os.path.join(tmp_dir, "reconstructed.png")
        res = verify_and_stitch(
            strip_paths=strip_paths,
            output_path=out_path,
            printable_width_dots=width_dots,
            overlap_dots=overlap_dots,
            cols=5,
            rows=1,
            target_width_dots=chart.width,
            target_height_dots=chart.height,
        )
        assert res["passed"], f"Stitch failed: {res}"
        assert res["overlapAgreementPercent"] == 100.0, f"Expected 100% overlap agreement, got {res['overlapAgreementPercent']}"
        print(f"[PASS] verify_stitch.py stitched 5 strips -> {res['reconstructedWidth']}x{res['reconstructedHeight']} (overlap agreement: {res['overlapAgreementPercent']}%)")
    finally:
        shutil.rmtree(tmp_dir, ignore_errors=True)


if __name__ == "__main__":
    test_mock_server()
    test_stitcher()
    print("PHASE 1 SELF-TEST PASSED 100%.")
