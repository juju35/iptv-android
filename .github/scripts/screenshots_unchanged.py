"""Puts back the committed screenshots that a new capture changed only slightly.

Text antialiasing varies a little from one emulator run to the next: without this, every run of the Screenshots
workflow would commit new images for nothing. A screenshot
counts as changed when its size changed, or when more than THRESHOLD % of its pixels below the status bar differ
strongly (by more than STRONG on 0-255): a changed word or colour does, even in a single title (a few hundred pixels),
antialiasing does not.

Usage: python .github/scripts/screenshots_unchanged.py screenshots
"""

import subprocess
import sys
from io import BytesIO
from pathlib import Path

from PIL import Image, ImageChops

THRESHOLD = 0.005
STRONG = 128
# Status bar: the top 7 % of the screen.
STATUS_BAR = 0.07


def committed(path: Path) -> Image.Image | None:
    result = subprocess.run(["git", "show", f"HEAD:{path.as_posix()}"], capture_output=True, check=False)
    if result.returncode != 0:
        return None
    try:
        return Image.open(BytesIO(result.stdout)).convert("RGB")
    except OSError:
        # A damaged screenshot in the repository: replaced.
        return None


def main(folders: list[str]) -> None:
    for folder in folders:
        for path in sorted(Path(folder).rglob("*.png")):
            old = committed(path)
            if old is None:
                continue
            new = Image.open(path).convert("RGB")
            if new.size != old.size:
                print(f"changed (size): {path}")
                continue
            top = round(new.height * STATUS_BAR)
            box = (0, top, new.width, new.height)
            diff = ImageChops.difference(new.crop(box), old.crop(box)).convert("L")
            strong = sum(diff.histogram()[STRONG + 1 :]) / (diff.width * diff.height) * 100
            if strong <= THRESHOLD:
                subprocess.run(["git", "checkout", "--", str(path)], check=True)
            else:
                box = diff.point(lambda value: 255 if value > STRONG else 0).getbbox()
                print(f"changed ({strong:.3f} %, in {box}): {path}")


if __name__ == "__main__":
    main(sys.argv[1:])
