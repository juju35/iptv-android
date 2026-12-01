#!/usr/bin/env python3
"""Checks play/listing/ against Google Play's limits, so an upload doesn't fail halfway: text lengths, image sizes, counts."""
import sys
from pathlib import Path

from PIL import Image

LISTING = Path(__file__).resolve().parent / "listing"
TEXTS = {"title.txt": 30, "short_description.txt": 80, "full_description.txt": 4000}
# Exact sizes, or (minimum side, maximum side) for screenshots, whose long side may be at most twice the short one.
IMAGES = {"icon": (512, 512), "featureGraphic": (1024, 500), "tvBanner": (1280, 720)}
SCREENSHOTS = {
    "phoneScreenshots": (2, 8),
    "sevenInchScreenshots": (0, 8),
    "tenInchScreenshots": (0, 8),
    "tvScreenshots": (0, 8),
}


def check(locale):
    errors = []
    for name, limit in TEXTS.items():
        path = locale / name
        if not path.exists():
            errors.append(f"{path}: missing")
        elif len(path.read_text()) > limit:
            errors.append(f"{path}: {len(path.read_text())} characters, {limit} at most")
    images = locale / "images"
    for name, size in IMAGES.items():
        found = sorted(images.glob(f"{name}.*"))
        if not found:
            errors.append(f"{images}/{name}: missing")
            continue
        with Image.open(found[0]) as image:
            if image.size != size:
                errors.append(f"{found[0]}: {image.size}, {size} expected")
            if name == "featureGraphic" and image.mode not in ("RGB", "L"):
                errors.append(f"{found[0]}: no transparency allowed")
    for folder, (least, most) in SCREENSHOTS.items():
        shots = sorted(p for p in (images / folder).glob("*") if p.suffix in (".png", ".jpg", ".jpeg"))
        if not least <= len(shots) <= most:
            errors.append(f"{images / folder}: {len(shots)} screenshots, {least} to {most} expected")
        for shot in shots:
            with Image.open(shot) as image:
                short, long = sorted(image.size)
                if short < 320 or long > 3840 or long > 2 * short:
                    errors.append(f"{shot}: {image.size}, sides 320 to 3840 px and at most 2:1")
    return errors


def main():
    locales = sorted(p for p in LISTING.iterdir() if p.is_dir())
    errors = [error for locale in locales for error in check(locale)]
    for error in errors:
        print(f"::error::{error}")
    print(f"{len(locales)} locales checked, {len(errors)} problems")
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())
