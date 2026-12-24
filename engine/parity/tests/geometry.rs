//! Group 3: shapes and pen paths — bounds, hitboxes, composed bounds, and the three
//! transforms.
//!
//! Both crates are given identical values built from a shared definition. Every float is
//! compared by its exact bits.

mod common;

use common::{Rng, same};
use ink_compose::penpath::{Element as InkElement, PenPath as InkPenPath, Segment as InkSegment};
use ink_compose::shapes::{
    Arrow as InkArrow, CubicBezier as InkCubBes, Ellipse as InkEllipse, Line as InkLine,
    Polygon as InkPolygon, Polyline as InkPolyline, QuadraticBezier as InkQuadBez,
    Rectangle as InkRect, Shapeable as InkShapeable,
};
use ink_compose::style::rough::roughoptions::FillStyle as InkFillStyle;
use ink_compose::style::rough::RoughOptions as InkRough;
use ink_compose::style::smooth::SmoothOptions as InkSmooth;
use ink_compose::style::textured::TexturedDotsDistribution as InkDistr;
use ink_compose::style::textured::TexturedOptions as InkTextured;
use ink_compose::style::Composer as InkComposer;
use ink_compose::style::Style as InkStyle;
use ink_compose::transform::Transformable as InkTransformable;
use ink_compose::{Shape as InkShape, Transform as InkTransform};
use nalgebra as na;
extern crate parry2d_f64 as p2d;
use rnote_compose::penpath::{Element as UpElement, PenPath as UpPenPath, Segment as UpSegment};
use rnote_compose::shapes::{
    Arrow as UpArrow, CubicBezier as UpCubBez, Ellipse as UpEllipse, Line as UpLine,
    Polygon as UpPolygon, Polyline as UpPolyline, QuadraticBezier as UpQuadBez,
    Rectangle as UpRect, Shapeable as UpShapeable,
};
use rnote_compose::style::rough::roughoptions::FillStyle as UpFillStyle;
use rnote_compose::style::rough::RoughOptions as UpRough;
use rnote_compose::style::smooth::SmoothOptions as UpSmooth;
use rnote_compose::style::textured::TexturedDotsDistribution as UpDistr;
use rnote_compose::style::textured::TexturedOptions as UpTextured;
use rnote_compose::style::Composer as UpComposer;
use rnote_compose::style::Style as UpStyle;
use rnote_compose::transform::Transformable as UpTransformable;
use rnote_compose::{Shape as UpShape, Transform as UpTransform};

/// Shared data for one shape: the numbers are generated once and used to build both
/// crates' structs.
#[derive(Clone, Debug)]
enum S {
    Line { start: [f64; 2], end: [f64; 2] },
    Arrow { start: [f64; 2], tip: [f64; 2] },
    Rect { start: [f64; 2], end: [f64; 2], angle: f64, center: [f64; 2] },
    Ellipse { radii: [f64; 2], angle: f64, center: [f64; 2] },
    QuadBez { start: [f64; 2], cp: [f64; 2], end: [f64; 2] },
    CubBez { start: [f64; 2], cp1: [f64; 2], cp2: [f64; 2], end: [f64; 2] },
    Polyline { start: [f64; 2], path: Vec<[f64; 2]> },
    Polygon { start: [f64; 2], path: Vec<[f64; 2]> },
}

fn v2(a: [f64; 2]) -> na::Vector2<f64> {
    na::vector![a[0], a[1]]
}

fn up_shape(s: &S) -> UpShape {
    match s {
        S::Line { start, end } => UpShape::Line(UpLine { start: v2(*start), end: v2(*end) }),
        S::Arrow { start, tip } => UpShape::Arrow(UpArrow { start: v2(*start), tip: v2(*tip) }),
        S::Rect { start, end, angle, center } => {
            let rect = rect_up(*start, *end);
            let mut t = UpTransform::new_w_isometry(na::Isometry2::new(v2(*center), 0.0));
            t.rotate(*angle, na::point![v2(*center)[0], v2(*center)[1]]);
            UpShape::Rectangle(UpRect { transform: t, ..rect })
        }
        S::Ellipse { radii, angle, center } => {
            let mut t = UpTransform::new_w_isometry(na::Isometry2::new(v2(*center), 0.0));
            t.rotate(*angle, na::point![v2(*center)[0], v2(*center)[1]]);
            UpShape::Ellipse(UpEllipse { radii: v2(*radii), transform: t })
        }
        S::QuadBez { start, cp, end } => UpShape::QuadraticBezier(UpQuadBez {
            start: v2(*start), cp: v2(*cp), end: v2(*end),
        }),
        S::CubBez { start, cp1, cp2, end } => UpShape::CubicBezier(UpCubBez {
            start: v2(*start), cp1: v2(*cp1), cp2: v2(*cp2), end: v2(*end),
        }),
        S::Polyline { start, path } => UpShape::Polyline(UpPolyline {
            start: v2(*start), path: path.iter().map(|p| v2(*p)).collect(),
        }),
        S::Polygon { start, path } => UpShape::Polygon(UpPolygon {
            start: v2(*start), path: path.iter().map(|p| v2(*p)).collect(),
        }),
    }
}

fn ink_shape(s: &S) -> InkShape {
    match s {
        S::Line { start, end } => InkShape::Line(InkLine { start: v2(*start), end: v2(*end) }),
        S::Arrow { start, tip } => InkShape::Arrow(InkArrow { start: v2(*start), tip: v2(*tip) }),
        S::Rect { start, end, angle, center } => {
            let rect = rect_ink(*start, *end);
            let mut t = InkTransform::new_w_isometry(na::Isometry2::new(v2(*center), 0.0));
            t.rotate(*angle, na::point![v2(*center)[0], v2(*center)[1]]);
            InkShape::Rectangle(InkRect { transform: t, ..rect })
        }
        S::Ellipse { radii, angle, center } => {
            let mut t = InkTransform::new_w_isometry(na::Isometry2::new(v2(*center), 0.0));
            t.rotate(*angle, na::point![v2(*center)[0], v2(*center)[1]]);
            InkShape::Ellipse(InkEllipse { radii: v2(*radii), transform: t })
        }
        S::QuadBez { start, cp, end } => InkShape::QuadraticBezier(InkQuadBez {
            start: v2(*start), cp: v2(*cp), end: v2(*end),
        }),
        S::CubBez { start, cp1, cp2, end } => InkShape::CubicBezier(InkCubBes {
            start: v2(*start), cp1: v2(*cp1), cp2: v2(*cp2), end: v2(*end),
        }),
        S::Polyline { start, path } => InkShape::Polyline(InkPolyline {
            start: v2(*start), path: path.iter().map(|p| v2(*p)).collect(),
        }),
        S::Polygon { start, path } => InkShape::Polygon(InkPolygon {
            start: v2(*start), path: path.iter().map(|p| v2(*p)).collect(),
        }),
    }
}

fn rect_up(first: [f64; 2], second: [f64; 2]) -> UpRect {
    UpRect::from_corners(v2(first), v2(second))
}

fn rect_ink(first: [f64; 2], second: [f64; 2]) -> InkRect {
    InkRect::from_corners(v2(first), v2(second))
}

fn shape_of(which: &str, rng: &mut Rng) -> S {
    let p = |rng: &mut Rng| [rng.f64(-150.0, 150.0), rng.f64(-150.0, 150.0)];
    match which {
        "line" => S::Line { start: p(rng), end: p(rng) },
        "arrow" => S::Arrow { start: p(rng), tip: p(rng) },
        "rect" => {
            let a = p(rng);
            let b = [a[0] + rng.f64(-60.0, 60.0), a[1] + rng.f64(-60.0, 60.0)];
            S::Rect { start: a, end: b, angle: rng.f64(-3.2, 3.2), center: p(rng) }
        }
        "ellipse" => S::Ellipse {
            radii: [rng.f64(1.0, 70.0), rng.f64(1.0, 70.0)],
            angle: rng.f64(-3.2, 3.2),
            center: p(rng),
        },
        "quadbez" => S::QuadBez { start: p(rng), cp: p(rng), end: p(rng) },
        "cubbez" => S::CubBez { start: p(rng), cp1: p(rng), cp2: p(rng), end: p(rng) },
        "polyline" => {
            let start = p(rng);
            let n = rng.range(0, 6) as usize;
            S::Polyline { start, path: (0..n).map(|_| p(rng)).collect() }
        }
        _ => {
            let start = p(rng);
            let n = rng.range(0, 6) as usize;
            S::Polygon { start, path: (0..n).map(|_| p(rng)).collect() }
        }
    }
}

fn up_smooth() -> UpStyle {
    UpStyle::Smooth(UpSmooth { stroke_width: 3.0, ..UpSmooth::default() })
}
fn ink_smooth() -> InkStyle {
    InkStyle::Smooth(InkSmooth { stroke_width: 3.0, ..InkSmooth::default() })
}

fn up_rough() -> UpStyle {
    UpStyle::Rough(UpRough {
        fill_color: Some(rnote_compose::Color::RED),
        fill_style: UpFillStyle::Hachure,
        seed: Some(7),
        ..UpRough::default()
    })
}
fn ink_rough() -> InkStyle {
    InkStyle::Rough(InkRough {
        fill_color: Some(ink_compose::Color::RED),
        fill_style: InkFillStyle::Hachure,
        seed: Some(7),
        ..InkRough::default()
    })
}

fn up_textured() -> UpStyle {
    UpStyle::Textured(UpTextured { seed: Some(11), ..UpTextured::default() })
}
fn ink_textured() -> InkStyle {
    InkStyle::Textured(InkTextured { seed: Some(11), ..InkTextured::default() })
}

fn same_aabb(what: &str, up: &p2d::bounding_volume::Aabb, ink: &p2d::bounding_volume::Aabb) {
    same(what, &format!("{up:?}"), &format!("{ink:?}"));
    for i in 0..2 {
        common::same_f64(&format!("{what} mins[{i}]"), up.mins[i], ink.mins[i]);
        common::same_f64(&format!("{what} maxs[{i}]"), up.maxs[i], ink.maxs[i]);
    }
}

fn same_aabbs(what: &str, up: &[p2d::bounding_volume::Aabb], ink: &[p2d::bounding_volume::Aabb]) {
    assert_eq!(up.len(), ink.len(), "{what}: hitbox count differs");
    for (i, (a, b)) in up.iter().zip(ink.iter()).enumerate() {
        same_aabb(&format!("{what}[{i}]"), a, b);
    }
}

/// Compare bounds, hitboxes, outline path, and the composed bounds for the three styles.
fn compare_geometry(what: &str, up: &UpShape, ink: &InkShape, textured_ok: bool) {
    use kurbo::Shape;

    // Bounds and hitboxes.
    same_aabb(&format!("{what} bounds"), &up.bounds(), &ink.bounds());
    same_aabbs(&format!("{what} hitboxes"), &up.hitboxes(), &ink.hitboxes());

    // The outline path: a plain path type, Debug prints the elements in order.
    let a = up.outline_path();
    let b = ink.outline_path();
    same(&format!("{what} outline_path"), &format!("{a:?}"), &format!("{b:?}"));
    // Its geometry too, as kurbo computes it.
    same(
        &format!("{what} outline bounding_box"),
        &format!("{:?}", a.bounding_box()),
        &format!("{:?}", b.bounding_box()),
    );
    same(
        &format!("{what} outline area"),
        &format!("{:?}", a.area()),
        &format!("{:?}", b.area()),
    );

    // Composed bounds for the styles this shape supports.
    // Textured style for shapes other than lines is `unimplemented!()` upstream.
    for (label, ustyle, istyle) in [
        ("smooth", up_smooth(), ink_smooth()),
        ("rough", up_rough(), ink_rough()),
    ] {
        same_aabb(
            &format!("{what} {label} composed_bounds"),
            &up.composed_bounds(&ustyle),
            &ink.composed_bounds(&istyle),
        );
    }
    if textured_ok {
        same_aabb(
            &format!("{what} textured composed_bounds"),
            &up.composed_bounds(&up_textured()),
            &ink.composed_bounds(&ink_textured()),
        );
    }
}

fn all_shapes() -> Vec<(&'static str, bool)> {
    vec![
        ("line", true),
        ("arrow", false),
        ("rect", false),
        ("ellipse", false),
        ("quadbez", false),
        ("cubbez", false),
        ("polyline", false),
        ("polygon", false),
    ]
}

#[test]
fn shape_bounds_hitboxes_and_outline_paths_match() {
    let mut rng = Rng::new(0x9e3779b97f4a7c15);
    let mut cases = 0usize;
    for (name, textured_ok) in all_shapes() {
        for i in 0..40 {
            let s = shape_of(name, &mut rng);
            let up = up_shape(&s);
            let ink = ink_shape(&s);
            let what = format!("{name} #{i}");
            compare_geometry(&what, &up, &ink, textured_ok);
            cases += 1;
        }
    }
    eprintln!("shapes: {cases} generated cases compared for bounds, hitboxes, outline, composed bounds");
}

#[test]
fn translate_matches() {
    let mut rng = Rng::new(0x1234_abcd_9876_5432);
    let mut cases = 0;
    for (name, textured_ok) in all_shapes() {
        for i in 0..12 {
            let s = shape_of(name, &mut rng);
            let mut up = up_shape(&s);
            let mut ink = ink_shape(&s);
            let offset = [rng.f64(-100.0, 100.0), rng.f64(-100.0, 100.0)];
            up.translate(v2(offset));
            ink.translate(v2(offset));
            let what = format!("{name} translate #{i}");
            compare_geometry(&what, &up, &ink, textured_ok);
            cases += 1;
        }
    }
    eprintln!("translate: {cases} cases");
}

#[test]
fn rotate_matches() {
    let mut rng = Rng::new(0xdead_beef_1234_5678);
    let mut cases = 0;
    for (name, textured_ok) in all_shapes() {
        for i in 0..12 {
            let s = shape_of(name, &mut rng);
            let mut up = up_shape(&s);
            let mut ink = ink_shape(&s);
            let angle = rng.f64(-std::f64::consts::PI, std::f64::consts::PI);
            let center = na::point![rng.f64(-100.0, 100.0), rng.f64(-100.0, 100.0)];
            up.rotate(angle, center);
            ink.rotate(angle, center);
            let what = format!("{name} rotate #{i}");
            compare_geometry(&what, &up, &ink, textured_ok);
            cases += 1;
        }
    }
    eprintln!("rotate: {cases} cases");
}

#[test]
fn scale_matches() {
    let mut rng = Rng::new(0x0f0f_1234_5678_9abc);
    let mut cases = 0;
    for (name, textured_ok) in all_shapes() {
        for i in 0..12 {
            let s = shape_of(name, &mut rng);
            let mut up = up_shape(&s);
            let mut ink = ink_shape(&s);
            let scale = [rng.f64(-2.5, 2.5), rng.f64(-2.5, 2.5)];
            up.scale(v2(scale));
            ink.scale(v2(scale));
            let what = format!("{name} scale #{i}");
            compare_geometry(&what, &up, &ink, textured_ok);
            cases += 1;
        }
    }
    eprintln!("scale: {cases} cases");
}

/// Repeated scaling of a rotated rectangle and ellipse (the case named in the brief):
/// rotate the unrotated shape, then scale several times with non-uniform factors,
/// comparing bounds, hitboxes and composed bounds at each step.
#[test]
fn repeated_scaling_of_rotated_rect_and_ellipse() {
    let mut rng = Rng::new(0x7777_1111_2222_3333);
    let mut cases = 0;
    for name in ["rect", "ellipse"] {
        for i in 0..20 {
            let s = match name {
                "rect" => {
                    let a = [rng.f64(-50.0, 50.0), rng.f64(-50.0, 50.0)];
                    let b = [a[0] + rng.f64(5.0, 50.0), a[1] + rng.f64(5.0, 50.0)];
                    S::Rect { start: a, end: b, angle: 0.0, center: [0.0, 0.0] }
                }
                _ => S::Ellipse {
                    radii: [rng.f64(3.0, 50.0), rng.f64(3.0, 50.0)],
                    angle: 0.0,
                    center: [0.0, 0.0],
                },
            };
            let mut up = up_shape(&s);
            let mut ink = ink_shape(&s);
            let angle = rng.f64(0.1, 3.1);
            let center = na::point![rng.f64(-80.0, 80.0), rng.f64(-80.0, 80.0)];
            up.rotate(angle, center);
            ink.rotate(angle, center);
            compare_geometry(&format!("{name} rotated #{i}"), &up, &ink, false);
            for step in 0..6 {
                let scale = [rng.f64(0.4, 2.0), rng.f64(0.4, 2.0)];
                up.scale(v2(scale));
                ink.scale(v2(scale));
                let what = format!("{name} rotated #{i} scale step {step}");
                same_aabb(&format!("{what} bounds"), &up.bounds(), &ink.bounds());
                same_aabbs(&format!("{what} hitboxes"), &up.hitboxes(), &ink.hitboxes());
                for (label, ustyle, istyle) in [
                    ("smooth", up_smooth(), ink_smooth()),
                    ("rough", up_rough(), ink_rough()),
                ] {
                    same_aabb(
                        &format!("{what} {label} composed_bounds"),
                        &up.composed_bounds(&ustyle),
                        &ink.composed_bounds(&istyle),
                    );
                }
            }
            cases += 1;
        }
    }
    eprintln!("repeated rotated scaling: {cases} cases");
}

#[test]
fn pen_path_geometry_matches() {
    // Pen paths through the same element lists: bounds, hitboxes, outline path, and the
    // smooth/textured composed bounds. Rough pen paths are `unimplemented!()` upstream.
    let mut rng = Rng::new(0x0abc_def0_1234_5678);
    let mut cases = 0;
    for i in 0..40 {
        let n = rng.range(1, 12) as usize;
        let mut pts = Vec::new();
        let mut x = rng.f64(-100.0, 100.0);
        let mut y = rng.f64(-100.0, 100.0);
        for _ in 0..n {
            pts.push((x, y, rng.f64(0.05, 1.0)));
            x += rng.f64(-30.0, 30.0);
            y += rng.f64(-30.0, 30.0);
        }
        let up_els: Vec<UpElement> = pts.iter().map(|(x, y, p)| UpElement::new(na::vector![*x, *y], *p)).collect();
        let ink_els: Vec<InkElement> = pts.iter().map(|(x, y, p)| InkElement::new(na::vector![*x, *y], *p)).collect();
        let up = UpPenPath::try_from_elements(up_els.clone()).unwrap();
        let ink = InkPenPath::try_from_elements(ink_els.clone()).unwrap();
        let what = format!("penpath #{i}");
        same_aabb(&format!("{what} bounds"), &up.bounds(), &ink.bounds());
        same_aabbs(&format!("{what} hitboxes"), &up.hitboxes(), &ink.hitboxes());
        same(
            &format!("{what} outline"),
            &format!("{:?}", UpShapeable::outline_path(&up)),
            &format!("{:?}", InkShapeable::outline_path(&ink)),
        );
        // also the flattened variant
        same(
            &format!("{what} flattened"),
            &format!("{:?}", up.to_kurbo_flattened(0.1)),
            &format!("{:?}", ink.to_kurbo_flattened(0.1)),
        );
        // composed bounds: smooth and textured (rough is unimplemented!()).
        same_aabb(
            &format!("{what} smooth composed_bounds"),
            &UpComposer::composed_bounds(&up, &UpSmooth::default()),
            &InkComposer::composed_bounds(&ink, &InkSmooth::default()),
        );
        same_aabb(
            &format!("{what} textured composed_bounds"),
            &UpComposer::composed_bounds(&up, &UpTextured::default()),
            &InkComposer::composed_bounds(&ink, &InkTextured::default()),
        );
        cases += 1;
    }
    // A path with no segments (the single-position case).
    let up = UpPenPath::new(UpElement::new(na::vector![5.0, 6.0], 0.5));
    let ink = InkPenPath::new(InkElement::new(na::vector![5.0, 6.0], 0.5));
    same_aabb("single element bounds", &up.bounds(), &ink.bounds());
    same_aabbs("single element hitboxes", &up.hitboxes(), &ink.hitboxes());
    eprintln!("pen paths: {cases} generated cases + 1 single element");
}

/// A hand-built pen path with all three segment kinds, included in the geometry checks and
/// transforms.
fn mixed_pen_path() -> (UpPenPath, InkPenPath) {
    let up = UpPenPath::new_w_segments(
        UpElement::new(na::vector![0.0, 0.0], 0.3),
        [
            UpSegment::LineTo { end: UpElement::new(na::vector![10.0, 4.0], 0.5) },
            UpSegment::QuadBezTo {
                cp: na::vector![20.0, 18.0],
                end: UpElement::new(na::vector![30.0, 6.0], 0.7),
            },
            UpSegment::CubBezTo {
                cp1: na::vector![40.0, -5.0],
                cp2: na::vector![45.0, 25.0],
                end: UpElement::new(na::vector![55.0, 10.0], 0.9),
            },
        ],
    );
    let ink = InkPenPath::new_w_segments(
        InkElement::new(na::vector![0.0, 0.0], 0.3),
        [
            InkSegment::LineTo { end: InkElement::new(na::vector![10.0, 4.0], 0.5) },
            InkSegment::QuadBezTo {
                cp: na::vector![20.0, 18.0],
                end: InkElement::new(na::vector![30.0, 6.0], 0.7),
            },
            InkSegment::CubBezTo {
                cp1: na::vector![40.0, -5.0],
                cp2: na::vector![45.0, 25.0],
                end: InkElement::new(na::vector![55.0, 10.0], 0.9),
            },
        ],
    );
    (up, ink)
}

#[test]
fn pen_path_transforms_match() {
    let (mut up, mut ink) = mixed_pen_path();
    same_aabb("mixed bounds", &up.bounds(), &ink.bounds());
    same(
        "mixed segments serialized",
        &serde_json::to_string(&up).unwrap(),
        &serde_json::to_string(&ink).unwrap(),
    );
    up.translate(na::vector![3.0, -7.0]);
    ink.translate(na::vector![3.0, -7.0]);
    same(
        "mixed after translate",
        &serde_json::to_string(&up).unwrap(),
        &serde_json::to_string(&ink).unwrap(),
    );
    same_aabb("mixed translated bounds", &up.bounds(), &ink.bounds());
    up.rotate(0.7, na::point![10.0, 20.0]);
    ink.rotate(0.7, na::point![10.0, 20.0]);
    same(
        "mixed after rotate",
        &serde_json::to_string(&up).unwrap(),
        &serde_json::to_string(&ink).unwrap(),
    );
    up.scale(na::vector![1.3, 0.7]);
    ink.scale(na::vector![1.3, 0.7]);
    same(
        "mixed after scale",
        &serde_json::to_string(&up).unwrap(),
        &serde_json::to_string(&ink).unwrap(),
    );
    same_aabb("mixed scaled hitboxes", &up.bounds(), &ink.bounds());
    same_aabbs("mixed scaled hitboxes list", &up.hitboxes(), &ink.hitboxes());
}

#[test]
fn hit_test_matches() {
    // PenPath::hittest over a grid of dice boxes, with and without loosening.
    let (up, ink) = mixed_pen_path();
    let mut cases = 0;
    for ix in -2..12 {
        for iy in -2..8 {
            for &loosen in &[0.0, 1.5] {
                let c = na::point![ix as f64 * 7.0 - 5.0, iy as f64 * 5.0 - 4.0];
                let hit = p2d::bounding_volume::Aabb::new(c, na::point![c.x + 6.0, c.y + 4.0]);
                same(
                    &format!("hittest ({ix},{iy}) loosen {loosen}"),
                    &up.hittest(&hit, loosen),
                    &ink.hittest(&hit, loosen),
                );
                cases += 1;
            }
        }
    }
    eprintln!("pen path hittest: {cases} queries");
}

#[test]
fn rectangle_helpers_match() {
    // from_corners, from_p2d_aabb, outline_lines, and composed bounds helpers on shapes.
    let mut rng = Rng::new(0x4242_4242);
    for i in 0..30 {
        let a = [rng.f64(-100.0, 100.0), rng.f64(-100.0, 100.0)];
        let b = [rng.f64(-100.0, 100.0), rng.f64(-100.0, 100.0)];
        same(
            &format!("from_corners #{i}"),
            &serde_json::to_string(&rect_up(a, b)).unwrap(),
            &serde_json::to_string(&rect_ink(a, b)).unwrap(),
        );
        let lo = na::point![a[0].min(b[0]), a[1].min(b[1])];
        let hi = na::point![a[0].max(b[0]), a[1].max(b[1])];
        let aabb = p2d::bounding_volume::Aabb::new(lo, hi);
        same(
            &format!("from_p2d_aabb #{i}"),
            &serde_json::to_string(&UpRect::from_p2d_aabb(aabb)).unwrap(),
            &serde_json::to_string(&InkRect::from_p2d_aabb(aabb)).unwrap(),
        );
        let up = UpShape::Rectangle(rect_up(a, b));
        let ink = InkShape::Rectangle(rect_ink(a, b));
        same_aabbs(&format!("rect #{i} hitboxes"), &up.hitboxes(), &ink.hitboxes());
        // internal_compute_bounds via Arrow
        let arrow_s = S::Arrow { start: a, tip: b };
        let (ua, ia) = match (up_shape(&arrow_s), ink_shape(&arrow_s)) {
            (UpShape::Arrow(x), InkShape::Arrow(y)) => (x, y),
            _ => unreachable!(),
        };
        for sw in [None, Some(0.0), Some(1.5), Some(8.0)] {
            same_aabb(
                &format!("arrow internal_compute_bounds #{i} {sw:?}"),
                &ua.internal_compute_bounds(sw),
                &ia.internal_compute_bounds(sw),
            );
        }
    }
    eprintln!("rectangle helpers: 30 cases");
}

// Silence unused-import warnings for the style types pulled in for the Composer calls.
#[allow(dead_code)]
fn _unused(_: InkStyle, _: UpStyle, _: InkDistr, _: UpDistr) {}
