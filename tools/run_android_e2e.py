#!/usr/bin/env python3
"""
Automated Android E2E Runner & Video/GIF Recorder for Printile (E2E-01 .. E2E-05).
"""

import json
import os
import subprocess
import sys
import time

FLOWS = [
    ("E2E-01", "e2e01_printerSetupAndTestPrint"),
    ("E2E-02", "e2e02_autoTilingStripModeA4On58mm"),
    ("E2E-03", "e2e03_autoTilingGridModeSelectiveReprint"),
    ("E2E-04", "e2e04_pdfImportAndDitheringComparison"),
    ("E2E-05", "e2e05_thermerReceiptBuilderVietnameseQrBarcode"),
]


def run(cmd, check=True):
    print(f"$ {' '.join(cmd)}", flush=True)
    res = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    if res.stdout:
        print(res.stdout, flush=True)
    if check and res.returncode != 0:
        raise RuntimeError(f"Command failed ({res.returncode}): {' '.join(cmd)}")
    return res


def setup_device():
    run(["adb", "reverse", "tcp:9100", "tcp:9100"])
    run(["adb", "shell", "mkdir", "-p", "/storage/emulated/0/Download"])
    run(["adb", "push", "assets/a4_test_chart.png", "/storage/emulated/0/Download/a4_test_chart.png"])
    run(["adb", "push", "assets/test_document_2pages.pdf", "/storage/emulated/0/Download/test_document_2pages.pdf"])
    run(["adb", "install", "-r", "android/app/build/outputs/apk/debug/app-debug.apk"])
    run(["adb", "install", "-r", "android/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk"])
    run(["adb", "shell", "pm", "grant", "com.tileprint", "android.permission.READ_EXTERNAL_STORAGE"], check=False)
    run(["adb", "shell", "appops", "set", "com.tileprint", "MANAGE_EXTERNAL_STORAGE", "allow"], check=False)
    # Dismiss any system lock screen / stay awake
    run(["adb", "shell", "wm", "dismiss-keyguard"], check=False)
    run(["adb", "shell", "svc", "power", "stayon", "true"], check=False)


def count_jobs() -> int:
    jobs_file = "artifacts/printed_strips/jobs.jsonl"
    if not os.path.exists(jobs_file):
        return 0
    with open(jobs_file, "r", encoding="utf-8") as f:
        return sum(1 for line in f if line.strip())


def run_flow(flow_id: str, test_method: str) -> dict:
    out_dir = "artifacts/e2e/android"
    os.makedirs(out_dir, exist_ok=True)
    remote_mp4 = f"/data/local/tmp/{flow_id}.mp4"
    local_mp4 = os.path.join(out_dir, f"{flow_id}.mp4")
    local_gif = os.path.join(out_dir, f"{flow_id}.gif")
    local_png = os.path.join(out_dir, f"{flow_id}_keyframe.png")

    run(["adb", "shell", "rm", "-f", remote_mp4], check=False)
    jobs_before = count_jobs()

    # Start screenrecord
    rec_proc = subprocess.Popen(
        ["adb", "shell", "screenrecord", "--bit-rate", "4000000", "--time-limit", "120", remote_mp4],
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
    )
    time.sleep(1.0)

    passed = False
    output_text = ""
    try:
        res = run([
            "adb", "shell", "am", "instrument", "-w",
            "-e", "class", f"com.tileprint.TilePrintE2ETests#{test_method}",
            "com.tileprint.test/androidx.test.runner.AndroidJUnitRunner",
        ], check=False)
        output_text = res.stdout or ""
        passed = ("OK (1 test)" in output_text)
    finally:
        # Stop screenrecord cleanly so MP4 moov atom is written
        subprocess.run(["adb", "shell", "pkill", "-INT", "screenrecord"], check=False)
        try:
            rec_proc.wait(timeout=8)
        except subprocess.TimeoutExpired:
            rec_proc.kill()
        time.sleep(1.5)

    run(["adb", "pull", remote_mp4, local_mp4], check=False)
    if os.path.exists(local_mp4) and os.path.getsize(local_mp4) > 1000:
        run([
            "ffmpeg", "-y", "-sseof", "-8", "-i", local_mp4, "-vframes", "1", "-update", "1", local_png
        ], check=False)
        run([
            "ffmpeg", "-y", "-i", local_mp4,
            "-vf", "fps=10,scale=480:-1:flags=lanczos,split[s0][s1];[s0]palettegen[p];[s1][p]paletteuse",
            local_gif,
        ], check=False)

    jobs_after = count_jobs()
    return {
        "flowId": flow_id,
        "testMethod": test_method,
        "passed": passed,
        "jobsBefore": jobs_before,
        "jobsAfter": jobs_after,
        "newJobs": jobs_after - jobs_before,
        "mp4": local_mp4,
        "mp4Size": os.path.getsize(local_mp4) if os.path.exists(local_mp4) else 0,
        "gif": local_gif,
        "gifSize": os.path.getsize(local_gif) if os.path.exists(local_gif) else 0,
        "keyframe": local_png,
        "keyframeSize": os.path.getsize(local_png) if os.path.exists(local_png) else 0,
    }


def main():
    import argparse
    parser = argparse.ArgumentParser()
    parser.add_argument("--flow", default="", help="Comma-separated flow IDs e.g. E2E-02,E2E-03")
    parser.add_argument("--skip-setup", action="store_true")
    args = parser.parse_args()

    if not args.skip_setup:
        setup_device()

    selected = set(f.strip() for f in args.flow.split(",") if f.strip())
    flows_to_run = [f for f in FLOWS if not selected or f[0] in selected]

    results = []
    e2e02_job_range = None

    for flow_id, method in flows_to_run:
        r = run_flow(flow_id, method)
        results.append(r)
        if flow_id == "E2E-02":
            e2e02_job_range = (r["jobsBefore"] + 1, r["jobsAfter"])
        if not r["passed"]:
            print(f"[FAIL] {flow_id} failed!", flush=True)

    # Run verify_stitch.py on E2E-02's 5 strips if 5 strips were received
    stitch_result = None
    if e2e02_job_range and (e2e02_job_range[1] - e2e02_job_range[0] + 1) >= 5:
        start_id, end_id = e2e02_job_range
        strip_paths = [f"artifacts/printed_strips/job_{j:04d}.png" for j in range(start_id, start_id + 5)]
        cmd = [
            "python3", "tools/verify_stitch.py",
            *strip_paths,
            "-o", "artifacts/printed_strips/reconstructed_poster.png",
            "--width-dots", "384",
            "--overlap-dots", "32",
            "--header-height", "64",
            "--cols", "5",
            "--rows", "1",
            "--target-width", "1680",
            "--target-height", "2376",
        ]
        sres = run(cmd, check=False)
        stitch_result = sres.stdout

    summary = {"flows": results, "stitchResult": stitch_result}
    suffix = "_" + "_".join(f[0] for f in flows_to_run) if selected else ""
    with open(f"artifacts/e2e/android/e2e_results{suffix}.json", "w", encoding="utf-8") as f:
        json.dump(summary, f, indent=2)
    print(json.dumps(summary, indent=2))

    all_passed = all(r["passed"] for r in results)
    sys.exit(0 if all_passed else 1)


if __name__ == "__main__":
    main()
