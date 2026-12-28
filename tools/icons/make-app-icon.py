#!/usr/bin/env python3
"""Write the Android launcher icon of the app from the Rnote logo of the original desktop app.

The logo is `misc/assets/rnote-anywhere.svg`: the Rnote logo with the ink stroke recoloured
red, so the unofficial port is told apart from the original app. It is rendered
with a headless Chromium (the Playwright one in the cache, or set CHROME) into:

  android/app/src/main/res/mipmap-<density>/ic_launcher.png            the old square icon
  android/app/src/main/res/mipmap-<density>/ic_launcher_round.png      the old round icon
  android/app/src/main/res/mipmap-<density>/ic_launcher_foreground.png the adaptive icon layer
  android/app/src/main/res/mipmap-anydpi-v26/ic_launcher*.xml          the adaptive icons
  android/app/src/main/res/values/colors.xml                          the icon background
  web/public/rnote.svg                                                favicon of the web app

The adaptive foreground is a 108 dp canvas with the logo at 72 dp, the usual size for an
adaptive icon, on the page colour of the logo.
"""

import os
import pathlib
import shutil
import subprocess
import tempfile

ROOT = pathlib.Path(__file__).resolve().parents[2]
SVG = ROOT / "misc/assets/rnote-anywhere.svg"
RES = ROOT / "android/app/src/main/res"
DENSITIES = {"mdpi": 1.0, "hdpi": 1.5, "xhdpi": 2.0, "xxhdpi": 3.0, "xxxhdpi": 4.0}
BACKGROUND = "#ffffff"


def chrome():
    if os.environ.get("CHROME"):
        return os.environ["CHROME"]
    base = pathlib.Path.home() / ".cache/ms-playwright"
    candidates = sorted(base.glob("chromium_headless_shell-*/chrome-headless-shell-linux64/chrome-headless-shell"))
    if not candidates:
        raise SystemExit("No headless Chromium found. Set CHROME to its path.")
    return str(candidates[-1])


def render(html, width, height, out):
    with tempfile.TemporaryDirectory() as folder:
        page = pathlib.Path(folder) / "page.html"
        page.write_text(html)
        subprocess.run([chrome(), "--no-sandbox", "--disable-gpu", "--hide-scrollbars",
                        "--default-background-color=00000000", f"--window-size={width},{height}",
                        f"--screenshot={out}", page.as_uri()], check=True, capture_output=True)


def page(svg_url, canvas, logo, round_bg):
    shape = 'border-radius:50%;background:#ffffff;' if round_bg else ''
    return ('<!doctype html><html><body style="margin:0"><div style="display:flex;align-items:center;'
            f'justify-content:center;width:{canvas}px;height:{canvas}px;{shape}">'
            f'<img src="{svg_url}" width="{logo}" height="{logo}" style="display:block"></div></body></html>')


def main():
    svg_url = SVG.resolve().as_uri()
    for name, density in DENSITIES.items():
        folder = RES / f"mipmap-{name}"
        folder.mkdir(parents=True, exist_ok=True)
        size = round(48 * density)
        render(page(svg_url, size, size, False), size, size, folder / "ic_launcher.png")
        render(page(svg_url, size, round(size * 0.82), True), size, size, folder / "ic_launcher_round.png")
        canvas = round(108 * density)
        render(page(svg_url, canvas, round(72 * density), False), canvas, canvas, folder / "ic_launcher_foreground.png")
    adaptive = ('<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
                '    <background android:drawable="@color/ic_launcher_background" />\n'
                '    <foreground android:drawable="@mipmap/ic_launcher_foreground" />\n'
                '</adaptive-icon>\n')
    anydpi = RES / "mipmap-anydpi-v26"
    anydpi.mkdir(parents=True, exist_ok=True)
    for name in ("ic_launcher.xml", "ic_launcher_round.xml"):
        (anydpi / name).write_text(adaptive)
    colors = RES / "values/colors.xml"
    colors.write_text('<?xml version="1.0" encoding="utf-8"?>\n<resources>\n'
                      f'    <color name="ic_launcher_background">{BACKGROUND}</color>\n</resources>\n')
    public = ROOT / "web/public"
    public.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(SVG, public / "rnote.svg")
    print("launcher icons written from", SVG.relative_to(ROOT))


if __name__ == "__main__":
    main()
