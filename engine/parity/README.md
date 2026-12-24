# Parity tests: `ink-compose` against upstream `rnote-compose` 0.14.2

These tests run the ported `ink-compose` crate and the upstream `rnote-compose` crate side
by side on identical input and fail on any difference. They are a standalone Cargo package
(own `[workspace]`, own `Cargo.lock` resolved from the repository root `Cargo.lock` so the
dependency versions match upstream) inside `engine/` only because the Docker runner's
working directory is `engine/`. They are not a member of the engine workspace.

Run from the repository root:

```sh
tools/engine/run.sh cargo test --manifest-path parity/Cargo.toml
```

Add `-- --nocapture` to see the case counts each test prints.

## Comparison rule

Every value is compared exactly: floats by their bits (`same_f64`/`Debug` of `f64`, the
shortest representation that round-trips). Where the two crates hold different types for the
same thing (a `Shape` from each crate), the value is printed with `Debug` on both sides and
the strings compared; JSON is not used for the geometry checks because the serializers round
positions to three decimals (`dp3`) and would hide a one-ulp difference.

There is no tolerance anywhere. The only comparison that is not bit-exact is the
`Constraints` JSON, where `ratios` is a `HashSet` and its array order is not stable across
runs or platforms; that test compares the set, and the other tests avoid constraint ties
(see below).

## What is covered

| File | Group | What it does |
|---|---|---|
| `tests/penpath.rs` | 1 | `PenPathSimpleBuilder`, `PenPathCurvedBuilder`, `PenPathModeledBuilder` on 60 event sequences (12 hand-written edge cases + 48 generated strokes at four speed classes: slow, fast, mixed, normal; each also replayed as a random prefix). Single tap, duplicates, identical and out-of-order timestamps, a large jump that restarts the modeler, varying pressure, key/proximity mid-stroke, Cancel. After every step the emitted segments, progress, handled/propagate flags, bounds and the smooth and textured previews are compared. |
| `tests/shapebuilders.rs` | 2 | All 13 shape builders on 364 scripted runs: every builder x 7 constraint settings (off, each of the five ratios alone, combined) x 4 scripts, all reaching `Finished`. Plus 184 truncated runs (partial states) and a Cancel check. |
| `tests/geometry.rs` | 3 | All 8 shape types: `bounds`, `hitboxes`, `outline_path` (and its bounding box and area), composed bounds for smooth/rough/textured, after translate, rotate and scale (96 cases each), 40 repeated-scaling cases of a rotated rectangle and ellipse, pen paths (bounds, hitboxes, outline, flattened, smoothed/textured composed bounds, hittest), `Rectangle::from_corners`, `from_p2d_aabb`, `Arrow::internal_compute_bounds`. |
| `tests/drawing.rs` | 4 | `Composer::draw_composed` for every smooth line style x cap x pressure curve x fill, rough fill styles with seeds (including values above 2^53 and `u64::MAX`), textured distributions with seeds, density and width extremes, and pen paths; every case records both crates into `ink_compose::scene::Scene` and compares the commands exactly, and a sample is replayed into Cairo and compared pixel for pixel with the upstream crate drawn directly into Cairo (and with the upstream crate's own Scene replayed, which checks the recorder). Also option setters and their JSON, `PressureCurve::apply`, and the `unimplemented!()` combinations below. |
| `tests/serialization.rs` | 5 | JSON written by one crate parsed by the other and printed again: shapes (all variants), pen paths (all segment kinds, legacy aliases), every `Style` variant (692 option combinations), `Transform`, `Color`, `SplitOrder`, `Element` pressure clamping, default-filling of missing fields, the tag spellings. |

`tests/common/mod.rs` holds the seeded generator (SplitMix64, so it cannot drift alongside
a crate under test), the comparison helpers, and the Cairo surface helpers including
`replay(&Scene, &Context)`.

## How the modelled builder is timed

Upstream's `PenPathModeledBuilder` measures elapsed time from `start_time = Instant::now()`
and the stroke modeler's output depends on it (end-of-stroke sampling iterates in 1/120 s
steps). The test host therefore paces the upstream side: it sleeps until each event's
scheduled offset from the creation instant has passed, reads the real clock, and feeds the
port the *same measured delta* in milliseconds. Both sides see identical elapsed time.

## Skipped, and why

- **Textured shapes other than lines** and **rough pen paths**: upstream marks them
  `unimplemented!()` (`rnote-compose/src/style/mod.rs`). The drawing tests do not call them;
  `unimplemented_combinations_match` checks that both crates panic on them.
- **`seed: None` for textured drawing**: the RNG is seeded from entropy
  (`new_rng_default_pcg64(None)` uses `rand::rng()`), so two drawings cannot match. Fixed seeds cover the drawing code.
- **Constraint ties**: with several ratios enabled, upstream picks between equally distant
  constrained vectors in `HashSet` order, which is not deterministic. The shape-builder
  generator rejects points that would tie (checked against the start and previous point for
  the enabled ratios, including Horizontal/Vertical which some builders add themselves).
  `constraint_ties_exist_and_are_platform_defined` shows such an input exists.
- **Dotted + straight line cap constructed directly** (not reachable through the app, which
  forces a rounded cap for dotted): its zero-length dash pattern makes Cairo reject the
  stroke. `dotted_straight_direct_construction_behaves_identically` checks that both crates
  build the same options and fail identically (`InvalidDash`).
- **`rnote-ui` / engine-level types**: out of scope; only `rnote-compose` is compared.
