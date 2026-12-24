#!/usr/bin/env python3
"""Build the small PDF fixtures for ink-pdf tests.

Every file is handcrafted (or derived from handcrafted ones) so that the
expected page sizes, pixels and errors are known. The total stays under 2 MB.
Regenerate with:

    python3 engine/crates/ink-pdf/tests/fixtures/make_fixtures.py
"""
import hashlib
import os
import struct
import zlib

HERE = os.path.dirname(os.path.abspath(__file__))

PASSWORD_PADDING = bytes([
    0x28, 0xBF, 0x4E, 0x5E, 0x4E, 0x75, 0x8A, 0x41, 0x64, 0x00, 0x4E, 0x56, 0xFF, 0xFA, 0x01, 0x08,
    0x2E, 0x2E, 0x00, 0xB6, 0xD0, 0x68, 0x3E, 0x80, 0x2F, 0x0C, 0xA9, 0xFE, 0x64, 0x53, 0x69, 0x7A,
])


def build_pdf(objects, root=1, trailer_extra=b"", encrypt=0, id_bytes=b"0123456789abcdef"):
    """Write a classic xref-table PDF from (number, body) pairs."""
    objects = sorted(objects)
    out = bytearray(b"%PDF-1.4\n%\xe2\xe3\xcf\xd3\n")
    offsets = {}
    for num, body in objects:
        offsets[num] = len(out)
        out += b"%d 0 obj\n" % num + body + b"\nendobj\n"
    size = max(n for n, _ in objects) + 1
    xref_at = len(out)
    out += b"xref\n0 %d\n" % size
    out += b"0000000000 65535 f \n"
    for num in range(1, size):
        if num in offsets:
            out += b"%010d 00000 n \n" % offsets[num]
        else:
            out += b"0000000000 65535 f \n"
    trailer = b"<< /Size %d /Root %d 0 R" % (size, root)
    if encrypt:
        trailer += b" /Encrypt %d 0 R" % encrypt
    trailer += b" /ID [<%s> <%s>]" % (id_bytes.hex().encode(), id_bytes.hex().encode())
    trailer += trailer_extra + b" >>"
    out += b"trailer\n" + trailer + b"\nstartxref\n%d\n%%%%EOF\n" % xref_at
    return bytes(out)


def stream(dict_extra=b"", data=b""):
    return b"<< " + dict_extra + b" /Length %d >>\nstream\n" % len(data) + data + b"\nendstream"


def flate(data):
    return zlib.compress(data, 9)


def make_pages(pages, media=b"[0 0 200 100]", extra_pages=b"", first=4, page_num_start=100):
    """pages: list of dicts with keys: content (bytes|None), resources (bytes), dict_extra (bytes).
    Returns (objects, page_nums)."""
    n_pages = len(pages)
    catalog_num, pages_num = 1, 2
    objs = [(catalog_num, b"<< /Type /Catalog /Pages 2 0 R >>")]
    kids = []
    page_nums = []
    next_free = page_num_start
    content_objs = []
    for i, p in enumerate(pages):
        page_num = page_num_start + i * 2
        page_nums.append(page_num)
        kids.append(b"%d 0 R" % page_num)
        d = b"<< /Type /Page /Parent 2 0 R /MediaBox " + media + b" "
        if p.get("crop"):
            d += b"/CropBox " + p["crop"] + b" "
        if p.get("rotate") is not None:
            d += b"/Rotate %d " % p["rotate"]
        if p.get("resources"):
            d += b"/Resources " + p["resources"] + b" "
        if p.get("content") is not None:
            cnum = page_num + 1
            d += b"/Contents %d 0 R " % cnum
            content_objs.append((cnum, stream(p.get("content_dict", b""), p["content"])))
        d += p.get("dict_extra", b"") + b">>"
        objs.append((page_num, d))
    objs.append((pages_num, b"<< /Type /Pages /Kids [" + b" ".join(kids) + b"] /Count %d " % n_pages + extra_pages + b">>"))
    objs += content_objs
    return objs, page_nums


def helvetica(first=10):
    return [(first, b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>")]


# ------------------------------------------------------------------ fixtures

def write(name, data):
    path = os.path.join(HERE, name)
    with open(path, "wb") as f:
        f.write(data)
    return path


def text_pdf():
    content = b"BT /F1 24 Tf 20 40 Td (Hello ink-pdf) Tj ET"
    objs, _ = make_pages([{"content": content, "resources": b"<< /Font << /F1 10 0 R >> >>"}])
    objs += helvetica()
    return build_pdf(objs)


def image_pdf():
    """A page with a red square image over a blue rectangle and a translucent green band."""
    # 4x4 RGB image: left half red, right half yellow
    img = bytearray()
    for y in range(4):
        for x in range(4):
            if x < 2:
                img += bytes([255, 0, 0])
            else:
                img += bytes([255, 255, 0])
    content = (
        b"1 0 0 rg 10 10 120 60 re f "
        b"0 0 1 rg 10 10 40 60 re f "
        b"q /GS1 gs 0 1 0 RG 4 w 20 80 m 180 80 l S Q "
        b"q 100 0 0 100 90 0 cm /Im1 Do Q "
    )
    resources = (b"<< /XObject << /Im1 20 0 R >> /ExtGState << /GS1 21 0 R >> >>")
    objs, _ = make_pages([{"content": content, "resources": resources}])
    objs.append((20, stream(b"/Type /XObject /Subtype /Image /Width 4 /Height 4 /ColorSpace /DeviceRGB /BitsPerComponent 8", bytes(img))))
    objs.append((21, b"<< /Type /ExtGState /ca 0.5 /CA 0.5 >>"))
    return build_pdf(objs)


def rotated_pdf():
    """Three 200x100 pages rotated 0, 90, 270 degrees."""
    content = b"0 0 1 rg 0 0 200 20 re f"
    pages = [{"content": content, "rotate": 0, "resource": None}, {"content": content, "rotate": 90}, {"content": content, "rotate": 270}]
    objs, _ = make_pages(pages)
    return build_pdf(objs)


def cropped_pdf():
    """200x100 media box with a crop box [50 20 150 80]: 100x60 visible, plus a page with no crop."""
    content = b"1 0 0 rg 0 0 200 100 re f"
    objs, _ = make_pages([
        {"content": content, "crop": b"[50 20 150 80]"},
        {"content": content},
    ])
    return build_pdf(objs)


def many_pages_pdf(n=60):
    """60 pages, each 200x100, with a distinct colored bar per page."""
    pages = []
    for i in range(n):
        c = b"%.2f 0.5 0.5 rg 0 0 200 10 re f" % (i / n)
        pages.append({"content": c})
    objs, _ = make_pages(pages)
    return build_pdf(objs)


def rc4(key, data):
    S = list(range(256))
    j = 0
    for i in range(256):
        j = (j + S[i] + key[i % len(key)]) & 0xFF
        S[i], S[j] = S[j], S[i]
    out = bytearray()
    i = j = 0
    for b in data:
        i = (i + 1) & 0xFF
        j = (j + S[i]) & 0xFF
        S[i], S[j] = S[j], S[i]
        out.append(b ^ S[(S[i] + S[j]) & 0xFF])
    return bytes(out)


def md5(data):
    return hashlib.md5(data).digest()


def encrypted_pdf(user_password=b"rnote", owner_password=b"owner", permissions=-4):
    """RC4 128-bit (V=2, R=3) encrypted single page; user password rnote."""
    id_bytes = b"0123456789abcdef"
    length_bytes = 16
    p_u32 = permissions & 0xFFFFFFFF
    # owner key (Algorithm 3), then the user key (Algorithm 2), as hayro derives.
    def key_from(password):
        padded = (password + PASSWORD_PADDING)[:32]
        h = md5(padded)
        if len(owner_password) < 32:
            pass
        return h
    # Compute O with the owner password per Algorithm 3.3 (rev 3):
    op = (owner_password + PASSWORD_PADDING)[:32]
    okey = md5(op)
    for _ in range(50):
        okey = md5(okey[:length_bytes])
    okey = okey[:length_bytes]
    up = (user_password + PASSWORD_PADDING)[:32]
    o = rc4(okey, up)
    for i in range(1, 20):
        k = bytes(b ^ i for b in okey)
        o = rc4(k, o)
    # File key from the user password (Algorithm 2, rev 3):
    h = md5(up + o + struct.pack("<I", p_u32) + id_bytes)
    for _ in range(50):
        h = md5(h[:length_bytes])
    file_key = h[:length_bytes]
    # U (Algorithm 5, rev 3):
    u = md5(PASSWORD_PADDING + id_bytes)
    u = rc4(file_key, u)
    for i in range(1, 20):
        k = bytes(b ^ i for b in file_key)
        u = rc4(k, u)
    u = u + b"\x00" * 16
    # Encrypt the content stream (Algorithm 1 with object number 101, generation 0):
    content = b"BT /F1 24 Tf 20 40 Td (Secret ink-pdf) Tj ET"
    # Low 3 bytes of the object number, then 2 bytes of the generation number, little-endian.
    obj_key = md5(file_key + bytes([101 & 0xFF, (101 >> 8) & 0xFF, (101 >> 16) & 0xFF]) + bytes([0, 0]))[:min(length_bytes + 5, 16)]
    enc = rc4(obj_key, content)
    objs, _ = make_pages([{"content": enc, "resources": b"<< /Font << /F1 10 0 R >> >>"}])
    objs += helvetica()
    # page_num_start 100 -> page object 100, content object 101.
    enc_dict = (b"<< /Filter /Standard /V 2 /R 3 /Length 128 /P %d" % permissions)
    enc_dict += b" /O <%s> /U <%s> >>" % (o.hex().encode(), u.hex().encode())
    enc_num = 30
    objs.append((enc_num, enc_dict))
    return build_pdf(objs, encrypt=enc_num, id_bytes=id_bytes)


def main():
    files = {
        "text.pdf": text_pdf(),
        "image.pdf": image_pdf(),
        "rotated.pdf": rotated_pdf(),
        "cropped.pdf": cropped_pdf(),
        "many_pages.pdf": many_pages_pdf(60),
        "encrypted.pdf": encrypted_pdf(),
    }
    full = files["text.pdf"]
    files["truncated.pdf"] = full[: len(full) // 2]
    # Random-looking bytes that are not a PDF (fixed, so the test is reproducible).
    rng = bytearray()
    x = 0x12345678
    for _ in range(512):
        x = (1103515245 * x + 12345) & 0x7FFFFFFF
        rng.append((x >> 16) & 0xFF)
    files["random_bytes.pdf"] = bytes(rng)
    # A PDF that starts like one but has a damaged xref/trailer.
    files["damaged.pdf"] = b"%PDF-1.4\n1 0 obj\n<< /Type /Catalog >>\nendobj\ngarbage\n"
    total = 0
    for name, data in sorted(files.items()):
        write(name, data)
        total += len(data)
        print("%-18s %7d bytes" % (name, len(data)))
    print("total %d bytes" % total)


if __name__ == "__main__":
    main()
