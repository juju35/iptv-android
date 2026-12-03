#!/usr/bin/env python3
"""Play Store listing graphics, from the app's icon and the screenshots the CI takes (screenshots/).

Writes play/listing/<locale>/images/ (fastlane supply's layout), to upload in the Play Console: icon (512), feature graphic
(1024 x 500), TV banner (1280 x 720), phone and tablet screenshots with a caption (JPEG), TV screenshots as captured (Google
wants TV screenshots without frames).

Needs Pillow, rsvg-convert and the Inter font. Run again when the screenshots change: `python3 play/graphics.py`.
"""
import re
import shutil
import subprocess
import tempfile
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parent.parent
SHOTS = ROOT / "screenshots"
OUT = ROOT / "play" / "listing"
FONTS = Path("/usr/share/fonts/opentype/inter")
FOREGROUND = ROOT / "app/src/main/res/drawable/ic_launcher_foreground.xml"

BACKGROUND = (14, 11, 31)
VIOLET_START = (91, 46, 224)
VIOLET_END = (139, 75, 240)
ACCENT_SOFT = (196, 181, 253)
WHITE = (255, 255, 255)
JPEG_QUALITY = 92

PAGES = ["home", "movies", "movie", "series", "live", "settings", "search"]

TEXT = {
    "en-US": {
        "tagline": ["Live TV, movies and series", "from your Xtream or Stalker provider"],
        "captions": [
            "Your channels, movies and series in one place",
            "Huge catalogs, browsed instantly",
            "Details, cast and trailers",
            "Seasons and episodes, resumed where you left off",
            "Live TV with the programme guide",
            "Xtream and Stalker accounts, synced across devices",
            "Search everything at once",
        ],
    },
    "fr-FR": {
        "tagline": ["TV en direct, films et séries", "de votre fournisseur Xtream ou Stalker"],
        "captions": [
            "Vos chaînes, films et séries au même endroit",
            "Des catalogues immenses, parcourus instantanément",
            "Fiches, casting et bandes-annonces",
            "Saisons et épisodes, repris là où vous en étiez",
            "La TV en direct avec le guide des programmes",
            "Comptes Xtream et Stalker, synchronisés entre appareils",
            "Cherchez partout à la fois",
        ],
    },
    "es-ES": {
        "tagline": ["TV en directo, películas y series", "de tu proveedor Xtream o Stalker"],
        "captions": [
            "Tus canales, películas y series en un solo lugar",
            "Catálogos enormes, al instante",
            "Fichas, reparto y tráilers",
            "Temporadas y episodios, donde lo dejaste",
            "TV en directo con la guía de programación",
            "Cuentas Xtream y Stalker, sincronizadas entre dispositivos",
            "Busca en todo a la vez",
        ],
    },
    "de-DE": {
        "tagline": ["Live-TV, Filme und Serien", "von deinem Xtream- oder Stalker-Anbieter"],
        "captions": [
            "Deine Sender, Filme und Serien an einem Ort",
            "Riesige Kataloge, sofort durchstöbert",
            "Details, Besetzung und Trailer",
            "Staffeln und Folgen, weiter wo du warst",
            "Live-TV mit Programmführer",
            "Xtream- und Stalker-Konten, auf allen Geräten synchron",
            "Alles auf einmal durchsuchen",
        ],
    },
}


def font(weight, size):
    return ImageFont.truetype(str(FONTS / f"Inter-{weight}.otf"), size)


def fitted(weight, size, text, width):
    """[size], or smaller until [text] fits in [width]."""
    while font(weight, size).getlength(text) > width:
        size -= 1
    return font(weight, size)


def gradient(size, start, end):
    """A linear gradient from the top left corner to the bottom right one."""
    width, height = size
    ramp = Image.new("L", size)
    ramp.putdata([round(255 * (x / width + y / height) / 2) for y in range(height) for x in range(width)])
    return Image.composite(Image.new("RGB", size, end), Image.new("RGB", size, start), ramp)


def glow(canvas, center, radius, color, strength):
    """A soft violet light behind the content."""
    layer = Image.new("RGB", canvas.size, (0, 0, 0))
    x, y = center
    ImageDraw.Draw(layer).ellipse((x - radius, y - radius, x + radius, y + radius), fill=color)
    layer = layer.filter(ImageFilter.GaussianBlur(radius / 2))
    return ImageChops.add(canvas, Image.eval(layer, lambda v: int(v * strength)))


def stage(size):
    """The dark background of the listing: the app's background lit by its violet."""
    width, height = size
    canvas = Image.new("RGB", size, BACKGROUND)
    canvas = glow(canvas, (int(width * 0.15), int(height * 0.05)), int(max(size) * 0.45), VIOLET_START, 0.55)
    return glow(canvas, (int(width * 0.95), int(height * 0.95)), int(max(size) * 0.4), VIOLET_END, 0.35)


def tv_mark(size):
    """The icon's TV (its foreground vector, white on transparent), rendered by rsvg-convert."""
    xml = FOREGROUND.read_text()
    paths = []
    for attributes in re.findall(r"<path ([^>]*?)/>", xml, re.S):
        fields = dict(re.findall(r'android:(\w+)="([^"]*)"', attributes))
        style = []
        for key, svg in (("fillColor", "fill"), ("strokeColor", "stroke")):
            if key in fields:
                argb = fields[key].lstrip("#")
                style.append(f'{svg}="#{argb[2:]}" {svg}-opacity="{int(argb[:2], 16) / 255:.3f}"')
        if "fillColor" not in fields:
            style.append('fill="none"')
        if "strokeWidth" in fields:
            style.append(f'stroke-width="{fields["strokeWidth"]}"')
        if "strokeLineCap" in fields:
            style.append(f'stroke-linecap="{fields["strokeLineCap"]}"')
        paths.append(f'<path d="{fields["pathData"]}" {" ".join(style)}/>')
    # The TV alone, without the adaptive icon's safe-zone margins.
    svg = (
        f'<svg xmlns="http://www.w3.org/2000/svg" width="{size}" height="{size}" viewBox="20 16 68 70">'
        + "".join(paths)
        + "</svg>"
    )
    with tempfile.TemporaryDirectory() as folder:
        source, target = Path(folder, "tv.svg"), Path(folder, "tv.png")
        source.write_text(svg)
        subprocess.run(["rsvg-convert", "-w", str(size), "-h", str(size), "-o", str(target), str(source)], check=True)
        return Image.open(target).convert("RGBA")


def rounded(image, radius):
    mask = Image.new("L", image.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, *image.size), radius, fill=255)
    image = image.convert("RGBA")
    image.putalpha(mask)
    return image


def shadowed(canvas, image, position, blur, offset=(0, 0), opacity=150):
    """Pastes [image] (with alpha) at [position] over a soft shadow."""
    shadow = Image.new("RGBA", canvas.size, (0, 0, 0, 0))
    silhouette = Image.new("RGBA", image.size, (0, 0, 0, opacity))
    shadow.paste(silhouette, (position[0] + offset[0], position[1] + offset[1]), image)
    shadow = shadow.filter(ImageFilter.GaussianBlur(blur))
    canvas = Image.alpha_composite(canvas.convert("RGBA"), shadow)
    canvas.alpha_composite(image, position)
    return canvas


def device(screenshot, width, radius, bezel):
    """The screenshot scaled to [width], in a thin dark bezel with rounded corners."""
    height = round(screenshot.height * width / screenshot.width)
    screen = rounded(screenshot.resize((width, height), Image.LANCZOS), radius)
    frame = rounded(Image.new("RGB", (width + 2 * bezel, height + 2 * bezel), (28, 24, 48)), radius + bezel)
    ImageDraw.Draw(frame).rounded_rectangle(
        (0, 0, frame.width - 1, frame.height - 1), radius + bezel, outline=(70, 60, 110), width=max(2, bezel // 6)
    )
    frame.alpha_composite(screen, (bezel, bezel))
    return frame


def wrap(text, typeface, width):
    lines, line = [], ""
    for word in text.split():
        candidate = f"{line} {word}".strip()
        if typeface.getlength(candidate) <= width or not line:
            line = candidate
        else:
            lines.append(line)
            line = word
    return lines + [line]


def caption(canvas, text, top, size, width):
    """Centered bold lines from [top]; returns where they end."""
    draw = ImageDraw.Draw(canvas)
    typeface = font("Bold", size)
    for line in wrap(text, typeface, width):
        draw.text((canvas.width / 2, top), line, font=typeface, fill=WHITE, anchor="ma")
        top += round(size * 1.22)
    return top


def icon():
    """512 x 512, full bleed: Play rounds the corners itself."""
    canvas = gradient((512, 512), VIOLET_START, VIOLET_END).convert("RGBA")
    mark = tv_mark(372)
    canvas.alpha_composite(mark, ((512 - mark.width) // 2, (512 - mark.height) // 2 + 6))
    return canvas


def app_badge(size):
    """The launcher icon as shown on a home screen: rounded, for the banners."""
    return rounded(icon().resize((size, size), Image.LANCZOS), round(size * 0.22))


def feature_graphic(text):
    """1024 x 500, no transparency: the icon, the name and what it does, and the TV app on the right."""
    canvas = stage((1024, 500)).convert("RGBA")
    tv = device(Image.open(SHOTS / "tv-1-home.png").convert("RGB"), 560, 14, 8)
    tv = tv.rotate(-6, resample=Image.BICUBIC, expand=True)
    canvas = shadowed(canvas, tv, (590, 92), 26, (0, 18), 170)
    canvas = shadowed(canvas, app_badge(104), (64, 92), 18, (0, 10), 140)
    draw = ImageDraw.Draw(canvas)
    draw.text((60, 300), "Zaptiva", font=font("ExtraBold", 84), fill=WHITE, anchor="ls")
    first, second = text["tagline"]
    draw.text((64, 352), first, font=fitted("SemiBold", 30, first, 480), fill=WHITE, anchor="ls")
    draw.text((64, 392), second, font=fitted("Medium", 24, second, 480), fill=ACCENT_SOFT, anchor="ls")
    return canvas.convert("RGB")


def tv_banner():
    """1280 x 720, Android TV's banner in the store: the icon's TV and the name on the violet gradient."""
    canvas = gradient((1280, 720), VIOLET_START, VIOLET_END).convert("RGBA")
    canvas = glow(canvas.convert("RGB"), (300, 120), 420, (255, 255, 255), 0.12).convert("RGBA")
    mark = tv_mark(400)
    canvas.alpha_composite(mark, (120, 150))
    name = "Zaptiva"
    ImageDraw.Draw(canvas).text((600, 400), name, font=fitted("ExtraBold", 220, name, 600), fill=WHITE, anchor="ls")
    return canvas.convert("RGB")


def phone_shot(screenshot, text):
    """1080 x 1920 (Play refuses phone screenshots longer than 2:1, the captures are 9:20): caption, then the phone."""
    canvas = stage((1080, 1920))
    bottom = caption(canvas, text, 96, 68, 920)
    phone = device(screenshot, 800, 60, 20)
    top = bottom + 64
    return shadowed(canvas, phone, ((1080 - phone.width) // 2, top), 40, (0, 24), 170).convert("RGB")


def tablet_shot(screenshot, text):
    """2560 x 1600 like the captures: caption, then the tablet, cut by the bottom edge."""
    canvas = stage((2560, 1600))
    bottom = caption(canvas, text, 110, 92, 2200)
    tablet = device(screenshot, 2080, 48, 26)
    return shadowed(canvas, tablet, ((2560 - tablet.width) // 2, bottom + 70), 50, (0, 30), 170).convert("RGB")


def main():
    for locale in TEXT:
        shutil.rmtree(OUT / locale / "images", ignore_errors=True)
    shared_icon, shared_banner = icon(), tv_banner()
    for locale, text in TEXT.items():
        images = OUT / locale / "images"
        for folder in ("phoneScreenshots", "sevenInchScreenshots", "tenInchScreenshots", "tvScreenshots"):
            (images / folder).mkdir(parents=True)
        shared_icon.save(images / "icon.png", optimize=True)
        shared_banner.save(images / "tvBanner.png", optimize=True)
        feature_graphic(text).save(images / "featureGraphic.png", optimize=True)
        for number, (page, words) in enumerate(zip(PAGES, text["captions"]), start=1):
            name = f"{number}-{page}"
            phone = phone_shot(Image.open(SHOTS / f"phone-{name}.png").convert("RGB"), words)
            phone.save(images / "phoneScreenshots" / f"{name}.jpg", quality=JPEG_QUALITY)
            tablet = tablet_shot(Image.open(SHOTS / f"tablet-{name}.png").convert("RGB"), words)
            tablet.save(images / "tenInchScreenshots" / f"{name}.jpg", quality=JPEG_QUALITY)
            seven = tablet.resize((1600, 1000), Image.LANCZOS)
            seven.save(images / "sevenInchScreenshots" / f"{name}.jpg", quality=JPEG_QUALITY)
            shutil.copy(SHOTS / f"tv-{name}.png", images / "tvScreenshots" / f"{name}.png")
        print(locale, "done")


if __name__ == "__main__":
    main()
