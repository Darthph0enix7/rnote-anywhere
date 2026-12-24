//! Group 5: serialization.
//!
//! JSON written by one crate must parse in the other and serialize back to identical JSON.
//! Every serializable type of rnote-compose is covered: shapes (all variants), PenPath with
//! all segment kinds and Element, Style with all three option sets (including the derived
//! `piet_stroke_style` skip and the default-filling deserializers), Constraints, SplitOrder,
//! Transform, Color, and the enums inside them.

mod common;

use common::{Rng, same};
use ink_compose::penpath::{Element as InkElement, PenPath as InkPenPath};
use ink_compose::shapes::{
    CubicBezier as InkCubBez, QuadraticBezier as InkQuadBez, Rectangle as InkRect,
};
use ink_compose::style::rough::roughoptions::FillStyle as InkFillStyle;
use ink_compose::style::rough::RoughOptions as InkRough;
use ink_compose::style::smooth::{LineCap as InkLineCap, LineStyle as InkLineStyle, SmoothOptions as InkSmooth};
use ink_compose::style::textured::{TexturedDotsDistribution as InkDistr, TexturedOptions as InkTextured};
use ink_compose::style::Style as InkStyle;
use ink_compose::splitorder::SplitOrder as InkSplitOrder;
use ink_compose::transform::Transform as InkTransform;
use ink_compose::{
    Color as InkColor, Constraints as InkConstraints, Shape as InkShape,
};
use nalgebra as na;
use rnote_compose::penpath::{Element as UpElement, PenPath as UpPenPath, Segment as UpSegment};
use rnote_compose::shapes::{
    Arrow as UpArrow, CubicBezier as UpCubBez, Ellipse as UpEllipse, Line as UpLine,
    Polygon as UpPolygon, Polyline as UpPolyline, QuadraticBezier as UpQuadBez,
    Rectangle as UpRect,
};
use rnote_compose::style::rough::roughoptions::FillStyle as UpFillStyle;
use rnote_compose::style::rough::RoughOptions as UpRough;
use rnote_compose::style::smooth::{LineCap as UpLineCap, LineStyle as UpLineStyle, SmoothOptions as UpSmooth};
use rnote_compose::style::textured::{TexturedDotsDistribution as UpDistr, TexturedOptions as UpTextured};
use rnote_compose::style::{PressureCurve as UpCurve, Style as UpStyle};
use rnote_compose::splitorder::SplitOrder as UpSplitOrder;
use rnote_compose::transform::Transform as UpTransform;
use rnote_compose::transform::Transformable as UpTransformable;
use rnote_compose::{
    Color as UpColor, Constraints as UpConstraints, Shape as UpShape,
};
use serde::de::DeserializeOwned;
use serde::Serialize;

/// Write `up` as JSON, parse it with the port's type, write that back, and require the
/// port's parse-then-write equals upstream's own parse-then-write of the same JSON; and the
/// same with the port's JSON parsed by upstream.
///
/// The comparison is on the re-serialized text from the *same input text* on both sides,
/// not on the bits holding still: serde_json's float parser (1.0.149) is one ulp off for
/// some inputs, so `parse(to_string(x))` need not equal `x` even within one crate
/// (`-3.7857883443276563` parses to a neighbouring double). That quirk is in the shared
/// dependency and affects a single crate the same way, so the parity requirement is that
/// both crates move identically.
fn roundtrip<U: Serialize + DeserializeOwned, I: Serialize + DeserializeOwned>(
    what: &str,
    up: &U,
) -> String {
    let up_json = serde_json::to_string(up).expect("upstream serializes");

    // Upstream parses its own output and prints it again.
    let up_again: U = serde_json::from_str(&up_json)
        .unwrap_or_else(|e| panic!("{what}: upstream failed to parse its own JSON: {e}"));
    let up_again_json = serde_json::to_string(&up_again).expect("upstream serializes again");

    // The port parses the same text and prints it: must give the same text.
    let ink: I = serde_json::from_str(&up_json)
        .unwrap_or_else(|e| panic!("{what}: port failed to parse upstream JSON: {e}\n  {up_json}"));
    let ink_json = serde_json::to_string(&ink).expect("port serializes");
    same(&format!("{what}: upstream JSON, parsed by each crate"), &up_again_json, &ink_json);

    // Now the other direction: an in-memory value built by the port, printed by the port,
    // parsed by upstream, printed by upstream, must be accepted identically.
    let fresh_ink: I = serde_json::from_str(&up_json).expect("port parses");
    let port_json = serde_json::to_string(&fresh_ink).expect("port prints");
    let up_from_port: U = serde_json::from_str(&port_json)
        .unwrap_or_else(|e| panic!("{what}: upstream failed to parse port JSON: {e}\n  {port_json}"));
    let up_from_port_json = serde_json::to_string(&up_from_port).expect("upstream prints");
    let ink_again: I = serde_json::from_str(&port_json).expect("port reparses");
    let ink_again_json = serde_json::to_string(&ink_again).expect("port reprints");
    same(
        &format!("{what}: port JSON, parsed by each crate"),
        &up_from_port_json,
        &ink_again_json,
    );
    // The fresh values both crates hold are the images of the same text, so their JSON is
    // equal (this is the round-trip check proper).
    same(
        &format!("{what}: in-memory value after parsing upstream JSON"),
        &ink_json,
        &ink_again_json,
    );
    up_json
}

fn v2(a: [f64; 2]) -> na::Vector2<f64> {
    na::vector![a[0], a[1]]
}

#[test]
fn shapes_roundtrip_between_crates() {
    let mut rng = Rng::new(0x5e71_a112_3456_789a);
    let mut cases = 0;
    for i in 0..30 {
        let p = |rng: &mut Rng| [rng.f64(-100.0, 100.0), rng.f64(-100.0, 100.0)];
        // Each variant built in the upstream crate and JSON round-tripped through the port.
        let up = match i % 8 {
            0 => UpShape::Line(UpLine { start: v2(p(&mut rng)), end: v2(p(&mut rng)) }),
            1 => UpShape::Arrow(UpArrow { start: v2(p(&mut rng)), tip: v2(p(&mut rng)) }),
            2 => {
                let mut rect = UpRect::from_corners(v2(p(&mut rng)), v2(p(&mut rng)));
                rect.transform.rotate(rng.f64(-3.2, 3.2), na::point![rng.f64(-50.0, 50.0), rng.f64(-50.0, 50.0)]);
                UpShape::Rectangle(rect)
            }
            3 => {
                let mut t = UpTransform::new_w_isometry(na::Isometry2::new(v2(p(&mut rng)), 0.0));
                t.rotate(rng.f64(-3.2, 3.2), na::point![rng.f64(-50.0, 50.0), rng.f64(-50.0, 50.0)]);
                UpShape::Ellipse(UpEllipse { radii: na::vector![rng.f64(0.5, 40.0), rng.f64(0.5, 40.0)], transform: t })
            }
            4 => UpShape::QuadraticBezier(UpQuadBez { start: v2(p(&mut rng)), cp: v2(p(&mut rng)), end: v2(p(&mut rng)) }),
            5 => UpShape::CubicBezier(UpCubBez { start: v2(p(&mut rng)), cp1: v2(p(&mut rng)), cp2: v2(p(&mut rng)), end: v2(p(&mut rng)) }),
            6 => UpShape::Polyline(UpPolyline { start: v2(p(&mut rng)), path: (0..rng.range(0, 4)).map(|_| v2(p(&mut rng))).collect() }),
            _ => UpShape::Polygon(UpPolygon { start: v2(p(&mut rng)), path: (0..rng.range(0, 4)).map(|_| v2(p(&mut rng))).collect() }),
        };
        roundtrip::<UpShape, InkShape>(&format!("shape #{i}"), &up);
        cases += 1;
    }
    eprintln!("shapes JSON roundtrip: {cases} cases");
}

#[test]
fn penpath_roundtrip_between_crates() {
    let mut rng = Rng::new(0x5751_2345_6789_abcd);
    let mut cases = 0;
    for i in 0..20 {
        let n = rng.range(0, 8) as usize;
        let mut segs = Vec::new();
        for k in 0..n {
            let e = UpElement::new(
                na::vector![rng.f64(-100.0, 100.0), rng.f64(-100.0, 100.0)],
                rng.f64(0.0, 1.0),
            );
            segs.push(match k % 3 {
                0 => UpSegment::LineTo { end: e },
                1 => UpSegment::QuadBezTo { cp: na::vector![rng.f64(-100.0, 100.0), rng.f64(-100.0, 100.0)], end: e },
                _ => UpSegment::CubBezTo {
                    cp1: na::vector![rng.f64(-100.0, 100.0), rng.f64(-100.0, 100.0)],
                    cp2: na::vector![rng.f64(-100.0, 100.0), rng.f64(-100.0, 100.0)],
                    end: e,
                },
            });
        }
        let up = UpPenPath::new_w_segments(
            UpElement::new(na::vector![rng.f64(-100.0, 100.0), rng.f64(-100.0, 100.0)], rng.f64(0.0, 1.0)),
            segs,
        );
        roundtrip::<UpPenPath, InkPenPath>(&format!("penpath #{i}"), &up);
        cases += 1;
    }
    // The legacy aliases on Segment: "line", "quadbez", "cubbez" as an alias of the
    // serde-renamed variant, and the dp3 rounding of positions and pressures.
    let legacy = r#"{"start":{"pos":[1.23456,2.34567],"pressure":0.45678},"segments":[{"line":{"end":{"pos":[3.0,4.0],"pressure":0.5}}},{"quadbez":{"cp":[5.0,6.0],"end":{"pos":[7.0,8.0],"pressure":0.25}}},{"cubbez":{"cp1":[9.0,10.0],"cp2":[11.0,12.0],"end":{"pos":[13.0,14.0],"pressure":1.0}}}]}"#;
    // Just check both crates parse it identically (aliases are serde attributes on both).
    let up: Result<UpPenPath, _> = serde_json::from_str(legacy);
    let ink: Result<InkPenPath, _> = serde_json::from_str(legacy);
    same("legacy aliases accepted", &up.is_ok(), &ink.is_ok());
    if let (Ok(u), Ok(k)) = (up, ink) {
        same(
            "legacy aliases normalized",
            &serde_json::to_string(&u).unwrap(),
            &serde_json::to_string(&k).unwrap(),
        );
        cases += 1;
    }
    eprintln!("pen paths JSON roundtrip: {cases} cases");
}

#[test]
fn styles_roundtrip_between_crates() {
    let mut cases = 0;
    // Smooth options for every line style, cap, curve and a range of widths, with and
    // without fill; both directly constructed and passed through the setters (the app path).
    let ups = [
        UpLineStyle::Solid, UpLineStyle::Dotted, UpLineStyle::DashedNarrow,
        UpLineStyle::DashedEquidistant, UpLineStyle::DashedWide,
    ];
    let caps = [UpLineCap::Straight, UpLineCap::Rounded];
    let curves = [UpCurve::Const, UpCurve::Linear, UpCurve::Sqrt, UpCurve::Cbrt, UpCurve::Pow2, UpCurve::Pow3];
    for &uls in &ups {
        for &uc in &caps {
            for &uk in &curves {
                for width in [0.5, 2.0, 5.862] {
                    let mut o = UpSmooth {
                        stroke_width: width,
                        line_style: uls,
                        line_cap: uc,
                        pressure_curve: uk,
                        fill_color: Some(UpColor::new(0.1, 0.2, 0.3, 0.4)),
                        ..UpSmooth::default()
                    };
                    o.update_piet_stroke_style();
                    let up = UpStyle::Smooth(o);
                    let json = roundtrip::<UpStyle, InkStyle>(&format!("smooth {uls:?} {uc:?} {uk:?} {width}"), &up);
                    // spot check: the shape-level enum wrapper with its rename "style"
                    if width == 5.862 && uls == UpLineStyle::DashedNarrow && uc == UpLineCap::Rounded {
                        assert!(json.contains("\"smooth\""), "Style::Smooth serialized as {json}");
                    }
                    cases += 1;
                }
            }
        }
    }
    // Rough options: every fill style, seeds (including > 2^53 and the extremes, which must
    // survive JSON as exact u64), angles and widths; with and without fill colours.
    let fills = [
        UpFillStyle::Solid, UpFillStyle::Hachure, UpFillStyle::ZigZag, UpFillStyle::ZigZagLine,
        UpFillStyle::Crosshatch, UpFillStyle::Dots, UpFillStyle::Dashed,
    ];
    let seeds: [Option<u64>; 8] = [
        None, Some(0), Some(7), Some((1u64 << 53) + 1), Some((1u64 << 53) - 1),
        Some(0x8000_0000_0000_0001), Some(0x0123_4567_89ab_cdef), Some(u64::MAX),
    ];
    for &ufs in &fills {
        for &seed in &seeds {
            for &angle in &[-0.715585, 0.0, 1.2, -3.1] {
                let up = UpStyle::Rough(UpRough {
                    stroke_color: Some(UpColor::BLACK),
                    stroke_width: 2.4,
                    fill_color: Some(UpColor::new(0.2, 0.5, 0.8, 0.6)),
                    fill_style: ufs,
                    hachure_angle: angle,
                    seed,
                });
                let json = roundtrip::<UpStyle, InkStyle>(&format!("rough {ufs:?} {seed:?} {angle}"), &up);
                // The exact seed text must survive JSON: > 2^53 values lose precision if
                // they went through an f64.
                if let Some(s) = seed {
                    assert!(
                        json.contains(&format!("\"seed\":{s}")),
                        "seed {s} not written exactly: {json}"
                    );
                }
                cases += 1;
            }
        }
    }
    // Textured options: every distribution, seeds, density, width and curve.
    let distrs = [
        UpDistr::Uniform, UpDistr::Normal, UpDistr::Exponential, UpDistr::ReverseExponential,
    ];
    for &ud in &distrs {
        for &seed in &seeds {
            for &uk in &[UpCurve::Const, UpCurve::Linear, UpCurve::Pow3] {
                for density in [0.1, 5.0, 100.0] {
                    let up = UpStyle::Textured(UpTextured {
                        seed,
                        stroke_width: 6.0,
                        stroke_color: Some(UpColor::new(0.9, 0.1, 0.1, 1.0)),
                        density,
                        distribution: ud,
                        pressure_curve: uk,
                    });
                    roundtrip::<UpStyle, InkStyle>(&format!("textured {ud:?} {seed:?} {uk:?} {density}"), &up);
                    cases += 1;
                }
            }
        }
    }
    eprintln!("styles JSON roundtrip: {cases} cases");
}

#[test]
fn option_defaults_are_filled_on_missing_fields() {
    // The deserializers have `#[serde(default)]`; an old or partial file must gain the
    // same defaults in both crates.
    for json in [
        "{}",
        "{\"stroke_width\":4.0}",
        "{\"line_style\":\"dotted\"}",
        "{\"line_cap\":\"rounded\",\"pressure_curve\":\"pow2\"}",
    ] {
        let u: UpSmooth = serde_json::from_str(json).unwrap();
        let i: InkSmooth = serde_json::from_str(json).unwrap();
        same(
            &format!("smooth default fill {json}"),
            &serde_json::to_string(&u).unwrap(),
            &serde_json::to_string(&i).unwrap(),
        );
        // The inner piet stroke style is recomputed on deserialization; compare the
        // options Debug (which includes it).
        same(&format!("smooth debug {json}"), &format!("{u:?}"), &format!("{i:?}") );
    }
    for json in [
        "{}",
        "{\"seed\":9007199254740993}",
        "{\"fill_style\":\"crosshatch\",\"hachure_angle\":0.4}",
    ] {
        let u: UpRough = serde_json::from_str(json).unwrap();
        let i: InkRough = serde_json::from_str(json).unwrap();
        same(
            &format!("rough default fill {json}"),
            &serde_json::to_string(&u).unwrap(),
            &serde_json::to_string(&i).unwrap(),
        );
    }
    for json in ["{}", "{\"density\":30.0,\"distribution\":\"unnormal\"}"] {
        // "unnormal" is not a valid variant; both must reject it identically.
        let u: Result<UpTextured, _> = serde_json::from_str(json);
        let i: Result<InkTextured, _> = serde_json::from_str(json);
        same(
            &format!("textured default fill {json}"),
            &u.as_ref().ok().map(|v| serde_json::to_string(v).unwrap()),
            &i.as_ref().ok().map(|v| serde_json::to_string(v).unwrap()),
        );
    }
}

#[test]
fn constraints_transform_color_splitorder_roundtrip() {
    use std::collections::HashSet;
    let mut cases = 0;
    let mut up = UpConstraints::default();
    up.enabled = true;
    up.ratios = [rnote_compose::constraints::ConstraintRatio::Horizontal,
        rnote_compose::constraints::ConstraintRatio::OneToOne].into_iter().collect::<HashSet<_>>();
    // The `ratios` field is a HashSet, so its JSON array order is not stable across runs or
    // platforms (documented upstream behaviour). Compare the set, not the text.
    let up_json = serde_json::to_string(&up).unwrap();
    let ink: InkConstraints = serde_json::from_str(&up_json).unwrap();
    let ink_json = serde_json::to_string(&ink).unwrap();
    let (ua, ia): (serde_json::Value, serde_json::Value) =
        (serde_json::from_str(&up_json).unwrap(), serde_json::from_str(&ink_json).unwrap());
    let mut ua_set: Vec<String> = ua["ratios"].as_array().unwrap().iter().map(|v| v.to_string()).collect();
    let mut ia_set: Vec<String> = ia["ratios"].as_array().unwrap().iter().map(|v| v.to_string()).collect();
    ua_set.sort();
    ia_set.sort();
    same("constraints ratios set", &ua_set, &ia_set);
    same("constraints enabled", &ua["enabled"], &ia["enabled"]);
    let back: UpConstraints = serde_json::from_str(&ink_json).unwrap();
    same("constraints back to upstream", &up.enabled, &back.enabled);
    same("constraints back ratios len", &up.ratios.len(), &back.ratios.len());
    cases += 1;

    let mut t = UpTransform::default();
    t.affine = na::Affine2::from_matrix_unchecked(na::Matrix3::new(
        1.5, 0.25, 12.0,
        -0.5, 0.75, -4.0,
        0.0, 0.0, 1.0,
    ));
    roundtrip::<UpTransform, InkTransform>("transform", &t);
    cases += 1;

    let c = UpColor::new(0.1, 0.2, 0.3, 0.4);
    roundtrip::<UpColor, InkColor>("color", &c);
    cases += 1;

    for o in [UpSplitOrder::RowMajor, UpSplitOrder::ColumnMajor] {
        roundtrip::<UpSplitOrder, InkSplitOrder>(&format!("splitorder {o:?}"), &o);
        cases += 1;
    }
    eprintln!("misc JSON roundtrip: {cases} cases");
}

#[test]
fn element_roundtrip_and_clamping() {
    let e = UpElement::new(na::vector![1.0, 2.0], 1.5);
    roundtrip::<UpElement, InkElement>("element pressure clamped", &e);
    let e = UpElement::new(na::vector![-3.5, 4.25], -1.0);
    roundtrip::<UpElement, InkElement>("element negative pressure", &e);
}

#[test]
fn named_snake_case_tags_match() {
    // Spot-check the serde tag spellings the .rnote format depends on.
    fn tag_of<U: Serialize, I: Serialize>(u: &U, i: &I) -> (String, String) {
        (serde_json::to_string(u).unwrap(), serde_json::to_string(i).unwrap())
    }
    let pairs: Vec<(UpShape, InkShape)> = vec![
        (
            UpShape::Rectangle(UpRect::from_corners(na::vector![0.0, 0.0], na::vector![2.0, 3.0])),
            InkShape::Rectangle(InkRect::from_corners(na::vector![0.0, 0.0], na::vector![2.0, 3.0])),
        ),
        (
            UpShape::QuadraticBezier(UpQuadBez::default()),
            InkShape::QuadraticBezier(InkQuadBez::default()),
        ),
        (
            UpShape::CubicBezier(UpCubBez::default()),
            InkShape::CubicBezier(InkCubBez::default()),
        ),
    ];
    for (u, i) in &pairs {
        let (a, b) = tag_of(u, i);
        same("shape tag", &a, &b);
    }
    // The rename keys themselves.
    let u = serde_json::to_string(&UpShape::QuadraticBezier(UpQuadBez::default())).unwrap();
    assert!(u.contains("\"quadbez\""), "{u}");
    let u = serde_json::to_string(&UpShape::Rectangle(UpRect::default())).unwrap();
    assert!(u.contains("\"rect\""), "{u}");
    let u = serde_json::to_string(&UpStyle::Smooth(UpSmooth::default())).unwrap();
    assert!(u.contains("\"smooth\""), "{u}");

    // Field names of SmoothOptions from the .rnote format (see docs/file-format.md):
    // stroke_width, stroke_color, fill_color, pressure_curve, line_style, line_cap.
    for key in ["stroke_width", "stroke_color", "fill_color", "pressure_curve", "line_style", "line_cap", "piet_stroke_style"] {
        let in_up = u.contains(key);
        let ink_json = serde_json::to_string(&InkStyle::Smooth(InkSmooth::default())).unwrap();
        assert_eq!(in_up, ink_json.contains(key), "key {key} present differently");
    }
    // More explicit: a full options object serializes identically.
    let us = UpSmooth {
        stroke_width: 3.0,
        fill_color: Some(UpColor::new(0.1, 0.8, 0.9, 0.5)),
        ..UpSmooth::default()
    };
    let is = InkSmooth {
        stroke_width: 3.0,
        fill_color: Some(InkColor::new(0.1, 0.8, 0.9, 0.5)),
        ..InkSmooth::default()
    };
    same(
        "smooth options keys",
        &serde_json::to_string(&us).unwrap(),
        &serde_json::to_string(&is).unwrap(),
    );
    let _ = InkRough::default();
    let _ = InkTextured::default();
    let _ = InkFillStyle::Solid;
    let _ = InkLineStyle::Solid;
    let _ = InkLineCap::Straight;
    let _ = InkDistr::Normal;
}
