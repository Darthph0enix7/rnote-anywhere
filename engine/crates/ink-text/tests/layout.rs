//! Behaviour tests for ink-text: layout of every kind of text, hit testing, selection, fonts.

use ink_text::*;

/// All bundled fonts.
fn db() -> FontDb {
    let mut db = FontDb::new();
    for name in [
        "Virgil.ttf",
        "GrapeNuts-Regular.ttf",
        "OpenDyslexic-Regular.ttf",
        "TT2020Base-Regular.ttf",
        "SourceSerif4-Regular.ttf",
        "SourceSerif4-It.ttf",
        "SourceSans3-Regular.ttf",
        "SourceSans3-Medium.ttf",
        "SourceSans3-Bold.ttf",
        "SourceCodePro-Regular.ttf",
        "SourceCodePro-Bold.ttf",
        "NotoEmoji-Regular.ttf",
    ] {
        let path = format!("{}/fonts/{name}", env!("CARGO_MANIFEST_DIR"));
        db.add_font(std::fs::read(&path).expect("font file"));
    }
    db.apply_default_generics();
    db
}

fn virgil(size: f64) -> TextStyle {
    TextStyle { font_family: "Virgil 3 YOFF".into(), font_size: size, font_weight: 400, ..Default::default() }
}

fn serif(size: f64) -> TextStyle {
    TextStyle { font_family: "Source Serif 4".into(), font_size: size, font_weight: 400, ..Default::default() }
}

fn mono(size: f64) -> TextStyle {
    TextStyle { font_family: "Source Code Pro".into(), font_size: size, font_weight: 400, ..Default::default() }
}

// ---------------------------------------------------------------------------------------------
// Fonts
// ---------------------------------------------------------------------------------------------

#[test]
fn font_database_lists_families() {
    let mut db = db();
    let names = db.family_names();
    for expect in ["Virgil 3 YOFF", "Grape Nuts", "OpenDyslexic", "TT2020Base", "Source Serif 4", "Source Sans 3", "Source Code Pro", "Noto Emoji"] {
        assert!(names.iter().any(|n| n == expect), "missing family {expect} in {names:?}");
    }
    assert!(db.has_family("Source Serif 4"));
    assert!(!db.has_family("This Font Does Not Exist"));
}

#[test]
fn font_database_starts_empty_without_panicking() {
    let mut db = FontDb::new();
    assert!(db.family_names().is_empty());
    db.apply_default_generics();
    let style = TextStyle { font_size: 20.0, ..Default::default() };
    let l = layout(&mut db, "no fonts at all", &style, &[], Some(100.0), TextAlign::Start);
    // Line height falls back to the size (0.8 above, 0.2 below).
    assert_eq!(l.lines().len(), 1);
    assert!((l.lines()[0].height - 20.0).abs() < 1e-6, "{:?}", l.lines()[0]);
    assert!((l.lines()[0].baseline - 16.0).abs() < 1e-6);
    assert_eq!(l.lines()[0].start, 0);
    assert_eq!(l.lines()[0].end, "no fonts at all".len());
    let mut scene = ink_compose::scene::Scene::new();
    l.draw(&mut scene); // no glyphs, no panic
    assert!(scene.is_empty());
    // Hit tests and selections work without glyphs.
    let bounds = l.grapheme_boundaries();
    assert_eq!(bounds.first(), Some(&0));
    assert_eq!(bounds.last(), Some(&"no fonts at all".len()));
    // With no glyphs every x is 0, so the hit test cannot tell the boundaries apart; it must
    // still return a boundary.
    for &b in &bounds {
        let c = l.caret_at(b);
        assert!(c.x.is_finite() && c.y.is_finite());
        let hit = l.hit_test(Point { x: c.x, y: c.baseline });
        assert!(bounds.contains(&hit), "hit {hit} is not a boundary");
    }
    // No glyphs means no boxes, so no selection rectangles either.
    assert!(l.selection_rects(0..4).is_empty());
}

#[test]
fn invalid_font_bytes_are_ignored() {
    let mut db = FontDb::new();
    let added = db.add_font(b"not a font file".to_vec());
    assert!(added.families.is_empty());
    assert!(db.add_font(vec![]).families.is_empty());
    assert!(db.family_names().is_empty());
}

#[test]
fn unknown_family_falls_back_without_failing() {
    let mut db = db();
    let style = TextStyle { font_family: "Comic Sans MS".into(), font_size: 24.0, ..Default::default() };
    let l = layout(&mut db, "fallback", &style, &[], None, TextAlign::Start);
    let (w, h) = l.size();
    assert!(w > 0.0 && h > 0.0);
    let mut scene = ink_compose::scene::Scene::new();
    l.draw(&mut scene);
    assert!(!scene.is_empty(), "fallback font draws glyphs");
}

#[test]
fn generics_match_their_named_families() {
    let mut db = db();
    // Setting the generic list to a single family makes the generic equal to that family.
    db.set_generic(Generic::Serif, &["Source Serif 4"]);
    db.set_generic(Generic::SansSerif, &["Source Sans 3"]);
    db.set_generic(Generic::Monospace, &["Source Code Pro"]);
    for (generic, named) in [
        ("serif", "Source Serif 4"),
        ("sans-serif", "Source Sans 3"),
        ("monospace", "Source Code Pro"),
    ] {
        let text = "The quick brown fox jumps over the lazy dog 0123";
        let sg = TextStyle { font_family: generic.into(), font_size: 20.0, ..Default::default() };
        let sn = TextStyle { font_family: named.into(), font_size: 20.0, ..Default::default() };
        let a = layout(&mut db, text, &sg, &[], None, TextAlign::Start);
        let b = layout(&mut db, text, &sn, &[], None, TextAlign::Start);
        assert_eq!(a.size(), b.size(), "{generic} vs {named}");
        assert_eq!(a.lines(), b.lines());
    }
}

#[test]
fn bundled_fallback_applies_when_generic_has_no_fonts() {
    let mut db = FontDb::new();
    db.add_font(std::fs::read(format!("{}/fonts/Virgil.ttf", env!("CARGO_MANIFEST_DIR"))).unwrap());
    db.apply_default_generics();
    let style = TextStyle { font_family: "monospace".into(), font_size: 20.0, ..Default::default() };
    let l = layout(&mut db, "Hello", &style, &[], None, TextAlign::Start);
    let mut scene = ink_compose::scene::Scene::new();
    l.draw(&mut scene);
    assert!(!scene.is_empty(), "monospace with only Virgil falls back to Virgil");
}

// ---------------------------------------------------------------------------------------------
// Sizes and line metrics
// ---------------------------------------------------------------------------------------------

#[test]
fn empty_text_has_one_line_of_the_font_height() {
    let mut db = db();
    for (style, height) in [(virgil(20.0), 26.0), (serif(18.0), 26.0), (mono(14.0), 18.0)] {
        let l = layout(&mut db, "", &style, &[], None, TextAlign::Start);
        assert_eq!(l.lines().len(), 1, "{style:?}");
        let line = &l.lines()[0];
        assert_eq!(line.start, 0);
        assert_eq!(line.end, 0);
        assert!((line.height - height).abs() < 1e-6, "{style:?}: {line:?}");
        assert!((l.size().1 - height).abs() < 1e-6);
        assert_eq!(l.size().0, 0.0);
    }
}

#[test]
fn explicit_newlines_split_lines_and_count_in_the_ranges() {
    let mut db = db();
    let text = "Line one\nLine two is longer\n\nLine four after blank";
    let l = layout(&mut db, text, &virgil(24.0), &[], None, TextAlign::Start);
    let lines = l.lines();
    assert_eq!(lines.len(), 4);
    assert_eq!(&text[lines[0].start..lines[0].end], "Line one\n");
    assert_eq!(&text[lines[1].start..lines[1].end], "Line two is longer\n");
    assert_eq!(&text[lines[2].start..lines[2].end], "\n");
    assert_eq!(&text[lines[3].start..lines[3].end], "Line four after blank");
    // Lines stack without gaps and total height is the sum.
    let mut y = 0.0;
    for line in lines {
        assert!((line.y - y).abs() < 1e-4, "{line:?} at y {y}");
        y += line.height;
    }
    assert!((l.size().1 - y).abs() < 1e-4);
}

#[test]
fn trailing_newline_gives_an_empty_last_line() {
    let mut db = db();
    let text = "first\nsecond\n";
    let l = layout(&mut db, text, &virgil(20.0), &[], None, TextAlign::Start);
    let lines = l.lines();
    assert_eq!(lines.len(), 3);
    assert_eq!(&text[lines[1].start..lines[1].end], "second\n");
    assert_eq!(lines[2].start, text.len());
    assert_eq!(lines[2].end, text.len());
    assert!(lines[2].height > 0.0);
    // Caret at the end of the text is on the last (empty) line.
    let end = l.caret_at(text.len());
    assert!(end.y >= lines[2].y - 1e-6, "{end:?} vs {:?}", lines[2]);
    assert_eq!(l.hit_test(Point { x: 1.0, y: lines[2].y + 5.0 }), text.len());
}

#[test]
fn trailing_spaces_stay_in_the_line_range_and_do_not_widen_the_line() {
    let mut db = db();
    let text = "one two three    four five   ";
    let l = layout(&mut db, text, &virgil(14.0), &[], Some(400.0), TextAlign::Start);
    assert_eq!(l.lines().len(), 1);
    let line = &l.lines()[0];
    assert_eq!(line.end, text.len());
    // The line's content width excludes the trailing spaces (Pango's logical width includes
    // them; ours is the advance without hanging whitespace).
    let trimmed = layout(&mut db, "one two three    four five", &virgil(14.0), &[], None, TextAlign::Start);
    assert!((line.width - trimmed.lines()[0].width).abs() < 0.01, "{} vs {}", line.width, trimmed.lines()[0].width);
    // The trailing spaces still have a caret position after the last word.
    let end = l.caret_at(text.len());
    let before = l.caret_at(text.len() - 1);
    assert!(end.x >= before.x);
}

#[test]
fn words_longer_than_the_width_are_broken() {
    let mut db = db();
    let text = "Supercalifragilisticexpialidocious";
    let l = layout(&mut db, text, &virgil(20.0), &[], Some(60.0), TextAlign::Start);
    assert!(l.lines().len() > 1, "overlong word wraps: {:?}", l.lines());
    for line in l.lines() {
        assert!(line.width <= 60.0 + 0.5, "line {} wider than 60: {}", &text[line.start..line.end], line.width);
    }
    // Every line is within the width and the bytes cover the text.
    assert_eq!(l.lines().first().unwrap().start, 0);
    assert_eq!(l.lines().last().unwrap().end, text.len());
}

#[test]
fn wrapped_text_uses_the_max_width() {
    let mut db = db();
    let text = "The quick brown fox jumps over the lazy dog. Pack my box with five dozen liquor jugs. How vexingly quick daft zebras jump!";
    let l = layout(&mut db, text, &virgil(18.0), &[], Some(220.0), TextAlign::Start);
    assert!(l.lines().len() > 1);
    for line in l.lines() {
        assert!(line.width <= 220.0 + 0.5, "{line:?}");
    }
}

#[test]
fn alignment_moves_lines_within_the_width() {
    let mut db = db();
    let text = "short\nlonger line";
    let style = virgil(20.0);
    let short_w = layout(&mut db, "short", &style, &[], None, TextAlign::Start).size().0;
    let mut check = |align: TextAlign, expect_x: f64| {
        let l = layout(&mut db, text, &style, &[], Some(200.0), align);
        let first = l.lines()[0].clone();
        // The first caret sits at the line's aligned start.
        let c = l.caret_at(first.start);
        assert!((c.x - expect_x).abs() < 1.0, "{align:?}: caret x {} expected {expect_x}", c.x);
        let w = if align == TextAlign::Fill { l.size().0 } else { l.size().0 };
        if align == TextAlign::Fill {
            assert!((w - 200.0).abs() < 0.5, "{align:?}: layout width {w}");
        }
    };
    check(TextAlign::Start, 0.0);
    check(TextAlign::End, 200.0 - short_w);
    check(TextAlign::Center, (200.0 - short_w) / 2.0);
}

#[test]
fn fill_stretches_spaces_but_not_the_last_line() {
    let mut db = db();
    let text = "Justify this paragraph of several words so spaces spread out evenly across the measure.";
    let l = layout(&mut db, text, &virgil(20.0), &[], Some(200.0), TextAlign::Fill);
    let lines = l.lines();
    assert!(lines.len() >= 3);
    for line in &lines[..lines.len() - 1] {
        assert!((line.width - 200.0).abs() < 0.5, "justified line not at the width: {line:?}");
    }
    // A paragraph's last line is start aligned, not stretched.
    let last = &lines[lines.len() - 1];
    assert!(last.width < 200.0);
}

#[test]
fn rtl_text_lays_out_without_panicking_and_places_carets() {
    let mut db = db();
    // Arabic in Source Serif 4.
    let text = "مرحبا بالعالم";
    let l = layout(&mut db, text, &serif(20.0), &[], None, TextAlign::Start);
    assert_eq!(l.lines().len(), 1);
    assert!(l.size().0 > 0.0);
    // Carets go from right to left: x decreases with byte offset.
    let bounds = l.grapheme_boundaries();
    let mut last_x = f64::INFINITY;
    for &b in &bounds {
        let x = l.caret_at(b).x;
        assert!(x <= last_x + 0.01, "caret x not decreasing at {b}: {x} after {last_x}");
        last_x = x;
    }
    for &b in &bounds {
        let c = l.caret_at(b);
        assert_eq!(l.hit_test(Point { x: c.x, y: c.baseline }), b);
    }
}

#[test]
fn hebrew_with_a_line_wrap_keeps_boundaries() {
    let mut db = db();
    let text = "שלום עולם זהו טקסט בדיקה בעברית";
    let l = layout(&mut db, text, &serif(20.0), &[], Some(200.0), TextAlign::Start);
    assert!(l.lines().len() >= 2, "{:?}", l.lines());
    for &b in &l.grapheme_boundaries() {
        let c = l.caret_at(b);
        assert_eq!(l.hit_test(Point { x: c.x, y: c.baseline }), b, "at {b}");
    }
}

#[test]
fn combining_marks_stay_in_one_grapheme() {
    let mut db = db();
    let text = "e\u{301} a\u{300} o\u{302} n\u{303} u\u{308} cafe\u{301} na\u{ef}ve";
    let l = layout(&mut db, text, &serif(22.0), &[], None, TextAlign::Start);
    let bounds = l.grapheme_boundaries();
    // No boundary between a base and its combining mark.
    for (i, _) in text.char_indices() {
        let ch = text[i..].chars().next().unwrap();
        let ch = ch as u32;
        if (0x300..=0x36f).contains(&ch) {
            assert!(!bounds.contains(&i), "boundary inside grapheme at {i}");
        }
    }
    // Every boundary has a caret and round-trips through a hit test.
    for &b in &bounds {
        let c = l.caret_at(b);
        assert_eq!(l.hit_test(Point { x: c.x, y: c.baseline }), b);
    }
    // The combining mark's byte offset snaps to the start of its grapheme.
    let mark_at = text.find('\u{301}').unwrap();
    assert_eq!(l.snap_to_grapheme(mark_at), mark_at - 1);
    assert_eq!(l.hit_test(Point { x: 0.0, y: l.caret_at(0).baseline }), 0);
}

/// The box fallback is a plain rectangle: 4 straight edges, corners at the same 4 points.
fn is_box(path: &kurbo::BezPath) -> bool {
    use kurbo::{PathEl, Shape};
    let r = path.bounding_box();
    let mut n = 0;
    for el in path.elements() {
        match el {
            PathEl::MoveTo(_) | PathEl::LineTo(_) => n += 1,
            PathEl::ClosePath => {}
            _ => return false,
        }
    }
    n == 4 && r.width() > 0.0 && r.height() > 0.0
}

#[test]
fn emoji_sequences_are_single_graphemes_with_outlines() {
    let mut db = db();
    let style = TextStyle { font_family: "serif".into(), font_size: 28.0, font_weight: 400, ..Default::default() };
    let cases: [(&str, &str); 5] = [
        ("smiling face", "\u{1F642}"),
        ("heart with variation selector", "\u{2764}\u{FE0F}"),
        ("thumbs up with skin tone", "\u{1F44D}\u{1F3FD}"),
        ("family ZWJ sequence", "\u{1F468}\u{200D}\u{1F469}\u{200D}\u{1F467}\u{200D}\u{1F466}"),
        ("flag (two regional indicators)", "\u{1F1E9}\u{1F1EA}"),
    ];
    for (name, text) in cases {
        let l = layout(&mut db, text, &style, &[], None, TextAlign::Start);
        // One character: boundaries are the start and the end, nothing inside.
        let bounds = l.grapheme_boundaries();
        assert_eq!(bounds, vec![0, text.len()], "{name}: {bounds:?}");
        let mut scene = ink_compose::scene::Scene::new();
        l.draw(&mut scene);
        let fills: Vec<_> = scene
            .cmds()
            .iter()
            .filter_map(|c| match c {
                ink_compose::scene::DrawCmd::Fill { path, rgba, .. } => Some((path.clone(), *rgba)),
                _ => None,
            })
            .collect();
        assert!(!fills.is_empty(), "{name}: drew nothing");
        for (path, rgba) in &fills {
            assert_eq!(*rgba, 0x000000ff, "{name}: emoji are drawn in the text colour");
            assert!(!is_box(path), "{name}: drawn as the box fallback, not an outline");
        }
        // A sequence of emoji is one glyph run for the emoji, the box fallback never fires.
        let mut cursor_ok = 0;
        for &b in &bounds {
            let c = l.caret_at(b);
            assert_eq!(l.hit_test(Point { x: c.x, y: c.baseline }), b, "{name}: caret at {b}");
            cursor_ok += 1;
        }
        assert_eq!(cursor_ok, 2);
    }
    // Text with an emoji beside letters: cursor steps past the whole sequence as one step.
    let l = layout(&mut db, "a\u{1F642}\u{1F44D}\u{1F3FD}b", &style, &[], None, TextAlign::Start);
    assert_eq!(l.grapheme_boundaries(), vec![0, 1, 5, 13, 14]);
    for b in l.grapheme_boundaries() {
        let c = l.caret_at(b);
        let hit = l.hit_test(Point { x: c.x, y: c.baseline });
        assert_eq!(hit, b, "caret round trip at {b}");
    }
    // Digits and punctuation stay in the text font, not in the emoji font.
    let digits_serif = layout(&mut db, "123", &serif(28.0), &[], None, TextAlign::Start);
    let l_explicit = layout(
        &mut db,
        "123",
        &TextStyle { font_family: "Noto Emoji".into(), font_size: 28.0, ..Default::default() },
        &[],
        None,
        TextAlign::Start,
    );
    assert!(
        (digits_serif.size().0 - l_explicit.size().0).abs() > 1.0,
        "digits in serif ({:.1}) differ from Noto Emoji ({:.1})",
        digits_serif.size().0,
        l_explicit.size().0
    );
    let with_emoji = layout(&mut db, "12\u{1F642}3", &serif(28.0), &[], None, TextAlign::Start);
    let mut scene = ink_compose::scene::Scene::new();
    with_emoji.draw(&mut scene);
    let boxes: Vec<_> = scene
        .cmds()
        .iter()
        .filter_map(|c| match c {
            ink_compose::scene::DrawCmd::Fill { path, .. } => {
                use kurbo::Shape;
                Some(path.bounding_box())
            }
            _ => None,
        })
        .collect();
    assert_eq!(boxes.len(), 4, "two digits, the emoji glyph, one digit");
    // The emoji outline is taller than the digits' cap height.
    let emoji_h = boxes[2].height();
    let digit_h = boxes[0].height();
    assert!(emoji_h > digit_h, "emoji {emoji_h:.1} vs digit {digit_h:.1}");
}

#[test]
fn attributes_change_size_weight_style_and_colour() {
    let mut db = db();
    let text = "Plain bold underline strike italic coloured larger";
    let ranged = [
        RangedAttr { range: 6..10, attr: TextAttr::Weight(700) },
        RangedAttr { range: 11..20, attr: TextAttr::Underline(true) },
        RangedAttr { range: 21..27, attr: TextAttr::Strikethrough(true) },
        RangedAttr { range: 28..34, attr: TextAttr::Italic(true) },
        RangedAttr { range: 35..43, attr: TextAttr::Color(Rgba8::new(204, 0, 0, 255)) },
        RangedAttr { range: 44..51, attr: TextAttr::Size(30.0) },
    ];
    let style = TextStyle {
        font_family: "Source Serif 4".into(),
        font_size: 20.0,
        font_weight: 400,
        ..Default::default()
    };
    let l = layout(&mut db, text, &style, &ranged, None, TextAlign::Start);
    // Bigger size for "larger" makes the line taller than without it.
    let plain = layout(&mut db, text, &style, &[], None, TextAlign::Start);
    let tallest = l.lines().iter().map(|x| x.height).fold(0.0, f64::max);
    let plain_tallest = plain.lines().iter().map(|x| x.height).fold(0.0, f64::max);
    assert!(tallest > plain_tallest, "{tallest} vs {plain_tallest}");
    // Widths differ too.
    assert!(l.size().0 > plain.size().0);
    // The drawn scene has the red fill and the decoration rectangles.
    let mut scene = ink_compose::scene::Scene::new();
    l.draw(&mut scene);
    let red = 0xcc0000ffu32;
    assert!(scene.cmds().iter().any(|c| matches!(c, ink_compose::scene::DrawCmd::Fill { rgba, .. } if *rgba == red)));
    let fills = |s: &ink_compose::scene::Scene| {
        s.cmds().iter().filter(|c| matches!(c, ink_compose::scene::DrawCmd::Fill { .. })).count()
    };
    let mut plain_scene = ink_compose::scene::Scene::new();
    plain.draw(&mut plain_scene);
    assert_eq!(fills(&scene) - fills(&plain_scene), 2, "one underline and one strikethrough");
}

#[test]
fn ranged_attributes_are_snapped_and_clamped() {
    let mut db = db();
    let text = "ééé"; // each 'é' is 2 bytes
    let ranged = [
        RangedAttr { range: 0..3, attr: TextAttr::Size(40.0) }, // ends inside 'é'
        RangedAttr { range: 100..200, attr: TextAttr::Color(Rgba8::new(1, 2, 3, 255)) }, // past the end
    ];
    let l = layout(&mut db, text, &serif(20.0), &ranged, None, TextAlign::Start);
    assert!(l.lines()[0].height >= 40.0);
    let mut scene = ink_compose::scene::Scene::new();
    l.draw(&mut scene);
}

// ---------------------------------------------------------------------------------------------
// Hit testing and selections
// ---------------------------------------------------------------------------------------------

const HIT_TEXTS: &[(&str, &str, f64, Option<f64>)] = &[
    ("Hello, world!", "Virgil 3 YOFF", 24.0, None),
    ("The quick brown fox jumps over the lazy dog. Pack my box with five dozen liquor jugs.", "Source Serif 4", 18.0, Some(220.0)),
    ("Line one\nLine two is longer\n\nLine four after blank\n", "Virgil 3 YOFF", 24.0, None),
    ("one two three    four five   \nsecond line with trailing   \n\n\nlast", "Virgil 3 YOFF", 14.0, Some(160.0)),
    ("Supercalifragilisticexpialidocious", "Virgil 3 YOFF", 20.0, Some(60.0)),
    ("shalom \u{5e9}\u{5dc}\u{5d5}\u{5dd} \u{5e2}\u{5d5}\u{5dc}\u{5dd} mixed \u{1F600} \u{1F44D}\u{1F3FD} end", "Source Serif 4", 20.0, Some(150.0)),
    ("e\u{301} a\u{300} o\u{302} n\u{303} u\u{308} cafe\u{301} na\u{ef}ve", "Source Serif 4", 22.0, None),
    ("مرحبا بالعالم هذا نص عربي للاختبار", "Source Serif 4", 20.0, None),
    ("let x = 1; // five dozen liquor jugs\nfor i in 0..10 { println!(\"{i}\"); }", "Source Code Pro", 14.0, Some(200.0)),
    ("A", "OpenDyslexic", 40.0, None),
];

#[test]
fn hit_test_round_trips_every_grapheme_of_each_text() {
    let mut db = db();
    let mut checked = 0usize;
    for (text, family, size, max_width) in HIT_TEXTS {
        let style = TextStyle { font_family: family.to_string(), font_size: *size, font_weight: 400, ..Default::default() };
        for align in [TextAlign::Start, TextAlign::Center, TextAlign::End] {
            let l = layout(&mut db, text, &style, &[], *max_width, align);
            for b in l.grapheme_boundaries() {
                let c = l.caret_at(b);
                assert_eq!(c.byte, b);
                for y in [c.y + 0.5, c.baseline, c.y + c.height - 0.5] {
                    let back = l.hit_test(Point { x: c.x, y });
                    // Mixed-direction text has boundaries that share one visual position (for
                    // example the end of a right-to-left word next to an LTR space). There the
                    // hit test may return either; it must be a boundary whose caret is at the
                    // point.
                    let same_position = {
                        let cb = l.caret_at(back);
                        (cb.x - c.x).abs() < 0.01 && (cb.y - c.y).abs() < 0.01
                    };
                    let bidi = text.chars().any(|ch| ('\u{590}'..='\u{5ff}').contains(&ch) || ('\u{600}'..='\u{6ff}').contains(&ch));
                    if bidi {
                        assert!(back == b || same_position, "text {text:?} align {align:?} byte {b} caret x {:.2} returned {back} at x {:.2}", c.x, l.caret_at(back).x);
                    } else {
                        assert_eq!(back, b, "text {text:?} family {family} align {align:?} byte {b} caret x {:.2} y {y:.2}", c.x);
                    }
                }
                checked += 1;
            }
        }
    }
    assert!(checked > 500, "checked {checked} grapheme boundaries");
}

#[test]
fn hit_test_is_always_on_a_grapheme_boundary() {
    let mut db = db();
    let text = "e\u{301} x y\u{308}";
    let l = layout(&mut db, text, &serif(20.0), &[], Some(50.0), TextAlign::Start);
    let bounds = l.grapheme_boundaries();
    for step in 0..120 {
        let p = Point { x: step as f64 * 1.37, y: (step % 7) as f64 * 9.0 };
        let b = l.hit_test(p);
        assert!(bounds.contains(&b), "hit test gave {b} which is not a boundary at {p:?}");
    }
}

#[test]
fn hit_test_outside_the_layout_clamps_to_the_ends() {
    let mut db = db();
    let text = "abc\ndef";
    let l = layout(&mut db, text, &virgil(20.0), &[], None, TextAlign::Start);
    assert_eq!(l.hit_test(Point { x: -50.0, y: -20.0 }), 0);
    assert_eq!(l.hit_test(Point { x: 5000.0, y: 5000.0 }), text.len());
    let last_line = l.lines()[1].clone();
    assert_eq!(l.hit_test(Point { x: 5000.0, y: last_line.y + 1.0 }), text.len());
    assert_eq!(l.hit_test(Point { x: -50.0, y: last_line.y + 1.0 }), last_line.start);
}

#[test]
fn point_at_gives_the_caret_x_of_the_boundary() {
    let mut db = db();
    let text = "Hello";
    let l = layout(&mut db, text, &virgil(24.0), &[], None, TextAlign::Start);
    for b in l.grapheme_boundaries() {
        let p = l.point_at(b);
        let c = l.caret_at(b);
        assert_eq!(p.x, c.x);
        assert_eq!(p.y, c.baseline);
    }
    // Inside a grapheme snap to its start.
    let (s, _e) = l.grapheme_range_at(2);
    assert_eq!(s, 2);
    let l2 = layout(&mut db, "e\u{301}", &serif(20.0), &[], None, TextAlign::Start);
    let (s, e) = l2.grapheme_range_at(1);
    assert_eq!((s, e), (0, 3));
}

#[test]
fn selection_rects_cover_the_selected_graphemes() {
    let mut db = db();
    let text = "abc def\nghi";
    let l = layout(&mut db, text, &virgil(20.0), &[], None, TextAlign::Start);
    // Selection of "def" (4..7).
    let rects = l.selection_rects(4..7);
    assert_eq!(rects.len(), 1);
    let r = rects[0];
    let x_d = l.caret_at(4).x;
    let x_end = l.caret_at(7).x;
    assert!((r.x0 - x_d).abs() < 0.01, "{r:?} x_d {x_d}");
    assert!((r.x1 - x_end).abs() < 0.01, "{r:?} x_end {x_end}");
    assert!((r.y0 - l.lines()[0].y).abs() < 0.01);
    assert!((r.y1 - (l.lines()[0].y + l.lines()[0].height)).abs() < 0.01);
    // A selection spanning two lines gives two rects.
    let rects = l.selection_rects(2..10);
    assert_eq!(rects.len(), 2, "{rects:?}");
    assert!(rects[1].y0 >= l.lines()[1].y - 0.01);
    // Empty and reversed ranges give nothing.
    assert!(l.selection_rects(4..4).is_empty());
    assert!(l.selection_rects(7..4).is_empty());
    // Out-of-range clamps.
    let all = l.selection_rects(0..1000);
    assert_eq!(all.len(), 2);
    assert!((all[0].x0 - l.caret_at(0).x).abs() < 0.01);
}

#[test]
fn selection_rects_snap_to_graphemes() {
    let mut db = db();
    let text = "e\u{301}x";
    let l = layout(&mut db, text, &serif(20.0), &[], None, TextAlign::Start);
    // Range 1..2 is inside the first grapheme and the second: snaps to grapheme 0 and 'x'.
    let rects = l.selection_rects(1..2);
    assert_eq!(rects.len(), 1);
    let r = rects[0];
    assert!((r.x0 - l.caret_at(0).x).abs() < 0.01, "{r:?}");
    let (_, ge) = l.grapheme_range_at(1);
    assert_eq!(ge, 3);
    assert!((r.x1 - l.caret_at(3).x).abs() < 0.01, "{r:?}");
}

// ---------------------------------------------------------------------------------------------
// Drawing
// ---------------------------------------------------------------------------------------------

#[test]
fn draw_emits_glyph_paths_in_the_text_colour() {
    use ink_compose::scene::{DrawCmd, Scene};
    let mut db = db();
    let style = TextStyle { font_family: "Source Serif 4".into(), font_size: 30.0, font_weight: 400, color: Rgba8::new(10, 20, 30, 255), ..Default::default() };
    let l = layout(&mut db, "Hi", &style, &[], None, TextAlign::Start);
    let mut scene = Scene::new();
    l.draw(&mut scene);
    let fills: Vec<_> = scene.cmds().iter().filter(|c| matches!(c, DrawCmd::Fill { .. })).collect();
    assert_eq!(fills.len(), 2, "one fill per glyph of 'Hi'");
    for f in fills {
        let DrawCmd::Fill { rgba, path, even_odd } = f else { unreachable!() };
        assert_eq!(*rgba, 0x0a141eff);
        assert!(!*even_odd, "glyph outlines use the nonzero winding rule");
        assert!(!path.is_empty());
    }
}

#[test]
fn draw_with_and_draw_produce_the_same_scene() {
    use ink_compose::scene::Scene;
    let mut db = db();
    let l = layout(&mut db, "Reusable cache", &virgil(24.0), &[], Some(120.0), TextAlign::Start);
    let mut a = Scene::new();
    l.draw(&mut a);
    let mut cache = DrawCache::new();
    let mut b = Scene::new();
    l.draw_with(&mut b, &mut cache);
    let mut c = Scene::new();
    l.draw_with(&mut c, &mut cache);
    assert_eq!(a.cmds().len(), b.cmds().len());
    assert_eq!(b.cmds().len(), c.cmds().len());
}

#[test]
fn transparent_colour_draws_nothing() {
    use ink_compose::scene::Scene;
    let mut db = db();
    let style = TextStyle { font_family: "Source Serif 4".into(), font_size: 20.0, color: Rgba8::TRANSPARENT, ..Default::default() };
    let l = layout(&mut db, "invisible", &style, &[], None, TextAlign::Start);
    let mut scene = Scene::new();
    l.draw(&mut scene);
    assert!(scene.is_empty());
}
