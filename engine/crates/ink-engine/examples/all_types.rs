//! Writes a document with every stroke type, shape, fill and a set of transforms.
//!
//! The upstream fixtures contain no rotated or sheared strokes and few styles.

use ink_compose::penpath::Element;
use ink_compose::shapes::{Arrow, Ellipse, Line, Rectangle, Shape};
use ink_compose::style::rough::RoughOptions;
use ink_compose::style::rough::roughoptions::FillStyle;
use ink_compose::style::smooth::SmoothOptions;
use ink_compose::style::textured::TexturedOptions;
use ink_compose::transform::Transformable;
use ink_compose::{Color, PenPath, Style};
use ink_engine::Engine;
use ink_engine::image::{Image, ImageBytes};
use ink_engine::strokes::textstroke::TextStyle;
use ink_engine::strokes::{
    BitmapImage, BrushStroke, BrushTexture, ShapeStroke, Stroke, TextStroke, VectorImage,
};
use nalgebra::{point, vector};
use parry2d_f64::bounding_volume::Aabb;

const BLUE: Color = Color {
    r: 0.1,
    g: 0.3,
    b: 0.8,
    a: 0.5,
};

fn rect(x: f64, y: f64, w: f64, h: f64) -> Rectangle {
    Rectangle::from_p2d_aabb(Aabb::new(point![x, y], point![x + w, y + h]))
}

fn main() -> anyhow::Result<()> {
    let output = std::env::args()
        .nth(1)
        .ok_or_else(|| anyhow::anyhow!("usage: all_types <output.rnote>"))?;
    let mut engine = Engine::default();
    let mut add = |mut stroke: Stroke, turn: f64| {
        use ink_compose::shapes::Shapeable;
        if turn != 0.0 {
            let center = stroke.bounds().center();
            stroke.rotate(turn, center);
            // Scaling a rotated stroke unevenly shears it
            stroke.translate(-center.coords);
            stroke.scale(vector![1.3, 0.8]);
            stroke.translate(center.coords);
        }
        engine.store.insert_stroke(stroke, None);
    };

    let fills = [
        FillStyle::Solid,
        FillStyle::Hachure,
        FillStyle::ZigZag,
        FillStyle::ZigZagLine,
        FillStyle::Crosshatch,
        FillStyle::Dots,
        FillStyle::Dashed,
    ];
    for (i, fill_style) in fills.into_iter().enumerate() {
        let mut options = RoughOptions::default();
        options.fill_style = fill_style;
        options.fill_color = Some(BLUE);
        options.seed = Some(u64::MAX - i as u64);
        let shape = Shape::Rectangle(rect(60.0 + 145.0 * i as f64, 60.0, 110.0, 90.0));
        add(
            ShapeStroke::new(shape, Style::Rough(options)).into_stroke(),
            0.0,
        );
    }

    let mut smooth = SmoothOptions::default();
    smooth.stroke_width = 4.0;
    smooth.fill_color = Some(BLUE);
    smooth.update_piet_stroke_style();
    let shapes = [
        Shape::Rectangle(rect(80.0, 240.0, 140.0, 80.0)),
        Shape::Ellipse(Ellipse {
            radii: vector![70.0, 40.0],
            transform: rect(300.0, 240.0, 140.0, 80.0).transform,
        }),
        Shape::Line(Line {
            start: vector![540.0, 240.0],
            end: vector![660.0, 320.0],
        }),
        Shape::Arrow(Arrow::new(vector![740.0, 320.0], vector![880.0, 240.0])),
    ];
    for shape in shapes {
        add(
            ShapeStroke::new(shape, Style::Smooth(smooth.clone())).into_stroke(),
            0.5,
        );
    }

    let wave = |y: f64| {
        PenPath::try_from_elements((0..90).map(|i| {
            let x = f64::from(i) * 10.0;
            Element::new(
                vector![80.0 + x, y + 30.0 * (x / 60.0).sin()],
                0.3 + 0.6 * (x / 900.0),
            )
        }))
        .expect("the path has points")
    };
    let mut textured = TexturedOptions::default();
    textured.seed = Some(1 << 60);
    textured.stroke_width = 14.0;
    smooth.stroke_color = Some(BLUE);
    smooth.stroke_width = 20.0;
    add(
        Stroke::BrushStroke(BrushStroke::from_penpath(
            wave(450.0),
            Style::Smooth(smooth),
        )),
        0.0,
    );
    add(
        Stroke::BrushStroke(BrushStroke::from_penpath(
            wave(550.0),
            Style::Textured(textured.clone()),
        )),
        0.0,
    );
    add(
        Stroke::BrushStroke(
            BrushStroke::from_penpath(wave(650.0), Style::Textured(textured))
                .with_texture(BrushTexture::Bristles),
        ),
        0.0,
    );

    // Half transparent on the left, opaque on the right, premultiplied
    let pixels = (0..64 * 32)
        .flat_map(|i| {
            if i % 64 < 32 {
                [100, 0, 28, 128]
            } else {
                [0, 160, 60, 255]
            }
        })
        .collect();
    let rectangle = rect(80.0, 780.0, 256.0, 128.0);
    let image = Image {
        data: ImageBytes::new(pixels),
        rect: rectangle.clone(),
        pixel_width: 64,
        pixel_height: 32,
        ..Default::default()
    };
    add(Stroke::BitmapImage(BitmapImage { image, rectangle }), 0.4);
    add(
        Stroke::VectorImage(VectorImage {
            svg_data: "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"100\" height=\"50\"><rect width=\"100\" height=\"50\" fill=\"#fc0\"/><circle cx=\"25\" cy=\"25\" r=\"20\" fill=\"#06c\"/></svg>".into(),
            intrinsic_size: vector![100.0, 50.0],
            rectangle: rect(480.0, 780.0, 240.0, 120.0),
        }),
        0.4,
    );
    let mut style = TextStyle::default();
    style.set_max_width(Some(400.0));
    add(
        Stroke::TextStroke(TextStroke::new(
            "Grüße, 你好 🙂".into(),
            vector![80.0, 1000.0],
            style,
        )),
        0.2,
    );
    std::fs::write(output, engine.take_snapshot().save_as_rnote_bytes()?)?;
    Ok(())
}

trait IntoStroke {
    fn into_stroke(self) -> Stroke;
}

impl IntoStroke for ShapeStroke {
    fn into_stroke(self) -> Stroke {
        Stroke::ShapeStroke(self)
    }
}
