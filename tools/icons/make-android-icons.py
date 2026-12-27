#!/usr/bin/env python3
"""Write the Compose ImageVectors of the Android app from the icon data of the web app.

Sources, the same the web app draws from:
  web/src/ui/icons.ts         the web app's own icons: 24 px grid, strokes of 1.7
  web/src/ui/penicons.ts      the solid pen and tool icons of desktop Rnote: 16 px grid
  web/src/ui/desktopicons.ts  the other desktop icons, with groups, transforms and fades
  web/src/ui/ColorIcon.svelte the three colour icons of the colour bar

Output: android/app/src/main/java/com/rnote/android/ui/icons/RnoteIconData.kt
Icons are found by the same names as in the web app. Basic shapes (rect, circle,
ellipse) become path data. A transform of group or path of the desktop icons is
split into the rotation, scale and translation a Compose vector group has. A
skewed rounded rectangle (the fade of the fill colour icon) becomes curves
through its matrix instead. A dashed stroke is drawn solid, because a Compose
vector path has no dashes (one web icon, `split`).

Needs only the standard library.
"""

import json
import math
import pathlib
import re
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parents[2]
WEB = ROOT / "web/src/ui"
OUT = ROOT / "android/app/src/main/java/com/rnote/android/ui/icons/RnoteIconData.kt"

NS = "{http://www.w3.org/2000/svg}"


# ---- reading the sources --------------------------------------------------------

def js_value(text):
    """A JS double quoted string literal, read as JSON."""
    return json.loads('"' + text + '"')


def read_web_icons():
    """name -> svg markup (icons.ts)."""
    text = (WEB / "icons.ts").read_text()
    body = text[text.index("const PATHS"):text.index("export function")]
    out = {}
    for m in re.finditer(r"^  (\w+):\s*\n?\s*'((?:[^'\\]|\\.)*)',", body, re.M | re.S):
        out[m.group(1)] = m.group(2).replace("\\'", "'").replace("\\\\", "\\")
    return out


def read_pen_icons():
    """name -> list of path data (penicons.ts)."""
    text = (WEB / "penicons.ts").read_text()
    body = text[text.index("export const PEN_ICON_PATHS"):text.index("export const SHAPE_ICON")]
    out = {}
    for m in re.finditer(r"^  '?([\w-]+)'?:\s*\[\n((?:    \".*\",\n)+)  \],", body, re.M):
        out[m.group(1)] = [js_value(p) for p in re.findall(r'    "(.*)",', m.group(2))]
    return out


def read_desktop_icons():
    """name -> (box, svg markup) (desktopicons.ts)."""
    text = (WEB / "desktopicons.ts").read_text()
    out = {}
    for m in re.finditer(r'^  "([\w-]+)": \{ box: "([^"]*)", svg: "((?:[^"\\]|\\.)*)" \},$', text, re.M):
        out[m.group(1)] = (m.group(2), js_value(m.group(3)))
    return out


def read_color_icons():
    """name -> svg markup, from the branches of ColorIcon.svelte."""
    text = (WEB / "ColorIcon.svelte").read_text()
    svg_end = text.index("</svg>")
    parts = re.findall(r"\{#if name === '([\w-]+)'\}|\{:else if name === '([\w-]+)'\}", text[:svg_end])
    marks = [(m.start(), m.end(), m.group(1) or m.group(2)) for m in
             re.finditer(r"\{#if name === '([\w-]+)'\}|\{:else if name === '([\w-]+)'\}", text[:svg_end])]
    out = {}
    for i, (start, end, name) in enumerate(marks):
        stop = marks[i + 1][0] if i + 1 < len(marks) else svg_end
        out[name] = text[end:stop].strip()
    return out


# ---- shapes to path data --------------------------------------------------------

def circle_path(cx, cy, r):
    return f"M{cx - r},{cy}A{r},{r} 0 1 0 {cx + r},{cy}A{r},{r} 0 1 0 {cx - r},{cy}Z"


def ellipse_path(cx, cy, rx, ry):
    return f"M{cx - rx},{cy}A{rx},{ry} 0 1 0 {cx + rx},{cy}A{rx},{ry} 0 1 0 {cx - rx},{cy}Z"


def rect_path(x, y, w, h, rx, ry):
    if not rx and not ry:
        return f"M{x},{y}H{x + w}V{y + h}H{x}Z"
    return (
        f"M{x + rx},{y}H{x + w - rx}A{rx},{ry} 0 0 1 {x + w},{y + ry}V{y + h - ry}"
        f"A{rx},{ry} 0 0 1 {x + w - rx},{y + h}H{x + rx}A{rx},{ry} 0 0 1 {x},{y + h - ry}"
        f"V{y + ry}A{rx},{ry} 0 0 1 {x + rx},{y}Z"
    )


# ---- matrices: a, b, c, d, e, f mean x' = a x + c y + e, y' = b x + d y + f -------

IDENT = (1.0, 0.0, 0.0, 1.0, 0.0, 0.0)
TRANSFORM_RE = re.compile(r"(matrix|translate|scale|rotate)\s*\(([^)]*)\)")


def mat_mul(p, q):
    a1, b1, c1, d1, e1, f1 = p
    a2, b2, c2, d2, e2, f2 = q
    return (
        a1 * a2 + c1 * b2, b1 * a2 + d1 * b2,
        a1 * c2 + c1 * d2, b1 * c2 + d1 * d2,
        a1 * e2 + c1 * f2 + e1, b1 * e2 + d1 * f2 + f1,
    )


def mat_translate(tx, ty):
    return (1.0, 0.0, 0.0, 1.0, tx, ty)


def mat_scale(sx, sy):
    return (sx, 0.0, 0.0, sy, 0.0, 0.0)


def mat_rotate(deg, cx=0.0, cy=0.0):
    a = math.radians(deg)
    r = (math.cos(a), math.sin(a), -math.sin(a), math.cos(a), 0.0, 0.0)
    if cx or cy:
        r = mat_mul(mat_mul(mat_translate(cx, cy), r), mat_translate(-cx, -cy))
    return r


def parse_transform(text):
    m = IDENT
    for kind, args in TRANSFORM_RE.findall(text or ""):
        v = [float(x) for x in re.split(r"[,\s]+", args.strip()) if x]
        if kind == "matrix":
            t = tuple(v)
        elif kind == "translate":
            t = mat_translate(v[0], v[1] if len(v) > 1 else 0.0)
        elif kind == "scale":
            t = mat_scale(v[0], v[1] if len(v) > 1 else v[0])
        else:
            t = mat_rotate(v[0], v[1] if len(v) > 2 else 0.0, v[2] if len(v) > 2 else 0.0)
        m = mat_mul(m, t)
    return m


def is_identity(m):
    return all(abs(a - b) < 1e-9 for a, b in zip(m, IDENT))


def decompose(m):
    """(rotation, scaleX, scaleY, translationX, translationY) of a Compose vector group, or None when skewed."""
    a, b, c, d, e, f = m
    if math.hypot(a, b) < 1e-12:
        return None
    theta = math.atan2(b, a)
    sx = math.hypot(a, b)
    sy = d * math.cos(theta) - c * math.sin(theta)
    if abs(c + sy * math.sin(theta)) > 1e-4 or abs(d - sy * math.cos(theta)) > 1e-4:
        return None
    return (math.degrees(theta), sx, sy, e, f)


KAPPA = 0.5522847498


def rounded_rect_curves(x, y, w, h, rx, ry):
    kx, ky = rx * KAPPA, ry * KAPPA
    return [
        ((x, y + ry), (x, y + ry - ky), (x + rx - kx, y), (x + rx, y)),
        ((x + w - rx, y), (x + w - rx + kx, y), (x + w, y + ry - ky), (x + w, y + ry)),
        ((x + w, y + h - ry), (x + w, y + h - ry + ky), (x + w - rx + kx, y + h), (x + w - rx, y + h)),
        ((x + rx, y + h), (x + rx - kx, y + h), (x, y + h - ry + ky), (x, y + h - ry)),
    ]


def curves_to_path(curves, m):
    a, b, c, d, e, f = m

    def pt(p):
        return num(a * p[0] + c * p[1] + e) + "," + num(b * p[0] + d * p[1] + f)

    out = ["M" + pt(curves[0][0])]
    for _, c1, c2, end in curves:
        out.append("C" + pt(c1) + " " + pt(c2) + " " + pt(end))
    out.append("Z")
    return "".join(out)


# ---- Kotlin output -------------------------------------------------------------

def num(v, digits=5):
    s = f"{float(v):.{digits}g}"
    return "0" if s in ("-0", "-0.0") else s


def kstr(text):
    return json.dumps(text)


class Lines:
    """Kotlin lines, with nested groups."""

    def __init__(self, lines=None):
        self.lines = [] if lines is None else lines

    def add(self, indent, text):
        self.lines.append(" " * indent + text)

    def group(self, matrix, icon, indent, inner):
        if is_identity(matrix):
            self.lines.extend(inner)
            return
        parts = decompose(matrix)
        if parts is None:
            raise ValueError(f"{icon}: a transform that is not a rotation, scale and translation: {matrix}")
        rotate, sx, sy, tx, ty = parts
        args = []
        if abs(rotate) > 1e-6:
            args.append(f"rotate = {num(rotate)}f")
        if abs(sx - 1) > 1e-6:
            args.append(f"scaleX = {num(sx)}f")
        if abs(sy - 1) > 1e-6:
            args.append(f"scaleY = {num(sy)}f")
        if abs(tx) > 1e-6:
            args.append(f"translationX = {num(tx)}f")
        if abs(ty) > 1e-6:
            args.append(f"translationY = {num(ty)}f")
        self.add(indent, f"group({', '.join(args)}) {{")
        self.lines.extend(inner)
        self.add(indent, "}")


def shape_path(tag, attrs):
    if tag == "path":
        return attrs["d"]
    if tag == "circle":
        return circle_path(float(attrs["cx"]), float(attrs["cy"]), float(attrs["r"]))
    if tag == "ellipse":
        return ellipse_path(float(attrs["cx"]), float(attrs["cy"]), float(attrs["rx"]), float(attrs["ry"]))
    if tag == "rect":
        rx = float(attrs.get("rx", attrs.get("ry", 0)))
        ry = float(attrs.get("ry", attrs.get("rx", 0)))
        return rect_path(float(attrs.get("x", 0)), float(attrs.get("y", 0)), float(attrs["width"]), float(attrs["height"]), rx, ry)
    raise ValueError(f"unknown shape <{tag}>")


def element_lines(element, inherited, icon, out, indent, web_stroke):
    """Kotlin lines of one element and its children, with inherited style."""
    tag = element.tag.split("}")[-1]
    if tag in ("defs", "mask", "clipPath", "filter", "metadata", "title"):
        return
    attrs = dict(element.attrib)
    style = dict(inherited)
    style.update({k: v for k, v in attrs.items() if k in ("stroke", "fill", "stroke-opacity", "fill-opacity", "fill-rule", "stroke-width")})
    # Unlike the others, the opacity of a group and of what is in it add up
    style["opacity"] = float(inherited.get("opacity", 1)) * float(attrs.get("opacity", 1))
    pad = " " * indent
    if tag in ("path", "circle", "ellipse", "rect"):
        d = shape_path(tag, attrs)
        opacity = style["opacity"]
        transform = parse_transform(attrs.get("transform"))
        if web_stroke:
            # Icon.svelte: fill none, stroke currentColor, width 1.7, round cap and join
            calls = [f"stroke({kstr(d)})"]
        else:
            stroke = style.get("stroke")
            fill = style.get("fill", "currentColor")
            calls = []
            if fill != "none":
                alpha = opacity * float(style.get("fill-opacity", 1))
                rule = ", evenOdd = true" if style.get("fill-rule") == "evenodd" else ""
                calls.append(f"fill({kstr(d)}, {num(alpha)}f{rule})" if alpha != 1 else f"fill({kstr(d)}{rule})")
            if stroke is not None and stroke != "none":
                alpha = opacity * float(style.get("stroke-opacity", 1))
                width = float(style.get("stroke-width", 1))
                args = [kstr(d)] + [f"{num(width)}f"] + ([f"alpha = {num(alpha)}f"] if alpha != 1 else [])
                calls.append(f"stroke({', '.join(args)})")
        wrapped = [(" " * indent + "  " + c) for c in calls] if not is_identity(transform) else [pad + c for c in calls]
        out.group(transform, icon, indent, wrapped)
        return
    if tag == "g":
        inner = Lines()
        for child in element:
            element_lines(child, style, icon, inner, indent + 2, web_stroke)
        out.group(parse_transform(attrs.get("transform")), icon, indent, inner.lines)
        return
    raise ValueError(f"{icon}: unknown element <{tag}>")


def markup_lines(markup, icon, web_stroke=False, box=None):
    root = ET.fromstring(f'<svg xmlns="http://www.w3.org/2000/svg">{markup}</svg>')
    out = Lines([])
    for child in root:
        element_lines(child, {}, icon, out, 0, web_stroke)
    return out.lines


def color_icon_lines(markup, icon):
    """The colour icons: fills, and the skewed rounded rectangle of the fill icon."""
    root = ET.fromstring(f'<svg xmlns="http://www.w3.org/2000/svg">{markup}</svg>')
    out = Lines([])
    for child in root:
        tag = child.tag.split("}")[-1]
        attrs = dict(child.attrib)
        if tag == "rect" and "transform" in attrs:
            m = parse_transform(attrs["transform"])
            x, y = float(attrs.get("x", 0)), float(attrs.get("y", 0))
            w, h = float(attrs["width"]), float(attrs["height"])
            r = float(attrs.get("ry", attrs.get("rx", 0)))
            d = curves_to_path(rounded_rect_curves(x, y, w, h, r, r), m)
            alpha = float(attrs.get("opacity", 1))
            out.add(0, f"fill({kstr(d)}, {num(alpha)}f)" if alpha != 1 else f"fill({kstr(d)})")
            continue
        element_lines(child, {}, icon, out, 0, False)
    return out.lines


def icon_block(out, name, width, height, entries):
    out.add(1, f"{kstr(name)} -> rnoteVector({kstr(name)}, {num(width)}f, {num(height)}f) {{")
    for e in entries:
        out.add(2, e)
    out.add(1, "}")


def main():
    web = read_web_icons()
    pen = read_pen_icons()
    desktop = read_desktop_icons()
    color = read_color_icons()
    out = Lines()
    out.add(0, "// Generated by tools/icons/make-android-icons.py from the icon data of the web app. Do not edit.")
    out.add(0, "")
    out.add(0, "package com.rnote.android.ui.icons")
    out.add(0, "")
    out.add(0, "import androidx.compose.ui.graphics.vector.ImageVector")
    out.add(0, "")
    out.add(0, "internal fun buildRnoteIcon(name: String): ImageVector? = when (name) {")
    # The same name can be in several sets. Icon.svelte takes desktop first, then pen, then web.
    pen = {k: v for k, v in pen.items() if k not in desktop}
    web = {k: v for k, v in web.items() if k not in desktop and k not in pen}
    names = []
    for name in sorted(web):
        icon_block(out, name, 24, 24, markup_lines(web[name], name, web_stroke=True))
        names.append(name)
    for name in sorted(pen):
        icon_block(out, name, 16, 16, [f"fill({kstr(d)})" for d in pen[name]])
        names.append(name)
    for name in sorted(desktop):
        box, markup = desktop[name]
        x, y, w, h = (float(v) for v in box.split())
        if x or y:
            markup = f'<g transform="translate({-x} {-y})">{markup}</g>'
        icon_block(out, name, w, h, markup_lines(markup, name))
        names.append(name)
    for name in sorted(color):
        icon_block(out, name, 16, 16, color_icon_lines(color[name], name))
        names.append(name)
    out.add(1, "else -> null")
    out.add(0, "}")
    out.add(0, "")
    out.add(0, "internal val RNOTE_ICON_NAMES: Set<String> = setOf(")
    row = []
    for name in sorted(names):
        row.append(kstr(name))
        if len(row) == 6:
            out.add(1, ", ".join(row) + ",")
            row = []
    if row:
        out.add(1, ", ".join(row) + ",")
    out.add(0, ")")
    out.add(0, "")
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text("\n".join(out.lines))
    print(f"{len(names)} icons ({len(web)} web, {len(pen)} pen, {len(desktop)} desktop, {len(color)} colour), {OUT.stat().st_size} bytes")


if __name__ == "__main__":
    main()
