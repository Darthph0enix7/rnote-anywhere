//! Loads every upstream fixture, saves it, and checks that nothing was lost.

use ink_engine::EngineSnapshot;
use ink_engine::strokes::Stroke;
use serde_json::Value;
use std::io::Read;
use std::path::PathBuf;

const FIXTURES: [&str; 5] = [
    "docs/legacy-web/examples/example.rnote",
    "misc/file-tests/v0-5-5-test.rnote",
    "misc/file-tests/v0-5-13-test.rnote",
    "misc/file-tests/v0-6-0-test.rnote",
    "misc/file-tests/v0-9-0-test.rnote",
];

fn read(fixture: &str) -> Vec<u8> {
    let root = PathBuf::from(env!("CARGO_MANIFEST_DIR")).join("../../..");
    std::fs::read(root.join(fixture)).unwrap()
}

fn json(bytes: &[u8]) -> Value {
    let mut out = Vec::new();
    flate2::read::MultiGzDecoder::new(bytes)
        .read_to_end(&mut out)
        .unwrap();
    serde_json::from_slice(&out).unwrap()
}

/// The object holding the slot arrays. Its place depends on the format version.
fn store(file: &Value) -> &Value {
    let data = &file["data"];
    if data["engine_snapshot"].is_object() {
        &data["engine_snapshot"]
    } else {
        &data["store_snapshot"]
    }
}

/// Compares loosely: numbers may differ by rounding, and fields may be added, but not lost.
fn assert_covers(path: &str, original: &Value, saved: &Value) {
    match (original, saved) {
        (Value::Number(a), Value::Number(b)) if a.is_u64() && b.is_u64() => {
            assert_eq!(a, b, "{path}")
        }
        (Value::Number(a), Value::Number(b)) => {
            let (a, b) = (a.as_f64().unwrap(), b.as_f64().unwrap());
            assert!((a - b).abs() <= 0.000_501, "{path}: {a} became {b}");
        }
        (Value::Array(a), Value::Array(b)) => {
            assert_eq!(a.len(), b.len(), "{path}: length");
            for (i, (a, b)) in a.iter().zip(b).enumerate() {
                assert_covers(&format!("{path}[{i}]"), a, b);
            }
        }
        (Value::Object(a), Value::Object(b)) => {
            for (key, a) in a {
                let b = b
                    .get(key)
                    .unwrap_or_else(|| panic!("{path}.{key} was lost"));
                assert_covers(&format!("{path}.{key}"), a, b);
            }
        }
        (a, b) => assert!(a == b, "{path}: value changed"),
    }
}

#[test]
fn second_save_is_identical_to_the_first() {
    for fixture in FIXTURES {
        let first = EngineSnapshot::load_from_rnote_bytes(&read(fixture))
            .unwrap()
            .save_as_rnote_bytes()
            .unwrap();
        let second = EngineSnapshot::load_from_rnote_bytes(&first)
            .unwrap()
            .save_as_rnote_bytes()
            .unwrap();
        assert!(json(&first) == json(&second), "{fixture}");
    }
}

#[test]
fn current_format_loses_nothing() {
    // Files of older versions are migrated, so only this one can be compared field by field.
    let bytes = read(FIXTURES[0]);
    let saved = EngineSnapshot::load_from_rnote_bytes(&bytes)
        .unwrap()
        .save_as_rnote_bytes()
        .unwrap();
    assert_covers("file", &json(&bytes), &json(&saved));
}

#[test]
fn strokes_images_and_seeds_survive() {
    for fixture in FIXTURES {
        let bytes = read(fixture);
        let original = json(&bytes);
        let snapshot = EngineSnapshot::load_from_rnote_bytes(&bytes).unwrap();
        let saved = json(&snapshot.save_as_rnote_bytes().unwrap());

        let slots = |file: &Value| store(file)["stroke_components"].as_array().unwrap().clone();
        let (a, b) = (slots(&original), slots(&saved));
        assert_eq!(a.len(), b.len(), "{fixture}: slots");
        let mut images = 0;
        for (a, b) in a.iter().zip(&b) {
            assert_eq!(a["version"], b["version"], "{fixture}: slot version");
            assert_eq!(a["value"].is_null(), b["value"].is_null(), "{fixture}");
            let pixels = |slot: &Value| slot["value"]["bitmapimage"]["image"]["data"].clone();
            assert!(pixels(a) == pixels(b), "{fixture}: image bytes");
            images += usize::from(pixels(a).is_string());
        }
        let loaded_images = snapshot
            .stroke_components
            .values()
            .filter(|s| matches!(s.as_ref(), Stroke::BitmapImage(b) if b.image.is_valid()))
            .count();
        assert_eq!(images, loaded_images, "{fixture}: valid images");

        fn seeds(value: &Value, out: &mut Vec<u64>) {
            match value {
                Value::Object(map) => map.iter().for_each(|(k, v)| match v.as_u64() {
                    Some(seed) if k == "seed" => out.push(seed),
                    _ => seeds(v, out),
                }),
                Value::Array(values) => values.iter().for_each(|v| seeds(v, out)),
                _ => {}
            }
        }
        let (mut before, mut after) = (vec![], vec![]);
        seeds(&original, &mut before);
        seeds(&saved, &mut after);
        assert_eq!(before, after, "{fixture}: seeds");
    }
}

#[test]
fn broken_files_are_errors_not_panics() {
    let bytes = read(FIXTURES[1]);
    for broken in [&bytes[..0], &bytes[..3], &bytes[..bytes.len() / 2]] {
        assert!(EngineSnapshot::load_from_rnote_bytes(broken).is_err());
    }
}

#[test]
fn recovery_restores_images_from_separately_stored_pixels() {
    let mut engine = ink_engine::Engine::default();
    let _ = engine.load_rnote(&read(FIXTURES[0])).unwrap();
    let light = engine
        .take_recovery_snapshot()
        .save_as_rnote_bytes()
        .unwrap();
    assert!(light.len() < 600_000, "{} bytes", light.len());

    let keys = engine.bitmap_keys();
    assert_eq!(keys.len(), 3);
    let mut restored = ink_engine::Engine::default();
    let _ = restored.load_rnote(&light).unwrap();
    for key in keys {
        let Some(Stroke::BitmapImage(bitmap)) = engine.store.get_stroke_ref(key) else {
            panic!("not an image");
        };
        assert!(!restored.restore_pixels(key, vec![0; 7]));
        assert!(restored.restore_pixels(key, bitmap.image.data.to_vec()));
    }
    assert!(!restored.can_undo());
    let full = |e: &ink_engine::Engine| json(&e.take_snapshot().save_as_rnote_bytes().unwrap());
    assert!(
        store(&full(&engine))["stroke_components"] == store(&full(&restored))["stroke_components"]
    );
    assert!(
        store(&full(&engine))["chrono_components"] == store(&full(&restored))["chrono_components"]
    );
}

#[test]
fn pixels_can_be_taken_out_and_put_back_without_changing_the_file() {
    for fixture in FIXTURES {
        let whole = EngineSnapshot::load_from_rnote_bytes(&read(fixture)).unwrap();
        let mut parts = whole.clone();
        let pixels = parts.take_pixels().unwrap();
        let light = parts.save_as_rnote_bytes().unwrap();
        let mut joined = EngineSnapshot::load_from_rnote_bytes(&light).unwrap();
        for (key, bytes) in pixels {
            assert!(joined.put_pixels(key, bytes.to_vec()));
        }
        assert!(
            joined.save_as_rnote_bytes().unwrap() == whole.save_as_rnote_bytes().unwrap(),
            "{fixture}"
        );
    }
}
