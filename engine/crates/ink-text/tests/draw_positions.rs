//! The drawn glyph paths must sit where the layout queries say the text is.

use ink_compose::scene::{DrawCmd, Scene};
use ink_text::*;
use kurbo::Shape;

fn db() -> FontDb {
    let mut db = FontDb::new();
    for name in ["Virgil.ttf", "SourceSerif4-Regular.ttf", "SourceCodePro-Regular.ttf"] {
        let path = format!("{}/fonts/{name}", env!("CARGO_MANIFEST_DIR"));
        db.add_font(std::fs::read(&path).expect("font file"));
    }
    db.apply_default_generics();
    db
}

fn bbox(scene: &Scene) -> (f64, f64, f64, f64) {
    let mut b = (f64::INFINITY, f64::INFINITY, f64::NEG_INFINITY, f64::NEG_INFINITY);
    for cmd in scene.cmds() {
        if let DrawCmd::Fill { path, .. } = cmd {
            let r = path.bounding_box();
            b.0 = b.0.min(r.x0);
            b.1 = b.1.min(r.y0);
            b.2 = b.2.max(r.x1);
            b.3 = b.3.max(r.y1);
        }
    }
    b
}

#[test]
fn glyph_paths_are_at_layout_positions() {
    let mut db = db();
    let style = TextStyle { font_size: 40.0, ..Default::default() };
    let text = "Hxg";
    let l = layout(&mut db, text, &style, &[], None, TextAlign::Start);
    let line = &l.lines()[0];
    let mut scene = Scene::new();
    l.draw(&mut scene);
    let (x0, y0, x1, y1) = bbox(&scene);
    eprintln!("line={line:?} bbox=({x0:.2},{y0:.2},{x1:.2},{y1:.2})");
    // Ink is inside the line box vertically (may overhang a little at the top/bottom).
    assert!(y0 > line.y - line.height, "ink above line box: {y0} vs {}", line.y);
    assert!(y1 < line.y + 2.0 * line.height, "ink below line box: {y1}");
    // Left edge of 'H' near the line start.
    assert!(x0 > -1.0 && x0 < 3.0, "x0 {x0}");
    let (w, _) = l.size();
    assert!(x1 <= w + 1.0 && x1 > w * 0.7, "x1 {x1} vs width {w}");
    // Caret x at the end matches the width.
    let end = l.caret_at(text.len());
    eprintln!("end caret x={:.2} width={:.2}", end.x, w);
    assert!((end.x - w).abs() < 0.5, "end caret {:.2} vs width {:.2}", end.x, w);
    // First caret is at the line start (0 for Start alignment).
    let first = l.caret_at(0);
    assert!(first.x.abs() < 0.01, "first caret {:.2}", first.x);
}

#[test]
fn underline_and_strikethrough_are_drawn() {
    let mut db = db();
    let style = TextStyle { font_size: 30.0, ..Default::default() };
    let text = "Under and strike";
    let l = layout(
        &mut db,
        text,
        &style,
        &[
            RangedAttr { range: 0..5, attr: TextAttr::Underline(true) },
            RangedAttr { range: 10..16, attr: TextAttr::Strikethrough(true) },
        ],
        None,
        TextAlign::Start,
    );
    let mut plain = layout(&mut db, text, &style, &[], None, TextAlign::Start);
    let mut s1 = Scene::new();
    l.draw(&mut s1);
    let mut s2 = Scene::new();
    plain.draw(&mut s2);
    let plain_fills = s2.cmds().len();
    let extra = s1.cmds().len() - plain_fills;
    eprintln!("plain={plain_fills} decorated={} extra={extra}", s1.cmds().len());
    assert_eq!(extra, 2, "one rectangle per decoration run");
    // Each decoration is a rectangle: its path is axis-aligned with 4-5 segments.
    let rects: Vec<_> = s1
        .cmds()
        .iter()
        .filter_map(|c| match c {
            DrawCmd::Fill { path, .. } => {
                let r = path.bounding_box();
                if (r.width() - 0.0).abs() > 0.0 && r.height() > 1.0 && r.height() < 6.0 { Some((r.x0, r.y0, r.x1, r.y1)) } else { None }
            }
            _ => None,
        })
        .collect();
    eprintln!("rects={rects:?}");
    assert!(rects.len() >= 2, "expected two thin rectangles, got {rects:?}");
    let _ = &mut plain;
}

// ---------------------------------------------------------------------------------------------
// Drawing geometry with every bundled font loaded
// ---------------------------------------------------------------------------------------------

/// All bundled fonts, loaded together as the app does.
fn all_fonts_db() -> FontDb {
    let mut db = FontDb::new();
    let dir = format!("{}/fonts", env!("CARGO_MANIFEST_DIR"));
    for entry in std::fs::read_dir(&dir).expect("fonts dir") {
        let path = entry.unwrap().path();
        if path.extension().and_then(|e| e.to_str()) == Some("ttf") {
            db.add_font(std::fs::read(&path).unwrap());
        }
    }
    db.apply_default_generics();
    db
}

fn fill_bboxes(scene: &Scene) -> Vec<kurbo::Rect> {
    scene
        .cmds()
        .iter()
        .filter_map(|c| match c {
            DrawCmd::Fill { path, .. } => Some(path.bounding_box()),
            _ => None,
        })
        .collect()
}

#[test]
fn every_line_draws_inside_its_own_box() {
    let mut db = all_fonts_db();
    let cases: [(&str, &str, f64, Option<f64>); 5] = [
        ("serif", "The quick brown fox jumps over the lazy dog.\nSecond line here\nThird.", 28.0, Some(600.0)),
        ("serif", "Wrapped text across several lines and then\nan explicit newline and more wrapped text that goes on for a while to wrap again and again.", 28.0, Some(300.0)),
        ("Virgil 3 YOFF", "Line one\nLine two\nLine three\nLine four", 24.0, None),
        ("Grape Nuts", "one two three four five six seven eight nine ten eleven twelve thirteen fourteen\nfifteen sixteen\nseventeen", 20.0, Some(180.0)),
        ("Source Code Pro", "fn main() { let x = 1; }\n// comment line here\nprintln!(\"{x}\");", 16.0, Some(240.0)),
    ];
    for (family, text, size, max_width) in cases {
        let style = TextStyle { font_family: family.into(), font_size: size, font_weight: 500, ..Default::default() };
        let l = layout(&mut db, text, &style, &[], max_width, TextAlign::Start);
        assert!(l.lines().len() >= 3, "{family}: {} lines", l.lines().len());
        let mut scene = Scene::new();
        l.draw(&mut scene);
        let boxes = fill_bboxes(&scene);
        assert!(!boxes.is_empty());
        let mut per_line = vec![0usize; l.lines().len()];
        for r in &boxes {
            // Assign to the line whose vertical box contains the glyph's vertical centre (a
            // glyph box never straddles two lines).
            let cy = (r.y0 + r.y1) * 0.5;
            let li = l
                .lines()
                .iter()
                .position(|line| cy >= line.y && cy < line.y + line.height)
                .unwrap_or_else(|| panic!("{family}: glyph at y {cy:.1} belongs to no line: {:?}", l.lines()));
            per_line[li] += 1;
            let line = &l.lines()[li];
            assert!(
                r.y0 >= line.y - 0.5 && r.y1 <= line.y + line.height + 0.5,
                "{family} line {li}: glyph box y {:.1}..{:.1} outside line box {:.1}..{:.1}",
                r.y0,
                r.y1,
                line.y,
                line.y + line.height
            );
        }
        for (li, n) in per_line.iter().enumerate() {
            assert!(*n > 0, "{family}: line {li} has no glyphs");
            // Lines stack: each line's top equals the previous line's bottom.
            if li > 0 {
                let prev = &l.lines()[li - 1];
                assert!((l.lines()[li].y - (prev.y + prev.height)).abs() < 1e-4);
            }
        }
    }
}

#[test]
fn lines_draw_at_their_metric_positions() {
    // Regression for glyphs drawn at twice the line offset: line baselines are one line height
    // apart, not two.
    let mut db = all_fonts_db();
    let style = TextStyle { font_family: "serif".into(), font_size: 28.0, font_weight: 500, ..Default::default() };
    let text = "First line\nSecond line\nThird line";
    let l = layout(&mut db, text, &style, &[], Some(600.0), TextAlign::Start);
    assert_eq!(l.lines().len(), 3);
    let h = l.lines()[0].height;
    let mut scene = Scene::new();
    l.draw(&mut scene);
    let boxes = fill_bboxes(&scene);
    let line_of = |r: &kurbo::Rect| -> usize {
        let cy = (r.y0 + r.y1) * 0.5;
        l.lines().iter().position(|line| cy >= line.y && cy < line.y + line.height).unwrap()
    };
    let mut tops = [f64::INFINITY; 3];
    for r in &boxes {
        let li = line_of(r);
        tops[li] = tops[li].min(r.y0);
    }
    // The top of each line's ink is about baseline minus ascent, so one line height apart.
    for i in 1..3 {
        let d = tops[i] - tops[i - 1];
        assert!((d - h).abs() < 1.0, "line {i} ink is {d:.1} px below line {}; line height is {h:.1}", i - 1);
    }
}

#[test]
fn spaces_draw_nothing() {
    let mut db = all_fonts_db();
    for family in ["serif", "sans-serif", "monospace", "cursive", "Virgil 3 YOFF", "Noto Color Emoji"] {
        let style = TextStyle { font_family: family.into(), font_size: 28.0, font_weight: 500, ..Default::default() };
        for text in ["     ", " ", "   \n   \n  ", "a b c", "\t \t"] {
            let l = layout(&mut db, text, &style, &[], Some(200.0), TextAlign::Start);
            let mut scene = Scene::new();
            l.draw(&mut scene);
            let drawn = scene.cmds().len();
            let visible = text.chars().filter(|c| !c.is_whitespace()).count();
            if visible == 0 {
                assert_eq!(drawn, 0, "{family}: whitespace-only text {text:?} drew {drawn} commands");
            } else {
                // Only the visible characters draw (one fill per glyph).
                assert_eq!(drawn, visible, "{family}: {text:?} drew {drawn} commands for {visible} glyphs");
            }
        }
    }
}

#[test]
fn spaces_draw_nothing_when_decorated_but_no_boxes() {
    // Underline and strikethrough over spaces draw the decoration only.
    let mut db = all_fonts_db();
    let style = TextStyle { font_family: "serif".into(), font_size: 28.0, ..Default::default() };
    let text = "   ";
    let l = layout(&mut db, text, &style, &[RangedAttr { range: 0..3, attr: TextAttr::Underline(true) }], None, TextAlign::Start);
    let mut scene = Scene::new();
    l.draw(&mut scene);
    let boxes = fill_bboxes(&scene);
    assert_eq!(boxes.len(), 1, "one underline rectangle, no glyph boxes: {boxes:?}");
    let r = boxes[0];
    assert!(r.height() < 4.0, "underline is a thin bar: {r:?}");
}

#[test]
fn bold_without_a_bold_face_is_synthesised() {
    let mut db = all_fonts_db();
    // Source Serif 4 has Regular and Italic only: 700 must be synthesised.
    let reg = TextStyle { font_family: "Source Serif 4".into(), font_size: 40.0, font_weight: 400, ..Default::default() };
    let bold = TextStyle { font_family: "Source Serif 4".into(), font_size: 40.0, font_weight: 700, ..Default::default() };
    let l_reg = layout(&mut db, "Hamburgefonts", &reg, &[], None, TextAlign::Start);
    let l_bold = layout(&mut db, "Hamburgefonts", &bold, &[], None, TextAlign::Start);
    let mut s_reg = Scene::new();
    let mut s_bold = Scene::new();
    l_reg.draw(&mut s_reg);
    l_bold.draw(&mut s_bold);
    let strokes = |s: &Scene| s.cmds().iter().filter(|c| matches!(c, DrawCmd::Stroke { .. })).count();
    assert_eq!(strokes(&s_reg), 0, "regular needs no synthetic stroke");
    assert!(strokes(&s_bold) > 0, "weight 700 without a bold face must be emboldened");
    // The bold ink is visibly thicker: the stroke widens the first glyph's ink box by its
    // half width on each side.
    let b_reg = fill_bboxes(&s_reg);
    let b_bold = fill_bboxes(&s_bold);
    let stroke_w = s_bold
        .cmds()
        .iter()
        .find_map(|c| match c {
            DrawCmd::Stroke { width, .. } => Some(*width),
            _ => None,
        })
        .unwrap();
    eprintln!("regular {:?} bold {:?} stroke width {stroke_w}", b_reg[0], b_bold[0]);
    assert!(stroke_w > 0.5, "the synthetic bold stroke has a visible width: {stroke_w}");
    assert!(
        b_bold[0].width() + stroke_w > b_reg[0].width() + 0.2,
        "bold ink {:?} + stroke {stroke_w} vs regular {:?}",
        b_bold[0],
        b_reg[0]
    );
    // A family that has a real bold face uses it instead of synthesising.
    let real_bold = TextStyle { font_family: "Source Code Pro".into(), font_size: 40.0, font_weight: 700, ..Default::default() };
    let l = layout(&mut db, "Hamburgefonts", &real_bold, &[], None, TextAlign::Start);
    let mut s = Scene::new();
    l.draw(&mut s);
    assert_eq!(strokes(&s), 0, "Source Code Pro Bold is a real face");
}

