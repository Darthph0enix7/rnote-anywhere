//! Run every matrix case on our engine and on upstream `rnote-engine`, and compare
//! the resulting stores. Writes `output/stores.json` (all our snapshots and the
//! comparison) for the page writer.
//!
//! Run: cargo test --manifest-path matrix/Cargo.toml --test engine_matrix -- --nocapture

use matrix::report::{CaseResult, counts, load_results, save_results, store_path};
use matrix::{cases, ours, report, upstream};

/// One matrix run at a time: the test locks the output directory.
fn lock_output() -> std::fs::File {
    let path = matrix::report::output_dir().join(format!("run-{}.lock", std::process::id()));
    std::fs::create_dir_all(matrix::report::output_dir()).unwrap();
    let _ = path;
    // A simple lock file: exclusive create; wait if another run holds it.
    let lock = matrix::report::output_dir().join(".matrix.lock");
    for _ in 0..600 {
        if let Ok(file) = std::fs::OpenOptions::new()
            .write(true)
            .create_new(true)
            .open(&lock)
        {
            return file;
        }
        std::thread::sleep(std::time::Duration::from_millis(500));
    }
    panic!("output directory locked: {}", lock.display());
}

struct Unlock(std::path::PathBuf);
impl Drop for Unlock {
    fn drop(&mut self) {
        let _ = std::fs::remove_file(&self.0);
    }
}

/// Case filter: comma-separated id prefixes. The Docker runner does not pass
/// environment variables into the container, so the filter is read from
/// `output/cases.txt` (or `MATRIX_CASES` when run natively).
pub fn case_filter() -> Vec<String> {
    let from_env: Vec<String> = std::env::var("MATRIX_CASES")
        .unwrap_or_default()
        .split(',')
        .filter(|s| !s.is_empty())
        .map(|s| s.to_string())
        .collect();
    if !from_env.is_empty() {
        return from_env;
    }
    let path = matrix::report::output_dir().join("cases.txt");
    match std::fs::read_to_string(path) {
        Ok(text) => text
            .split(',')
            .chain(text.lines())
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty())
            .collect(),
        Err(_) => Vec::new(),
    }
}

#[test]
fn run_all_cases_on_both_engines() {
    let _lock = lock_output();
    let _unlock = Unlock(matrix::report::output_dir().join(".matrix.lock"));
    let all = cases::all();
    let selected = case_filter();
    println!("filter: {selected:?}");
    let cases: Vec<_> = if selected.is_empty() {
        all
    } else {
        all.into_iter()
            .filter(|c| selected.iter().any(|s| c.id.starts_with(s)))
            .collect()
    };

    println!(
        "selected cases: {} first: {:?}",
        cases.len(),
        cases.first().map(|c| c.id.clone())
    );
    let mut results: Vec<CaseResult> = Vec::new();
    for (index, case) in cases.iter().enumerate() {
        let area = matrix::cell_area(index);
        let mut result = CaseResult {
            group: case.group.clone(),
            id: case.id.clone(),
            label: case.label.clone(),
            on_page: case.on_page,
            known: case.known.to_string(),
            ours: serde_json::Value::Null,
            theirs: None,
            diffs: Vec::new(),
            error: None,
        };
        let our = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| ours::run(case, area)))
            .unwrap_or_else(|e| {
                let msg = e
                    .downcast_ref::<String>()
                    .cloned()
                    .or_else(|| e.downcast_ref::<&str>().map(|s| s.to_string()))
                    .unwrap_or_else(|| "panic".to_string());
                Err(anyhow::anyhow!("PANIC: {msg}"))
            });
        match our {
            Ok(snapshot) => {
                result.ours = report::ours_store(&snapshot);
            }
            Err(e) => {
                result.error = Some(format!("ours: {e:#}"));
                results.push(result);
                continue;
            }
        }
        // Upstream runs every case, not only the page cases: behaviour is compared
        // store for store. Upstream has no public way to load strokes into a fresh
        // engine without a file, so content cases are built by events on both sides.
        let pace = report::needs_pacing(case);
        // The modelled brush of upstream reads the real clock, so a busy machine can change its
        // result. Only those cases get more attempts, and one that never agrees is a failure.
        let attempts = if pace { 5 } else { 1 };
        for attempt in 1..=attempts {
            let theirs_run = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
                upstream::run(case, area, pace)
            }))
            .unwrap_or_else(|e| {
                let msg = e
                    .downcast_ref::<String>()
                    .cloned()
                    .or_else(|| e.downcast_ref::<&str>().map(|s| s.to_string()))
                    .unwrap_or_else(|| "panic".to_string());
                Err(anyhow::anyhow!("PANIC: {msg}"))
            });
            match theirs_run {
                Ok(theirs) => {
                    let theirs_store = report::their_store(&theirs);
                    // Upstream has no SVG/text-content types in its store snapshots
                    // compared here in any case; compare the JSON as stored.
                    let (o_norm, t_norm) = (
                        report::normalize_seeds(result.ours.clone()),
                        report::normalize_seeds(theirs_store.clone()),
                    );
                    result.diffs = if report::is_timing_dependent(case) {
                        report::diff_stores_tolerance(&o_norm, &t_norm)
                    } else {
                        report::diff_stores(&o_norm, &t_norm)
                    };
                    result.theirs = Some(theirs_store);
                    result.error = None;
                }
                Err(e) => {
                    result.error = Some(format!("upstream: {e:#}"));
                }
            }
            if result.error.is_none() && result.diffs.is_empty() {
                break;
            }
            if attempt < attempts {
                println!("RETRY {} ({attempt})", case.id);
            }
        }
        results.push(result);
    }

    let path = store_path();
    // Merge with earlier results when only a subset is run.
    if !selected.is_empty() {
        if let Ok(mut old) = load_results(&path) {
            for r in results.drain(..) {
                if let Some(slot) = old.iter_mut().find(|o| o.id == r.id) {
                    *slot = r;
                } else {
                    old.push(r);
                }
            }
            results = old;
        }
    }
    save_results(&results, &path).expect("write stores.json");

    // Report to stdout.
    println!("cases: {}", results.len());
    for (group, by_status) in counts(&results) {
        println!("  {group:<18} {by_status:?}");
    }
    let different: Vec<_> = results
        .iter()
        .filter(|r| r.status() == "different")
        .collect();
    let errored: Vec<_> = results.iter().filter(|r| r.status() == "error").collect();
    let known: Vec<_> = results.iter().filter(|r| r.status() == "known").collect();
    println!(
        "equal: {}, different: {}, known: {}, error: {}",
        results.len() - different.len() - errored.len() - known.len(),
        different.len(),
        known.len(),
        errored.len()
    );
    for r in &different {
        println!(
            "DIFFERENT {} ({})",
            r.id,
            r.diffs
                .first()
                .map(|d| d.split('\n').next().unwrap_or(""))
                .unwrap_or("")
        );
    }
    for r in &errored {
        println!("ERROR {}: {}", r.id, r.error.as_deref().unwrap_or(""));
    }
    for r in &known {
        println!(
            "KNOWN {}: {}",
            r.id,
            r.diffs
                .first()
                .map(|d| d.split('\n').next().unwrap_or(""))
                .unwrap_or("")
        );
    }

    let unexpected: Vec<_> = different
        .iter()
        .chain(errored.iter().filter(|r| r.known.is_empty()))
        .map(|r| r.id.as_str())
        .collect();
    assert!(
        unexpected.is_empty(),
        "unexpected differences: {unexpected:?}"
    );
}
