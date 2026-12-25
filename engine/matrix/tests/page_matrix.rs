//! Build the labelled matrix pages from the stored engine results:
//! `output/matrix-pages.rnote` (one labelled cell per drawing case, fixed-size
//! layout, several cells per page) and `output/manifest.json` (which case is in
//! which cell, and the inner comparison rectangle of each cell).
//!
//! Run after `engine_matrix`:
//!   cargo test --manifest-path matrix/Cargo.toml --test page_matrix -- --nocapture

use ink_engine::strokes::Stroke;
use ink_engine::strokes::textstroke::{TextStroke, TextStyle};
use matrix::report;
use serde_json::json;

/// Label font size in document units (12 at 96 dpi).
const LABEL_SIZE: f64 = 11.0;

#[test]
fn write_pages_and_manifest() {
    let results = report::load_results(&report::store_path()).expect("stores.json");
    let all = matrix::cases::all();
    let index_of = |id: &str| all.iter().position(|c| c.id == id).unwrap_or(usize::MAX);

    // Cases in page order: those with `on_page`, by their index in `cases::all()`.
    let mut page_cases: Vec<(usize, &report::CaseResult)> = results
        .iter()
        .filter(|r| r.on_page)
        .map(|r| (index_of(&r.id), r))
        .filter(|(i, _)| *i != usize::MAX)
        .collect();
    page_cases.sort_by_key(|(i, _)| *i);

    let page_count = (all.len()).div_ceil(matrix::PER_PAGE).max(1);
    let doc_w = matrix::PAGE_W;
    let doc_h = matrix::PAGE_H * page_count as f64;

    // Slot 0 is the empty slot.
    let mut stroke_slots: Vec<serde_json::Value> = vec![json!({"value": null, "version": 0})];
    let mut chrono_slots: Vec<serde_json::Value> = vec![json!({"value": null, "version": 0})];
    let mut chrono_counter = 0u32;
    let mut push_stroke = |stroke: &serde_json::Value, layer: serde_json::Value| {
        chrono_counter += 1;
        stroke_slots.push(json!({"value": stroke, "version": 1}));
        chrono_slots.push(json!({"value": {"t": chrono_counter, "layer": layer}, "version": 1}));
    };

    let mut cells = Vec::new();
    for (index, result) in &page_cases {
        let page = index / matrix::PER_PAGE;
        let slot = index % matrix::PER_PAGE;
        let col = slot % matrix::GRID_COLS;
        let row = slot / matrix::GRID_COLS;
        let (area_x, area_y, area_w, area_h) = matrix::cell_area(*index);
        // Keep labels out of the way of the matrix page geometry: the label sits
        // at the cell's top-left corner, in the label strip above the inner area.
        let (cell_x, cell_y) = matrix::cell_origin(*index);
        let _ = (col, row);

        // Copy our strokes of the cell to this page.
        let (strokes_page_x, strokes_page_y) = (area_x, area_y + page as f64 * matrix::PAGE_H);
        let dx = 0.0;
        let dy = page as f64 * matrix::PAGE_H;
        let strokes = result.ours["strokes"].as_array().unwrap();
        let layers = result.ours["layers"].as_array().unwrap();
        assert_eq!(strokes.len(), layers.len(), "{}", result.id);
        for (s, layer) in strokes.iter().zip(layers) {
            if !s.is_object()
                || s.get("brushstroke").is_none()
                    && s.get("shapestroke").is_none()
                    && s.get("textstroke").is_none()
            {
                continue;
            }
            let shifted = shift_via_typed(s, dx, dy);
            push_stroke(&shifted, layer.clone());
        }

        // The label, as a small text at the cell corner (inside the label strip).
        let label_pos = (cell_x, cell_y - 2.0);
        let mut style = TextStyle::default();
        style.font_size = LABEL_SIZE;
        style.font_family = "Source Sans 3".to_string();
        let text = format!("{} {}", index, result.id);
        let ts = TextStroke::new(
            text,
            nalgebra::vector![label_pos.0, label_pos.1 + page as f64 * matrix::PAGE_H],
            style,
        );
        push_stroke(
            &serde_json::to_value(Stroke::TextStroke(ts)).unwrap(),
            json!({"user_layer": 0}),
        );

        cells.push(json!({
            "index": index,
            "page": page,
            "row": row,
            "col": col,
            "id": result.id,
            "label": result.label,
            "status": result.status(),
            "known": result.known,
            // Inner comparison rectangle in document coordinates of this page.
            "inner": [strokes_page_x, strokes_page_y, area_w, area_h],
        }));
    }

    let snapshot_json = json!({
        "document": {
            "x": 0.0, "y": 0.0, "width": doc_w, "height": doc_h,
            "config": {
                "format": {
                    "width": matrix::PAGE_W, "height": matrix::PAGE_H, "dpi": 96.0,
                    "orientation": "portrait", "show_borders": false, "show_origin_indicator": false
                },
                "background": {
                    "color": {"r": 1.0, "g": 1.0, "b": 1.0, "a": 1.0},
                    "pattern": "none", "pattern_size": [32.0, 32.0],
                    "pattern_color": {"r": 0.8, "g": 0.9, "b": 1.0, "a": 1.0}
                },
                "layout": "fixed_size"
            }
        },
        "camera": {"offset": [0.0, 0.0], "size": [doc_w, matrix::PAGE_H], "zoom": 1.0},
        "stroke_components": stroke_slots,
        "chrono_components": chrono_slots,
        "chrono_counter": chrono_counter
    });
    let snapshot: ink_engine::EngineSnapshot =
        serde_json::from_value(snapshot_json).expect("snapshot from page json");
    let bytes = snapshot.save_as_rnote_bytes().expect("save pages");
    let out = report::output_dir().join("matrix-pages.rnote");
    std::fs::write(&out, &bytes).expect("write pages");

    let manifest = json!({
        "pages": page_count,
        "page": [matrix::PAGE_W, matrix::PAGE_H],
        "cells": cells,
    });
    std::fs::write(
        report::output_dir().join("manifest.json"),
        serde_json::to_vec_pretty(&manifest).unwrap(),
    )
    .unwrap();
    println!(
        "wrote {} ({} pages, {} cells)",
        out.display(),
        page_count,
        cells.len()
    );
}

/// Translate a serialized stroke by (dx, dy): parse it into our own `Stroke` and use
/// its `Transformable::translate`, so every shape kind is moved in its own idiom.
fn shift_via_typed(s: &serde_json::Value, dx: f64, dy: f64) -> serde_json::Value {
    use ink_compose::transform::Transformable;
    let mut stroke: Stroke = serde_json::from_value(s.clone()).expect("stroke json");
    stroke.translate(nalgebra::vector![dx, dy]);
    serde_json::to_value(stroke).unwrap()
}
