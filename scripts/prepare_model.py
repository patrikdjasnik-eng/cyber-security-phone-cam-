#!/usr/bin/env python3
"""Stáhne verzovaný lokální model a ověří integritu. Bez závislostí."""
from pathlib import Path
import hashlib
import os
import urllib.request

URL = "https://storage.googleapis.com/mediapipe-models/object_detector/efficientdet_lite0/int8/1/efficientdet_lite0.tflite"
SHA256 = "0720bf247bd76e6594ea28fa9c6f7c5242be774818997dbbeffc4da460c723bb"
TARGET = Path(__file__).resolve().parents[1] / "app/src/main/assets/efficientdet_lite0.tflite"

def valid(path):
    return path.is_file() and hashlib.sha256(path.read_bytes()).hexdigest() == SHA256

def main():
    if valid(TARGET):
        print("Model je připraven a ověřen.")
        return
    TARGET.parent.mkdir(parents=True, exist_ok=True)
    temporary = TARGET.with_suffix(".download")
    try:
        print("Stahuji EfficientDet Lite0 INT8 (~4,6 MB)…")
        with urllib.request.urlopen(URL, timeout=120) as response, temporary.open("wb") as out:
            while block := response.read(1024 * 1024):
                out.write(block)
        if not valid(temporary):
            raise RuntimeError("Kontrolní součet modelu nesouhlasí; soubor nebyl použit.")
        os.replace(temporary, TARGET)
        print("Model je připraven a ověřen.")
    finally:
        temporary.unlink(missing_ok=True)

if __name__ == "__main__":
    main()
