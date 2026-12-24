//! pdf-svg2pdf: build a two-page PDF with pdf-writer 0.12 + svg2pdf 0.13, by hand:
//!   page 1: filled Bezier path, translucent strokes via an ExtGState, a transformed
//!           bitmap with alpha (RGB image + SMask), subset text (Type0/CIDFontType2,
//!           subsetter + ttf-parser done by hand), and an embedded SVG via svg2pdf's
//!           Form XObject chunk.
//!   page 2: translucent stroked cubic curves, text, and the svg2pdf chunk again.
//!
//! Usage (cwd /repo/engine/spikes/pdf): pdf-svg2pdf <out.pdf> [fonts_dir]

use anyhow::Result;
use pdf_writer::types::{CidFontType, FontFlags, SystemInfo};
use pdf_writer::{Content, Filter, Finish, Name, Pdf, Rect, Ref};
use std::collections::HashMap;

fn main() -> Result<()> {
    let args: Vec<String> = std::env::args().collect();
    let out = args.get(1).cloned().unwrap_or_else(|| "out/svg2pdf.pdf".to_string());
    let fonts_dir = args.get(2).cloned().unwrap_or_else(|| "/repo/engine/spikes/text/fonts".to_string());
    let font_data = std::fs::read(format!("{fonts_dir}/Virgil.ttf"))?;
    let svg_data = std::fs::read("/repo/engine/spikes/svg/inputs/text_grad_clip.svg")?;

    let t0 = std::time::Instant::now();
    let text = "pdf-writer + svg2pdf subset text: Hello, Rnote Web v2";
    let face = ttf_parser::Face::parse(&font_data, 0)?;
    let upem = face.units_per_em() as f32;

    // Glyph mapping and subset.
    let mut gids: Vec<u16> = Vec::new();
    let mut char_for_gid: HashMap<u16, char> = HashMap::new();
    let mut old_for_new: Vec<u16> = Vec::new(); // new gid -> old gid
    let mut remapper = subsetter::GlyphRemapper::new();
    let mut new_gid_for_char: Vec<(char, u16)> = Vec::new();
    for ch in text.chars() {
        let Some(old) = face.glyph_index(ch) else { continue };
        let new = remapper.remap(old.0);
        new_gid_for_char.push((ch, new));
        char_for_gid.entry(new).or_insert(ch);
        gids.push(old.0);
    }
    let subset_font = subsetter::subset(&font_data, 0, &remapper)?;
    // The remapped gids in ascending new-gid order, to get widths of new gids.
    old_for_new.extend(remapper.remapped_gids());
    // For each new gid, width from the original face advance (units per em).
    let mut width_for_new: Vec<f32> = vec![0.0; old_for_new.len()];
    for (new, old) in old_for_new.iter().enumerate() {
        let w = face.glyph_hor_advance(ttf_parser::GlyphId(*old)).unwrap_or(0) as f32 / upem * 1000.0;
        width_for_new[new] = w.round();
    }

    // svg2pdf: parse SVG (usvg 0.45 inside svg2pdf) and make a chunk.
    let mut uopt = svg2pdf::usvg::Options::default();
    let mut db = svg2pdf::usvg::fontdb::Database::new();
    db.load_font_data(font_data.clone());
    db.load_font_data(std::fs::read(format!("{fonts_dir}/OpenDyslexic-Regular.ttf"))?);
    db.set_serif_family("Virgil 3 YOFF");
    db.set_sans_serif_family("OpenDyslexic");
    *uopt.fontdb_mut() = db;
    let tree = svg2pdf::usvg::Tree::from_data(&svg_data, &uopt)?;
    let (svg_chunk, svg_ref) = svg2pdf::to_chunk(&tree, svg2pdf::ConversionOptions::default())
        .map_err(|e| anyhow::anyhow!("svg2pdf to_chunk: {e:?}"))?;

    let mut pdf = Pdf::new();
    // Allocate references.
    let mut alloc = Alloc { next: 1 };
    let catalog_id = alloc.bump();
    let page_tree_id = alloc.bump();
    let page1_id = alloc.bump();
    let page2_id = alloc.bump();
    let content1_id = alloc.bump();
    let content2_id = alloc.bump();
    let gs_id = alloc.bump();
    // Renumber the svg chunk into our id space.
    let mut map: HashMap<Ref, Ref> = HashMap::new();
    let svg_chunk = svg_chunk.renumber(|old| *map.entry(old).or_insert_with(|| alloc.bump()));
    let svg_id = *map.get(&svg_ref).unwrap();
    let svg_name = Name(b"Svg1");

    // Font objects.
    let font_id = alloc.bump();
    let cid_id = alloc.bump();
    let desc_id = alloc.bump();
    let font_file_id = alloc.bump();
    let to_unicode_id = alloc.bump();
    // Image with alpha: RGB image + SMask.
    let (iw, ih) = (64u32, 64u32);
    let mut rgb = Vec::new();
    let mut alpha = Vec::new();
    for y in 0..ih {
        for x in 0..iw {
            let dx = x as f32 - 31.5;
            let dy = y as f32 - 31.5;
            let r = (dx * dx + dy * dy).sqrt() / 32.0;
            let a = (1.0 - r).clamp(0.0, 1.0);
            rgb.extend_from_slice(&[
                (60.0 + 150.0 * (x as f32 / 64.0)) as u8,
                (180.0 * (y as f32 / 64.0)) as u8,
                90,
            ]);
            alpha.push((a * 255.0) as u8);
        }
    }
    let (rgb_z, alpha_z) = (deflate(&rgb)?, deflate(&alpha)?);
    let img_id = alloc.bump();
    let smask_id = alloc.bump();
    let img_name = Name(b"Img1");

    // Catalog & page tree.
    pdf.catalog(catalog_id).pages(page_tree_id);
    pdf.pages(page_tree_id).kids([page1_id, page2_id]).count(2);
    let page_rect = Rect::new(0.0, 0.0, 600.0, 800.0);

    // ---------------- page 1 content ----------------
    let mut c1 = Content::new();
    // Filled Bezier path.
    c1.set_fill_rgb(0.85, 0.2, 0.2);
    c1.move_to(50.0, 740.0); // PDF coordinates: origin bottom-left
    c1.cubic_to(120.0, 800.0, 220.0, 760.0, 200.0, 680.0);
    c1.cubic_to(190.0, 620.0, 80.0, 610.0, 40.0, 670.0);
    c1.close_path();
    c1.fill_nonzero();
    // Translucent strokes.
    c1.set_parameters(Name(b"GS1"));
    c1.set_stroke_rgb(0.08, 0.08, 0.08);
    c1.set_line_width(14.0);
    c1.move_to(40.0, 560.0);
    c1.cubic_to(120.0, 600.0, 180.0, 500.0, 280.0, 560.0);
    c1.cubic_to(300.0, 590.0, 350.0, 580.0, 380.0, 550.0);
    c1.stroke();
    // Transformed bitmap with alpha.
    c1.save_state();
    c1.transform([114.5, -51.2, 51.2, 114.5, 330.0, 340.0]); // rotate 24 deg, scale 2.5
    c1.x_object(img_name);
    c1.restore_state();
    // Subset text.
    let mut hex = String::with_capacity(text.chars().count() * 4);
    for (_, gid) in &new_gid_for_char {
        hex.push_str(&format!("{gid:04X}"));
    }
    c1.set_fill_rgb(0.04, 0.04, 0.04);
    c1.begin_text()
        .set_font(Name(b"F0"), 24.0)
        .set_text_matrix([1.0, 0.0, 0.0, 1.0, 40.0, 360.0])
        .show(pdf_writer::Str(hex.as_bytes()))
        .end_text();
    // SVG chunk (scaled 0.5, placed at 300, 20).
    c1.save_state();
    c1.transform([0.5, 0.0, 0.0, 0.5, 300.0, 20.0]);
    c1.x_object(svg_name);
    c1.restore_state();
    let content1 = c1.finish();

    // ---------------- page 2 content ----------------
    let mut c2 = Content::new();
    c2.set_parameters(Name(b"GS1"));
    c2.set_stroke_rgb(0.8, 0.0, 0.5);
    c2.set_line_width(6.0);
    for i in 0..8 {
        let y = 720.0 - i as f32 * 60.0;
        c2.move_to(40.0, y);
        c2.cubic_to(160.0, y + 80.0, 300.0, y - 80.0, 560.0, y);
        c2.stroke();
    }
    c2.set_fill_rgb(0.0, 0.45, 0.35);
    c2.begin_text()
        .set_font(Name(b"F0"), 24.0)
        .set_text_matrix([1.0, 0.0, 0.0, 1.0, 40.0, 60.0])
        .show(pdf_writer::Str(hex.as_bytes()))
        .end_text();
    let content2 = c2.finish();

    // ExtGState for 50 % strokes and fills.
    {
        let mut gs = pdf.ext_graphics(gs_id);
        gs.stroking_alpha(0.5).non_stroking_alpha(0.5);
        gs.finish();
    }
    pdf.stream(content1_id, &content1).finish();
    pdf.stream(content2_id, &content2).finish();

    // Pages and resources.
    let mut p = pdf.page(page1_id);
    p.media_box(page_rect).parent(page_tree_id).contents(content1_id);
    {
        let mut r = p.resources();
        r.ext_g_states().pair(Name(b"GS1"), gs_id);
        r.fonts().pair(Name(b"F0"), font_id);
        r.x_objects().pair(img_name, img_id).pair(svg_name, svg_id);
        r.finish();
    }
    p.finish();
    let mut p = pdf.page(page2_id);
    p.media_box(page_rect).parent(page_tree_id).contents(content2_id);
    {
        let mut r = p.resources();
        r.ext_g_states().pair(Name(b"GS1"), gs_id);
        r.fonts().pair(Name(b"F0"), font_id);
        r.finish();
    }
    p.finish();

    // Images.
    {
        let mut img = pdf.image_xobject(img_id, &rgb_z);
        img.filter(Filter::FlateDecode);
        img.width(iw as i32).height(ih as i32);
        img.color_space().device_rgb();
        img.bits_per_component(8);
        img.s_mask(smask_id);
        img.interpolate(false);
        img.finish();
        let mut sm = pdf.image_xobject(smask_id, &alpha_z);
        sm.filter(Filter::FlateDecode);
        sm.width(iw as i32).height(ih as i32);
        sm.color_space().device_gray();
        sm.bits_per_component(8);
        sm.interpolate(false);
        sm.finish();
    }

    // Font: Type0 + CIDFontType2 + descriptor + font file + ToUnicode + widths.
    // ttf-parser face metrics for the descriptor.
    let bbox = face.global_bounding_box();
    let bbox = Rect::new(
        bbox.x_min as f32 / upem * 1000.0,
        bbox.y_min as f32 / upem * 1000.0,
        bbox.x_max as f32 / upem * 1000.0,
        bbox.y_max as f32 / upem * 1000.0,
    );
    {
        let mut f = pdf.type0_font(font_id);
        f.base_font(Name(b"VirgilSubset"));
        f.encoding_predefined(Name(b"Identity-H"));
        f.descendant_font(cid_id);
        f.to_unicode(to_unicode_id);
        f.finish();
    }
    {
        let mut cid = pdf.cid_font(cid_id);
        cid.subtype(CidFontType::Type0); // Virgil.ttf is OpenType/CFF, so CIDFontType0 + FontFile3
        cid.base_font(Name(b"VirgilSubset"));
        cid.system_info(SystemInfo {
            registry: pdf_writer::Str(b"Adobe"),
            ordering: pdf_writer::Str(b"Identity"),
            supplement: 0,
        });
        cid.font_descriptor(desc_id);
        cid.default_width(1000.0);
        cid.widths().consecutive(0, width_for_new.iter().copied());
        cid.cid_to_gid_map_predefined(Name(b"Identity"));
        cid.finish();
    }
    {
        let mut fd = pdf.font_descriptor(desc_id);
        fd.name(Name(b"VirgilSubset"));
        fd.flags(FontFlags::from_bits_truncate(0x4 | 0x40)); // symbolic + fixed pitch? keep symbolic
        fd.bbox(bbox);
        fd.italic_angle(0.0);
        fd.ascent(face.ascender() as f32 / upem * 1000.0);
        fd.descent(face.descender() as f32 / upem * 1000.0);
        fd.cap_height(face.capital_height().unwrap_or(face.ascender()) as f32 / upem * 1000.0);
        fd.stem_v(80.0);
        fd.font_file3(font_file_id);
        fd.finish();
    }
    {
        let mut ff = pdf.stream(font_file_id, &subset_font);
        ff.pair(Name(b"Subtype"), Name(b"OpenType"));
        ff.finish();
    }
    // ToUnicode CMap.
    let mut cmap = String::new();
    cmap.push_str("/CIDInit /ProcSet findresource begin\n12 dict begin\nbegincmap\n");
    cmap.push_str("/CIDSystemInfo << /Registry (Adobe) /Ordering (UCS) /Supplement 0 >> def\n");
    cmap.push_str("/CMapName /Adobe-Identity-UCS def\n/CMapType 2 def\n");
    cmap.push_str("1 begincodespacerange\n<0000> <FFFF>\nendcodespacerange\n");
    let mut entries: Vec<(u16, char)> = char_for_gid.iter().map(|(g, c)| (*g, *c)).collect();
    entries.sort();
    cmap.push_str(&format!("{} beginbfchar\n", entries.len()));
    for (g, ch) in &entries {
        let mut buf = [0u16; 2];
        let s = ch.encode_utf16(&mut buf);
        let hex: String = s.iter().map(|u| format!("{u:04X}")).collect();
        cmap.push_str(&format!("<{g:04X}> <{hex}>\n"));
    }
    cmap.push_str("endbfchar\nendcmap\nCMapName currentdict /CMap defineresource pop\nend\nend\n");
    pdf.stream(to_unicode_id, cmap.as_bytes()).finish();

    // Renumbered SVG chunk (its own resources & fonts).
    pdf.extend(&svg_chunk);
    let bytes = pdf.finish();
    std::fs::write(&out, &bytes)?;
    println!(
        "PDF {} bytes={} ms={:.1} subset_font_bytes={} svg_chunk_refs={}",
        out,
        bytes.len(),
        t0.elapsed().as_secs_f64() * 1000.0,
        subset_font.len(),
        map.len()
    );
    Ok(())
}

fn deflate(data: &[u8]) -> Result<Vec<u8>> {
    use flate2::write::ZlibEncoder;
    use flate2::Compression;
    use std::io::Write;
    let mut e = ZlibEncoder::new(Vec::new(), Compression::default());
    e.write_all(data)?;
    Ok(e.finish()?)
}

struct Alloc {
    next: u32,
}
impl Alloc {
    fn bump(&mut self) -> Ref {
        let r = Ref::new(self.next as i32);
        self.next += 1;
        r
    }
}
