//! Release-mode timing for a 2000-character text. Run:
//!   tools/engine/run.sh cargo test -p ink-text --release --test perf -- --nocapture --ignored

use ink_text::*;
use std::time::Instant;

fn db() -> FontDb {
    let mut db = FontDb::new();
    let dir = format!("{}/fonts", env!("CARGO_MANIFEST_DIR"));
    for e in std::fs::read_dir(&dir).unwrap() {
        let p = e.unwrap().path();
        if p.extension().and_then(|x| x.to_str()) == Some("ttf") {
            db.add_font(std::fs::read(&p).unwrap());
        }
    }
    db.apply_default_generics();
    db
}

#[test]
#[ignore]
fn layout_2000_characters_release() {
    let mut db = db();
    let para = "The quick brown fox jumps over the lazy dog, and then it does it again for good measure, \n";
    let mut text = String::new();
    while text.chars().count() < 2000 {
        text.push_str(para);
    }
    let text: String = text.chars().take(2000).collect();
    assert_eq!(text.chars().count(), 2000);
    let style = TextStyle { font_family: "serif".into(), font_size: 24.0, font_weight: 500, ..Default::default() };
    // Warm up.
    let l0 = layout(&mut db, &text, &style, &[], Some(500.0), TextAlign::Start);
    let _ = l0.size();
    let n = 20;
    let t0 = Instant::now();
    for _ in 0..n {
        let l = layout(&mut db, &text, &style, &[], Some(500.0), TextAlign::Start);
        std::hint::black_box(l.size());
    }
    let layout_ms = t0.elapsed().as_secs_f64() * 1000.0 / n as f64;
    let l = layout(&mut db, &text, &style, &[], Some(500.0), TextAlign::Start);
    let t1 = Instant::now();
    for _ in 0..n {
        let mut scene = ink_compose::scene::Scene::new();
        l.draw(&mut scene);
        std::hint::black_box(scene.cmds().len());
    }
    let draw_ms = t1.elapsed().as_secs_f64() * 1000.0 / n as f64;
    let t2 = Instant::now();
    for i in 0..200 {
        let b = i * 9;
        std::hint::black_box(l.hit_test(Point { x: (i % 50) as f64 * 10.0, y: 100.0 }));
        std::hint::black_box(l.caret_at(b));
        std::hint::black_box(l.selection_rects(0..b));
    }
    let query_us = t2.elapsed().as_secs_f64() * 1e6 / 600.0;
    eprintln!("2000 chars: {} lines; layout {layout_ms:.2} ms, draw {draw_ms:.2} ms, queries {query_us:.1} us each (release)", l.lines().len());
}