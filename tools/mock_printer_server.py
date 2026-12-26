#!/usr/bin/env python3
"""
TilePrint Mock ESC/POS Thermal Printer Server (TCP Port 9100).
Accepts raw ESC/POS byte streams, decodes GS v 0 raster bands into 1-bit PNGs,
and logs exact dot width, height, band count, byte count, and timing.
"""

import argparse
import json
import os
import signal
import socket
import sys
import threading
import time
from datetime import datetime, timezone
from PIL import Image


class EscPosParser:
    def __init__(self):
        self.bands = []  # list of (width_dots, height_dots, rows_bytes)
        self.init_count = 0
        self.feed_lines = 0
        self.cut_count = 0
        self.unknown_bytes = 0

    def parse(self, data: bytes):
        i = 0
        n = len(data)
        while i < n:
            b = data[i]
            # ESC @ (1B 40) - Initialize printer
            if b == 0x1B and i + 1 < n:
                cmd = data[i + 1]
                if cmd == 0x40:
                    self.init_count += 1
                    i += 2
                    continue
                elif cmd == 0x64 and i + 2 < n:
                    # ESC d n - Print and feed n lines
                    self.feed_lines += data[i + 2]
                    i += 3
                    continue
                else:
                    i += 2
                    continue
            # GS commands (1D)
            elif b == 0x1D and i + 1 < n:
                cmd = data[i + 1]
                # GS v 0 m xL xH yL yH d1...dk
                if cmd == 0x76 and i + 7 < n and data[i + 2] == 0x30:
                    # mode = data[i + 3]
                    xL = data[i + 4]
                    xH = data[i + 5]
                    yL = data[i + 6]
                    yH = data[i + 7]
                    width_bytes = xL + (xH << 8)
                    height_dots = yL + (yH << 8)
                    payload_len = width_bytes * height_dots
                    start = i + 8
                    end = start + payload_len
                    if end <= n:
                        band_data = data[start:end]
                        self.bands.append((width_bytes * 8, height_dots, band_data))
                        i = end
                        continue
                    else:
                        # Incomplete band at end of stream
                        self.unknown_bytes += (n - i)
                        break
                # GS V m [n] - Cut paper
                elif cmd == 0x56 and i + 2 < n:
                    m = data[i + 2]
                    self.cut_count += 1
                    if m in (65, 66) and i + 3 < n:
                        i += 4
                    else:
                        i += 3
                    continue
                else:
                    i += 2
                    continue
            elif b == 0x0A:
                self.feed_lines += 1
                i += 1
                continue
            else:
                self.unknown_bytes += 1
                i += 1

    def to_image(self) -> Image.Image | None:
        if not self.bands:
            return None
        width_dots = max(w for w, _, _ in self.bands)
        total_height = sum(h for _, h, _ in self.bands)
        if width_dots <= 0 or total_height <= 0:
            return None

        img = Image.new("1", (width_dots, total_height), 1)  # 1 = white in PIL mode "1"
        pixels = img.load()
        y_offset = 0
        for w_dots, h_dots, band_bytes in self.bands:
            w_bytes = w_dots // 8
            for row in range(h_dots):
                row_start = row * w_bytes
                for bx in range(w_bytes):
                    byte_val = band_bytes[row_start + bx]
                    if byte_val == 0:
                        continue
                    base_x = bx * 8
                    for bit in range(8):
                        if (byte_val >> (7 - bit)) & 1:
                            pixels[base_x + bit, y_offset + row] = 0  # 0 = black
            y_offset += h_dots
        return img


class MockPrinterServer:
    def __init__(self, host: str, port: int, out_dir: str):
        self.host = host
        self.port = port
        self.out_dir = out_dir
        os.makedirs(self.out_dir, exist_ok=True)
        self.job_counter = self._detect_next_job_number()
        self.lock = threading.Lock()
        self.running = True
        self.sock = None

    def _detect_next_job_number(self) -> int:
        existing = [
            f for f in os.listdir(self.out_dir)
            if f.startswith("job_") and f.endswith(".png")
        ]
        if not existing:
            return 1
        nums = []
        for f in existing:
            try:
                nums.append(int(f[4:-4]))
            except ValueError:
                pass
        return max(nums, default=0) + 1

    def _log(self, msg: str):
        ts = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
        line = f"[{ts}] {msg}"
        print(line, flush=True)
        with open(os.path.join(self.out_dir, "server.log"), "a", encoding="utf-8") as f:
            f.write(line + "\n")

    def handle_client(self, conn: socket.socket, addr):
        t0 = time.monotonic()
        chunks = []
        total_bytes = 0
        conn.settimeout(5.0)
        try:
            while True:
                try:
                    chunk = conn.recv(65536)
                except socket.timeout:
                    break
                if not chunk:
                    break
                chunks.append(chunk)
                total_bytes += len(chunk)
        except Exception as e:
            self._log(f"Client {addr} error: {e}")
        finally:
            conn.close()

        elapsed_ms = round((time.monotonic() - t0) * 1000.0, 2)
        raw = b"".join(chunks)
        if not raw:
            return

        parser = EscPosParser()
        parser.parse(raw)
        img = parser.to_image()

        with self.lock:
            job_id = self.job_counter
            self.job_counter += 1

        png_name = f"job_{job_id:04d}.png"
        png_path = os.path.join(self.out_dir, png_name)
        width_dots = img.width if img else 0
        height_dots = img.height if img else 0
        if img:
            img.save(png_path)

        record = {
            "jobId": job_id,
            "file": png_name if img else None,
            "widthDots": width_dots,
            "heightDots": height_dots,
            "bandCount": len(parser.bands),
            "recvChunks": len(chunks),
            "totalBytes": total_bytes,
            "initCount": parser.init_count,
            "feedLines": parser.feed_lines,
            "cutCount": parser.cut_count,
            "unknownBytes": parser.unknown_bytes,
            "elapsedMs": elapsed_ms,
            "timestamp": datetime.now(timezone.utc).isoformat(),
        }

        jobs_file = os.path.join(self.out_dir, "jobs.jsonl")
        with self.lock:
            with open(jobs_file, "a", encoding="utf-8") as f:
                f.write(json.dumps(record) + "\n")

        self._log(
            f"Job #{job_id:04d} from {addr[0]}:{addr[1]} -> "
            f"{width_dots}x{height_dots} dots, bands={len(parser.bands)}, "
            f"bytes={total_bytes}, chunks={len(chunks)}, {elapsed_ms}ms, saved={png_name if img else 'NONE'}"
        )

    def serve(self):
        self.sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        self.sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        self.sock.bind((self.host, self.port))
        self.sock.listen(16)
        self.sock.settimeout(1.0)
        self._log(f"TilePrint Mock ESC/POS Server listening on {self.host}:{self.port} -> {self.out_dir}")

        while self.running:
            try:
                conn, addr = self.sock.accept()
                t = threading.Thread(target=self.handle_client, args=(conn, addr), daemon=True)
                t.start()
            except socket.timeout:
                continue
            except OSError:
                break

        if self.sock:
            self.sock.close()
        self._log("Server stopped.")

    def stop(self):
        self.running = False


def main():
    parser = argparse.ArgumentParser(description="TilePrint Mock ESC/POS TCP 9100 Server")
    parser.add_argument("--host", default="0.0.0.0")
    parser.add_argument("--port", type=int, default=9100)
    parser.add_argument("--out-dir", default="artifacts/printed_strips")
    args = parser.parse_args()

    server = MockPrinterServer(args.host, args.port, args.out_dir)

    def handle_sig(signum, frame):
        server.stop()

    signal.signal(signal.SIGINT, handle_sig)
    signal.signal(signal.SIGTERM, handle_sig)
    server.serve()


if __name__ == "__main__":
    main()
