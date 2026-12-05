#!/usr/bin/env python3
"""Stáhne verzovaný lokální model a ověří integritu. Bez závislostí."""
from pathlib import Path
import hashlib
import os
import urllib.request

URL = "https://storage.googleapis.com/mediapipe-models/object_detector/efficientdet_lite0/int8/1/efficientdet_lite0.tflite"
SHA256 = "0720bf247bd76e6594ea28fa9c6f7c5242be774818997dbbeffc4da460c723bb"
TARGET = Path(__file__).resolve().parents[1] / "app/src/main/assets/efficientdet_lite0.tflite"
ANIMAL_URL = "https://storage.googleapis.com/mediapipe-models/object_detector/efficientdet_lite2/int8/1/efficientdet_lite2.tflite"
ANIMAL_SHA256 = "b3f50554cb0ea559e90328845f7d9ba4d13c8bff372914d24e06bc8bb72fa896"
ANIMAL_TARGET = TARGET.with_name("efficientdet_lite2.tflite")

def valid(path, expected=SHA256):
    return path.is_file() and hashlib.sha256(path.read_bytes()).hexdigest() == expected

def prepare(url, expected, target, label):
    if valid(target, expected):
        print(f"{label}: model je připraven a ověřen.")
        return
    target.parent.mkdir(parents=True, exist_ok=True)
    temporary = target.with_suffix(".download")
    try:
        print(f"Stahuji {label}…")
        with urllib.request.urlopen(url, timeout=120) as response, temporary.open("wb") as out:
            while block := response.read(1024 * 1024):
                out.write(block)
        if not valid(temporary, expected):
            raise RuntimeError("Kontrolní součet modelu nesouhlasí; soubor nebyl použit.")
        os.replace(temporary, target)
        print(f"{label}: model je připraven a ověřen.")
    finally:
        temporary.unlink(missing_ok=True)

def main():
    prepare(URL, SHA256, TARGET, "EfficientDet Lite0 INT8 / provoz (~4,6 MB)")
    prepare(ANIMAL_URL, ANIMAL_SHA256, ANIMAL_TARGET, "EfficientDet Lite2 INT8 / příroda (~7,5 MB)")

if __name__ == "__main__":
    main()
