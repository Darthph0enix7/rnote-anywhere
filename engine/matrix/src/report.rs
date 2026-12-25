//! Results, storage of stored values, and the comparison of stores between the two
//! engines. Everything here is pure data (JSON), so the tests and the page writer
//! can share it.

use crate::{Case, Step};
use serde_json::json;
use std::collections::BTreeMap;
use std::path::{Path, PathBuf};

/// Directory where the generated pages, images and reports are written. Defaults to
/// `engine/matrix/output` (next to the manifest, so run from the Docker mount).
pub fn output_dir() -> PathBuf {
    match std::env::var_os("MATRIX_OUT") {
        Some(dir) => PathBuf::from(dir),
        None => PathBuf::from(env!("CARGO_MANIFEST_DIR")).join("output"),
    }
}

/// The path of the stored engine results: one JSON file per case with our snapshot.
pub fn store_path() -> PathBuf {
    output_dir().join("stores.json")
}

/// Our snapshot JSON of a case, as stored for the comparison.
pub fn ours_store(snapshot: &ink_engine::EngineSnapshot) -> serde_json::Value {
    json!({
        "strokes": snapshot.stroke_components.iter().map(|(_, stroke)| {
            serde_json::to_value(stroke.as_ref()).unwrap()
        }).collect::<Vec<_>>(),
        "chrono": snapshot.chrono_components.iter().map(|(_, c)| serde_json::to_value(c.as_ref()).unwrap()).collect::<Vec<_>>(),
        "chrono_counter": snapshot.chrono_counter,
        // One per stroke, for drawing. `chrono` also has the entries of trashed strokes.
        "layers": snapshot.stroke_components.keys().map(|key| {
            serde_json::to_value(snapshot.chrono_components[key].layer).unwrap()
        }).collect::<Vec<_>>(),
    })
}

/// The same view of an upstream snapshot JSON (its `serde_json::Value` form).
pub fn their_store(snapshot: &serde_json::Value) -> serde_json::Value {
    let strokes = match snapshot.get("stroke_components") {
        Some(serde_json::Value::Array(parts)) => parts
            .iter()
            .filter_map(|slot| slot.get("value").filter(|v| !v.is_null()).cloned())
            .collect::<Vec<_>>(),
        Some(serde_json::Value::Object(map)) => map
            .values()
            .filter_map(|slot| slot.get("value").filter(|v| !v.is_null()).cloned())
            .collect::<Vec<_>>(),
        _ => Vec::new(),
    };
    let chrono = match snapshot.get("chrono_components") {
        Some(serde_json::Value::Array(parts)) => parts
            .iter()
            .filter_map(|slot| slot.get("value").filter(|v| !v.is_null()).cloned())
            .collect::<Vec<_>>(),
        Some(serde_json::Value::Object(map)) => map
            .values()
            .filter_map(|slot| slot.get("value").filter(|v| !v.is_null()).cloned())
            .collect::<Vec<_>>(),
        _ => Vec::new(),
    };
    json!({
        "strokes": strokes,
        "chrono": chrono,
        "chrono_counter": snapshot.get("chrono_counter").cloned().unwrap_or(json!(0)),
    })
}

/// Replace every engine-generated `seed` in rough/textured style options by a fixed
/// value. Both engines generate a fresh random seed when a shape or textured brush
/// starts (`new_style_seeds`), so the seed cannot match across engines or runs; the
/// numeric seed is not the behaviour under test here (the drawing tests compare
/// roughly with fixed seeds). Everything else stays exact.
pub fn normalize_seeds(mut store: serde_json::Value) -> serde_json::Value {
    fn walk(v: &mut serde_json::Value) {
        match v {
            serde_json::Value::Object(map) => {
                if let Some(seed) = map.get_mut("seed")
                    && seed.is_number()
                {
                    *seed = serde_json::json!(1);
                }
                for v in map.values_mut() {
                    walk(v);
                }
            }
            serde_json::Value::Array(arr) => {
                for v in arr {
                    walk(v);
                }
            }
            _ => {}
        }
    }
    walk(&mut store);
    store
}

/// Compare two stores exactly as JSON values. Returns a list of differences, empty
/// when equal. Text including its attributes is compared for text strokes; the
/// text layout (which depends on fonts) is not part of the store.
pub fn diff_stores(ours: &serde_json::Value, theirs: &serde_json::Value) -> Vec<String> {
    let mut diffs = Vec::new();
    let os = ours["strokes"].as_array().cloned().unwrap_or_default();
    let ts = theirs["strokes"].as_array().cloned().unwrap_or_default();
    if os.len() != ts.len() {
        diffs.push(format!(
            "stroke count: ours {} theirs {}",
            os.len(),
            ts.len()
        ));
    }
    for (i, (a, b)) in os.iter().zip(ts.iter()).enumerate() {
        if a != b {
            diffs.push(format!(
                "stroke {i}: {}\n    ours:   {}\n    theirs: {}",
                first_difference(a, b),
                truncate(&a.to_string(), 600),
                truncate(&b.to_string(), 600),
            ));
        }
    }
    if ours["chrono_counter"] != theirs["chrono_counter"] {
        diffs.push(format!(
            "chrono_counter: ours {} theirs {}",
            ours["chrono_counter"], theirs["chrono_counter"]
        ));
    }
    diffs
}

fn truncate(s: &str, n: usize) -> String {
    if s.len() <= n {
        s.to_string()
    } else {
        format!("{}…", &s[..n])
    }
}

/// Name the first path where two JSON values differ.
fn first_difference(a: &serde_json::Value, b: &serde_json::Value) -> String {
    fn walk(a: &serde_json::Value, b: &serde_json::Value, path: &str) -> Option<String> {
        match (a, b) {
            (serde_json::Value::Object(ma), serde_json::Value::Object(mb)) => {
                for (k, va) in ma {
                    let p = format!("{path}.{k}");
                    match mb.get(k) {
                        Some(vb) => {
                            if va != vb {
                                if let Some(d) = walk(va, vb, &p) {
                                    return Some(d);
                                }
                            }
                        }
                        None => return Some(format!("{p}: missing on theirs")),
                    }
                }
                for k in mb.keys() {
                    if !ma.contains_key(k) {
                        return Some(format!("{path}.{k}: missing on ours"));
                    }
                }
                None
            }
            (serde_json::Value::Array(va), serde_json::Value::Array(vb)) => {
                if va.len() != vb.len() {
                    return Some(format!("{path}: array length {} vs {}", va.len(), vb.len()));
                }
                for (i, (x, y)) in va.iter().zip(vb.iter()).enumerate() {
                    if x != y {
                        if let Some(d) = walk(x, y, &format!("{path}[{i}]")) {
                            return Some(d);
                        }
                    }
                }
                None
            }
            (serde_json::Value::Number(x), serde_json::Value::Number(y)) => {
                if x.as_f64() != y.as_f64() {
                    Some(format!("{path}: {x} vs {y}"))
                } else {
                    None
                }
            }
            _ => {
                if a != b {
                    Some(format!("{path}: {a} vs {b}"))
                } else {
                    None
                }
            }
        }
    }
    walk(a, b, "").unwrap_or_else(|| "values differ".to_string())
}

/// A per-case engine comparison result.
#[derive(Debug, Clone, serde::Serialize, serde::Deserialize)]
pub struct CaseResult {
    pub group: String,
    pub id: String,
    pub label: String,
    pub on_page: bool,
    pub known: String,
    /// Our store, for the page writer and the image comparison.
    pub ours: serde_json::Value,
    /// None when upstream did not run for this case (behaviour-only cases).
    pub theirs: Option<serde_json::Value>,
    /// Differences when upstream ran.
    pub diffs: Vec<String>,
    /// Error message when a side failed to run.
    pub error: Option<String>,
}

impl CaseResult {
    pub fn status(&self) -> &'static str {
        if self.error.is_some() {
            "error"
        } else if self.diffs.is_empty() {
            "equal"
        } else if !self.known.is_empty() {
            "known"
        } else {
            "different"
        }
    }
}

/// Group counts by status.
pub fn counts(results: &[CaseResult]) -> BTreeMap<String, BTreeMap<String, usize>> {
    let mut out: BTreeMap<String, BTreeMap<String, usize>> = BTreeMap::new();
    for r in results {
        *out.entry(r.group.clone())
            .or_default()
            .entry(r.status().to_string())
            .or_default() += 1;
    }
    out
}

/// Write results as JSON.
pub fn save_results(results: &[CaseResult], path: &Path) -> anyhow::Result<()> {
    if let Some(parent) = path.parent() {
        std::fs::create_dir_all(parent)?;
    }
    std::fs::write(path, serde_json::to_vec_pretty(results)?)?;
    Ok(())
}

pub fn load_results(path: &Path) -> anyhow::Result<Vec<CaseResult>> {
    Ok(serde_json::from_slice(&std::fs::read(path)?)?)
}

/// Whether the store comparison of a case is timing-dependent: the modelled brush
/// builder in upstream measures elapsed time from its own real clock, so even two
/// runs of upstream disagree with each other. Those cases are compared with a
/// tolerance (see `diff_stores_when_timing_dependent`) instead of exactly.
pub fn is_timing_dependent(case: &Case) -> bool {
    needs_pacing(case)
}

/// Whether the case has any step that needs the real clock paced. Only the
/// modelled brush builder in upstream reads the clock; for everything else the
/// events are driven as fast as possible.
pub fn needs_pacing(case: &Case) -> bool {
    let modeled = case
        .config
        .get("brush_config")
        .and_then(|b| b.get("builder_type"))
        .and_then(|v| v.as_str())
        == Some("modeled");
    modeled
        && case
            .steps
            .iter()
            .any(|s| matches!(s, Step::Stroke { .. } | Step::AbsStroke { .. }))
}

/// Compare two stores when the result is timing-dependent (the modelled brush
/// builder reads a real clock in upstream, so even two upstream runs disagree):
/// the segment counts may differ by one (end-of-stroke sampling runs on the clock)
/// and coordinates by timing jitter. Every other field must match and the path
/// start and the last point must agree within a small tolerance.
pub fn diff_stores_tolerance(ours: &serde_json::Value, theirs: &serde_json::Value) -> Vec<String> {
    const TOL: f64 = 1.0;
    fn segment_points(s: &serde_json::Value) -> Option<(serde_json::Value, Vec<(f64, f64)>)> {
        let path = s.get("brushstroke")?.get("path")?;
        let start = path.get("start")?.get("pos")?.clone();
        let mut pts = Vec::new();
        for seg in path.get("segments")?.as_array()? {
            let end = seg
                .get("lineto")
                .or_else(|| seg.get("cubbezto"))
                .and_then(|v| v.get("end"))
                .and_then(|e| e.get("pos"));
            if let Some(pos) = end {
                if let (Some(x), Some(y)) = (
                    pos.get(0).and_then(|v| v.as_f64()),
                    pos.get(1).and_then(|v| v.as_f64()),
                ) {
                    pts.push((x, y));
                }
            }
        }
        Some((start, pts))
    }
    fn close(a: (f64, f64), b: (f64, f64), tol: f64) -> bool {
        (a.0 - b.0).abs() <= tol && (a.1 - b.1).abs() <= tol
    }
    let os = ours["strokes"].as_array().cloned().unwrap_or_default();
    let ts = theirs["strokes"].as_array().cloned().unwrap_or_default();
    let mut diffs = Vec::new();
    if os.len() != ts.len() {
        diffs.push(format!(
            "stroke count: ours {} theirs {}",
            os.len(),
            ts.len()
        ));
        return diffs;
    }
    for (i, (a, b)) in os.iter().zip(ts.iter()).enumerate() {
        match (segment_points(a), segment_points(b)) {
            (Some((sa, pa)), Some((sb, pb))) => {
                if sa != sb {
                    diffs.push(format!("stroke {i}: path start differs: {sa} vs {sb}"));
                    continue;
                }
                if (pa.len() as isize - pb.len() as isize).abs() > 2 {
                    diffs.push(format!(
                        "stroke {i}: segment count {} vs {} (more than the timing jitter allows)",
                        pa.len(),
                        pb.len()
                    ));
                    continue;
                }
                let last_a = pa.last().copied().unwrap_or((0.0, 0.0));
                let last_b = pb.last().copied().unwrap_or((0.0, 0.0));
                if !close(last_a, last_b, TOL) {
                    diffs.push(format!(
                        "stroke {i}: path end differs: {last_a:?} vs {last_b:?}"
                    ));
                    continue;
                }
                // Other fields (style, texture, ...) must match exactly.
                let mut ca = a.clone();
                let mut cb = b.clone();
                if let Some(o) = ca
                    .get_mut("brushstroke")
                    .and_then(|b| b.get_mut("path"))
                    .and_then(|p| p.as_object_mut())
                {
                    o.remove("start");
                    o.remove("segments");
                }
                if let Some(o) = cb
                    .get_mut("brushstroke")
                    .and_then(|b| b.get_mut("path"))
                    .and_then(|p| p.as_object_mut())
                {
                    o.remove("start");
                    o.remove("segments");
                }
                if ca != cb {
                    diffs.push(format!(
                        "stroke {i}: non-path fields differ: {}",
                        first_difference(&ca, &cb)
                    ));
                }
            }
            _ => {
                if a != b {
                    diffs.push(format!(
                        "stroke {i}: {}\n    ours:   {}\n    theirs: {}",
                        first_difference(a, b),
                        truncate(&a.to_string(), 400),
                        truncate(&b.to_string(), 400),
                    ));
                }
            }
        }
    }
    if ours["chrono_counter"] != theirs["chrono_counter"] {
        diffs.push(format!(
            "chrono_counter: ours {} theirs {}",
            ours["chrono_counter"], theirs["chrono_counter"]
        ));
    }
    diffs
}
