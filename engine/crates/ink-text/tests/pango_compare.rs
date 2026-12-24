//! Comparison with Pango on the same font files.
//!
//! The Pango side is produced by `pango-compare/run.sh tests/cases.json pango-compare/out/pango.json`
//! (run in the engine toolchain image, fontconfig restricted to `fonts/`). This test lays the
//! same cases out with `ink_text` and reports the line breaks, line heights and layout size
//! against that reference.
//!
//! Without `pango-compare/out/pango.json` the test prints how to make it and passes, so the
//! suite still runs where Pango is not available.

use ink_text::*;
use serde::Deserialize;

#[derive(Debug, Deserialize)]
struct Case {
    name: String,
    font_family: String,
    font_size: f64,
    font_weight: u16,
    #[serde(default)]
    italic: bool,
    max_width: Option<f64>,
    alignment: String,
    text: String,
}

#[derive(Debug, Deserialize)]
struct PangoLine {
    start: usize,
    end: usize,
    y: f64,
    height: f64,
    baseline: f64,
    width: f64,
}

#[derive(Debug, Deserialize)]
struct PangoLayout {
    name: String,
    width: f64,
    height: f64,
    lines: Vec<PangoLine>,
}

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
        "Noto-COLRv1-noflags.ttf",
    ] {
        let path = format!("{}/fonts/{name}", env!("CARGO_MANIFEST_DIR"));
        db.add_font(std::fs::read(&path).expect("font file"));
    }
    db.apply_default_generics();
    db
}

fn align_of(s: &str) -> TextAlign {
    match s {
        "center" => TextAlign::Center,
        "end" => TextAlign::End,
        "fill" => TextAlign::Fill,
        _ => TextAlign::Start,
    }
}

#[test]
fn pango_reference_comparison() {
    let cases_path = format!("{}/tests/cases.json", env!("CARGO_MANIFEST_DIR"));
    let pango_path = format!("{}/pango-compare/out/pango.json", env!("CARGO_MANIFEST_DIR"));
    let cases: Vec<Case> = serde_json::from_str(&std::fs::read_to_string(&cases_path).unwrap()).unwrap();
    let pango: Vec<PangoLayout> = match std::fs::read_to_string(&pango_path) {
        Ok(s) => serde_json::from_str(&s).unwrap(),
        Err(_) => {
            eprintln!(
                "pango-compare/out/pango.json is missing; run engine/crates/ink-text/pango-compare/run.sh tests/cases.json pango-compare/out/pango.json in the toolchain image (see run.sh)"
            );
            return;
        }
    };
    let mut db = db();

    let mut same_breaks = 0usize;
    let mut total = 0usize;
    let mut height_ratios = Vec::new();
    let mut width_ratios = Vec::new();
    let mut max_break_diff = 0usize;
    for c in &cases {
        let Some(p) = pango.iter().find(|p| p.name == c.name) else {
            eprintln!("case {}: no pango result", c.name);
            continue;
        };
        let style = TextStyle {
            font_family: c.font_family.clone(),
            font_size: c.font_size,
            font_weight: c.font_weight,
            italic: c.italic,
            ..Default::default()
        };
        let l = layout(&mut db, &c.text, &style, &[], c.max_width, align_of(&c.alignment));
        let ours_lines: Vec<(usize, usize)> = l.lines().iter().map(|x| (x.start, x.end)).collect();
        let pango_lines: Vec<(usize, usize)> = p.lines.iter().map(|x| (x.start, x.end)).collect();
        total += 1;
        let same = ours_lines == pango_lines;
        if same {
            same_breaks += 1;
        }
        max_break_diff = max_break_diff.max(ours_lines.len().abs_diff(pango_lines.len()));
        let (w, h) = l.size();
        let hr = if p.height > 0.0 { h / p.height } else { 1.0 };
        let wr = if p.width > 0.0 { w / p.width } else { 1.0 };
        height_ratios.push(hr);
        width_ratios.push(wr);
        eprintln!(
            "{}: breaks {} ({} lines vs pango {}) | height {:.1} vs {:.1} ratio {:.3} | width {:.1} vs {:.1} ratio {:.3}",
            c.name,
            if same { "same" } else { "DIFF" },
            ours_lines.len(),
            pango_lines.len(),
            h,
            p.height,
            hr,
            w,
            p.width,
            wr,
        );
        if !same {
            for (i, (a, b)) in ours_lines.iter().zip(pango_lines.iter()).enumerate() {
                if a != b {
                    eprintln!(
                        "  line {i}: ours {:?} pango {:?} | ours text {:?} | pango text {:?}",
                        a,
                        b,
                        &c.text[a.0.min(c.text.len())..a.1.min(c.text.len())],
                        &c.text[b.0.min(c.text.len())..b.1.min(c.text.len())]
                    );
                }
            }
            if ours_lines.len() != pango_lines.len() {
                eprintln!("  line counts: ours {ours_lines:?} pango {pango_lines:?}");
            }
        }
        // Line heights of the first line, per case.
        if let (Some(a), Some(b)) = (l.lines().first(), p.lines.first()) {
            eprintln!(
                "  first line height {:.1} vs {:.1} (ratio {:.3}), baseline {:.2} vs {:.2}, width {:.1} vs {:.1} (ratio {:.3})",
                a.height,
                b.height,
                a.height / b.height,
                a.baseline,
                b.baseline,
                a.width,
                b.width,
                if b.width > 0.0 { a.width / b.width } else { 1.0 }
            );
            let _ = b.y;
        }
    }
    height_ratios.sort_by(|a, b| a.partial_cmp(b).unwrap());
    width_ratios.sort_by(|a, b| a.partial_cmp(b).unwrap());
    let median = |v: &[f64]| v[v.len() / 2];
    let range = |v: &[f64]| (v[0], v[v.len() - 1]);
    eprintln!(
        "\nSUMMARY: breaks same in {same_breaks} of {total}; max line count difference {max_break_diff}; \
         height ratio median {:.3} range [{:.3}, {:.3}]; width ratio median {:.3} range [{:.3}, {:.3}]",
        median(&height_ratios),
        range(&height_ratios).0,
        range(&height_ratios).1,
        median(&width_ratios),
        range(&width_ratios).0,
        range(&width_ratios).1,
    );
    // We do not fail on differences at this stage: the numbers are the result. The suite fails
    // only if most breaks differ, which would mean a regression in the line breaker setting.
    assert!(same_breaks * 2 >= total, "line breaks differ in more than half the cases: {same_breaks}/{total}");
}
