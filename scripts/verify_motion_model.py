#!/usr/bin/env python3
"""Spustí skutečný model nad vlastními obrázky. Obrázky nestahuje ani neodesílá.

Testovací závislosti: mediapipe==0.10.32, Pillow, numpy. Nejsou potřeba v APK.
Příklad: python scripts/verify_motion_model.py --case auto.jpg car --case lide.jpg person
Výstup JSON obsahuje detekce a čas CPU; neověřuje kameru telefonu ani přesnost km/h.
"""
import argparse
import hashlib
import json
from pathlib import Path
import sys
import time

from prepare_model import TARGET, SHA256, ANIMAL_TARGET, ANIMAL_SHA256


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--model", choices=["traffic", "animals"], default="traffic", help="Model provozu nebo přírody; oba běží offline.")
    parser.add_argument("--case", nargs=2, action="append", required=True,
                        metavar=("OBRAZEK", "TRIDY"), help="Cesta a očekávané třídy oddělené čárkou; lze opakovat.")
    args = parser.parse_args()
    target, expected_hash = (ANIMAL_TARGET, ANIMAL_SHA256) if args.model == "animals" else (TARGET, SHA256)
    if not target.is_file() or hashlib.sha256(target.read_bytes()).hexdigest() != expected_hash:
        parser.error("Chybí ověřený model; spusť python scripts/prepare_model.py.")
    try:
        import mediapipe as mp
        import numpy as np
        from PIL import Image
    except ImportError as error:
        parser.error(f"Chybí testovací závislost ({error.name}). Nainstaluj mediapipe==0.10.32 Pillow numpy.")

    options = mp.tasks.vision.ObjectDetectorOptions(
        base_options=mp.tasks.BaseOptions(model_asset_path=str(target)),
        running_mode=mp.tasks.vision.RunningMode.IMAGE, max_results=50, score_threshold=0.30)
    report = {"model": args.model, "model_sha256": expected_hash, "score_threshold": 0.30, "mediapipe": mp.__version__,
              "environment": "desktop CPU, nejde o test telefonu", "cases": [], "passed": True}
    with mp.tasks.vision.ObjectDetector.create_from_options(options) as detector:
        for path, expected in args.case:
            try:
                # I jednokanálové testovací fotografie musí mít tři RGB kanály.
                with Image.open(path) as source:
                    pixels = np.asarray(source.convert("RGB")).copy()
                image = mp.Image(image_format=mp.ImageFormat.SRGB, data=pixels)
                started = time.perf_counter()
                result = detector.detect(image)
                millis = round((time.perf_counter()-started)*1000, 1)
                detections = []
                for item in result.detections:
                    category = max(item.categories, key=lambda value: value.score)
                    box = item.bounding_box
                    detections.append({"label": category.category_name, "score": round(category.score, 4),
                                       "box": [box.origin_x, box.origin_y, box.width, box.height]})
                missing = sorted(set(expected.split(",")) - {item["label"] for item in detections})
                report["cases"].append({"image": Path(path).name, "expected": expected.split(","),
                                        "missing": missing, "duration_ms": millis, "detections": detections})
                report["passed"] &= not missing
            except Exception as error:
                report["passed"] = False
                report["cases"].append({"image": Path(path).name, "error": f"{type(error).__name__}: {error}"})
    print(json.dumps(report, ensure_ascii=False, indent=2))
    return 0 if report["passed"] else 1


if __name__ == "__main__":
    sys.exit(main())
