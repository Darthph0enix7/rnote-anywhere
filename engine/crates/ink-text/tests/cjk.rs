//! Chinese, Japanese and Korean text with the bundled CJK fonts.
//!
//! The CJK fonts are optional: without them these characters draw nothing agreeable (boxes at
//! best), and adding them must not change how Latin text looks or how it is laid out.

use ink_compose::scene::{DrawCmd, Scene};
use ink_text::*;

fn bundled() -> FontDb {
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

fn add_cjk(db: &mut FontDb) {
    for name in [
        "NotoSansCJKsc-Regular.ttf",
        "NotoSansCJKjp-Regular.ttf",
        "NotoSansCJKkr-Regular.ttf",
    ] {
        let path = format!("{}/fonts/{name}", env!("CARGO_MANIFEST_DIR"));
        let added = db.add_font(std::fs::read(&path).expect("font file"));
        assert!(!added.families.is_empty(), "{name} registers a family");
    }
    db.apply_default_generics();
}

fn fills(scene: &Scene) -> Vec<kurbo::BezPath> {
    scene
        .cmds()
        .iter()
        .filter_map(|c| match c {
            DrawCmd::Fill { path, .. } => Some(path.clone()),
            _ => None,
        })
        .collect()
}

/// A fallback box: a plain rectangle with four straight edges.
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

fn style(family: &str, size: f64) -> TextStyle {
    TextStyle { font_family: family.into(), font_size: size, font_weight: 400, ..Default::default() }
}

fn draw(l: &Layout) -> Vec<kurbo::BezPath> {
    let mut scene = Scene::new();
    l.draw(&mut scene);
    fills(&scene)
}

#[test]
fn han_japanese_and_korean_are_real_outlines() {
    let mut db = bundled();
    add_cjk(&mut db);
    for (name, text) in [
        ("Chinese", "你好，世界。"),
        ("Japanese", "こんにちは、世界。"),
        ("Korean", "안녕하세요 세계"),
        ("Han with kana", "日本語のテスト漢字"),
        ("Han in Korean", "한국어 漢字"),
    ] {
        for family in ["serif", "sans-serif", "monospace", "Virgil"] {
            let l = layout(&mut db, text, &style(family, 32.0), &[], None, TextAlign::Start);
            let paths = draw(&l);
            assert!(!paths.is_empty(), "{name} ({family}): drew nothing");
            for p in &paths {
                assert!(!is_box(p), "{name} ({family}): drawn as a box, not an outline");
                assert!(!p.is_empty(), "{name} ({family}): empty outline");
            }
            // Every character has an advance: the width covers the text.
            let (w, h) = l.size();
            assert!(w > 32.0, "{name} ({family}): width {w}");
            assert!(h > 32.0, "{name} ({family}): height {h}");
        }
    }
}

#[test]
fn without_cjk_fonts_the_characters_are_not_real_glyphs() {
    let mut db = bundled();
    let l = layout(&mut db, "你好", &style("serif", 32.0), &[], None, TextAlign::Start);
    let before = draw(&l);
    // Without the CJK fonts the fallback Latin font draws its missing glyph for each character:
    // the same shape twice, or nothing. Never two different outlines.
    if before.len() == 2 {
        use kurbo::Shape;
        let (a, b) = (before[0].bounding_box(), before[1].bounding_box());
        assert_eq!(a.width(), b.width(), "the missing glyph has one width");
        assert_eq!(a.height(), b.height(), "the missing glyph has one height");
    }
    let mut with = bundled();
    add_cjk(&mut with);
    let l2 = layout(&mut with, "你好", &style("serif", 32.0), &[], None, TextAlign::Start);
    let after = draw(&l2);
    assert_eq!(after.len(), 2, "with the CJK font each character draws its own glyph");
    assert_ne!(after[0], after[1], "the two characters have different outlines");
}

#[test]
fn latin_layout_is_unchanged_by_the_cjk_fonts() {
    let mut without = bundled();
    let mut with = bundled();
    add_cjk(&mut with);
    for family in ["serif", "sans-serif", "monospace", "Virgil", "Source Serif 4", "cursive"] {
        for text in ["Hello, world", "The quick brown fox", "Café 123 !?", "12:45", "a\nb"] {
            let s = style(family, 24.0);
            let a = layout(&mut without, text, &s, &[], Some(120.0), TextAlign::Start);
            let b = layout(&mut with, text, &s, &[], Some(120.0), TextAlign::Start);
            assert_eq!(a.size(), b.size(), "{family} {text:?}: size changed");
            assert_eq!(a.lines(), b.lines(), "{family} {text:?}: lines changed");
            let (pa, pb) = (draw(&a), draw(&b));
            assert_eq!(pa.len(), pb.len(), "{family} {text:?}: glyph count changed");
            for (x, y) in pa.iter().zip(pb.iter()) {
                use kurbo::Shape;
                let (ra, rb) = (x.bounding_box(), y.bounding_box());
                assert!((ra.x0 - rb.x0).abs() < 1e-6 && (ra.y0 - rb.y0).abs() < 1e-6, "{family} {text:?}: glyph moved");
                assert!((ra.x1 - rb.x1).abs() < 1e-6 && (ra.y1 - rb.y1).abs() < 1e-6, "{family} {text:?}: glyph resized");
            }
        }
    }
}

#[test]
fn mixed_text_keeps_latin_in_its_family_and_han_in_a_cjk_font() {
    let mut db = bundled();
    add_cjk(&mut db);
    let s = style("serif", 32.0);
    let latin = layout(&mut db, "Hello", &s, &[], None, TextAlign::Start);
    let mixed = layout(&mut db, "Hello你好", &s, &[], None, TextAlign::Start);
    let han = layout(&mut db, "你好", &s, &[], None, TextAlign::Start);
    // The Latin prefix has the same width in both, and the Han suffix has its own width.
    let lw = latin.size().0;
    let mw = mixed.size().0;
    let hw = han.size().0;
    assert!((mw - (lw + hw)).abs() < 1.0, "mixed width {mw} vs {lw} + {hw}");
    // The Han part is drawn as outlines too.
    for p in draw(&mixed) {
        assert!(!is_box(&p));
    }
    // Hit testing and selection work on the mixed boundaries.
    let bounds = mixed.grapheme_boundaries();
    assert_eq!(bounds.len(), 5 + 2 + 1, "5 + 2 characters: {bounds:?}");
    for b in bounds {
        let c = mixed.caret_at(b);
        assert_eq!(mixed.hit_test(Point { x: c.x, y: c.baseline }), b);
    }
}

/// The glyph shapes of a Han character depend on the language of the text, not on which fonts
/// happen to be loaded or in which order that happened.
#[test]
fn han_characters_follow_the_language_of_their_text() {
    let file = |script: CjkScript| {
        std::fs::read(format!("{}/fonts/{}", env!("CARGO_MANIFEST_DIR"), script.file())).unwrap()
    };
    // Draws 直 in the given text. It differs between the languages.
    let glyph = |db: &mut FontDb, text: &str| {
        draw(&layout(db, text, &style("serif", 64.0), &[], None, TextAlign::Start))[0].clone()
    };
    let mut all = bundled();
    add_cjk(&mut all);
    let mut shapes = vec![];
    for (script, text) in [
        (CjkScript::Chinese, "直"),
        (CjkScript::Japanese, "直の"),
        (CjkScript::Korean, "直한"),
    ] {
        let mut single = bundled();
        single.add_font(file(script));
        single.apply_default_generics();
        let alone = glyph(&mut single, text);
        assert_eq!(alone, glyph(&mut all, text), "{text}");
        shapes.push(alone);
    }
    assert_ne!(shapes[0], shapes[1], "Chinese and Japanese look different");
}

#[test]
fn fullwidth_and_traditional_characters_have_glyphs() {
    let mut db = bundled();
    add_cjk(&mut db);
    for text in ["ＡＢＣ１２３，！", "們說國語", "ㄅㄆㄇ", "㈱㌔"] {
        let l = layout(&mut db, text, &style("serif", 32.0), &[], None, TextAlign::Start);
        let paths = draw(&l);
        assert_eq!(paths.len(), text.chars().count(), "{text}");
        assert!(!paths.iter().any(is_box), "{text}");
    }
}

#[test]
fn the_cursor_steps_over_whole_korean_syllables() {
    assert_eq!(grapheme_boundaries("안녕"), [0, 3, 6]);
    // Decomposed syllables are one step, separate letters are not
    assert_eq!(grapheme_boundaries("\u{1100}\u{1161}\u{11A8}"), [0, 9]);
    assert_eq!(grapheme_boundaries("가ㅋㅋ"), [0, 3, 6, 9]);
}

#[test]
fn a_cjk_font_added_after_layout_changes_its_size_but_nothing_for_latin() {
    let mut db = bundled();
    let s = style("serif", 32.0);
    let before = layout(&mut db, "hello", &s, &[], None, TextAlign::Start);
    let before_cjk = layout(&mut db, "你好", &s, &[], None, TextAlign::Start);
    add_cjk(&mut db);
    let after = layout(&mut db, "hello", &s, &[], None, TextAlign::Start);
    let after_cjk = layout(&mut db, "你好", &s, &[], None, TextAlign::Start);
    assert_eq!(before.size(), after.size());
    assert_eq!(before.lines(), after.lines());
    assert_ne!(before_cjk.lines(), after_cjk.lines(), "the CJK font supplies the line metrics of Han text");
}
