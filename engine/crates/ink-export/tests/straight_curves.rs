//! Curves whose points all lie on one line must be drawn like lines.

use ink_export::{DrawCmd, Item, Page, PngOptions, export_png};
use kurbo::BezPath;

/// Number of dark pixels of a stroked path on a white page of 200 x 100.
fn dark_pixels(path: BezPath) -> usize {
    let mut page = Page::new(200.0, 100.0);
    page.background = Some(0xffff_ffff);
    page.push(Item::Commands(vec![DrawCmd::Stroke {
        path,
        rgba: 0x0000_00ff,
        width: 4.0,
        style: piet::StrokeStyle::new(),
    }]));
    let out = export_png(&page, &PngOptions::default()).unwrap();
    let mut reader = png::Decoder::new(std::io::Cursor::new(out.bytes))
        .read_info()
        .unwrap();
    let mut data = vec![0; reader.output_buffer_size().unwrap()];
    let info = reader.next_frame(&mut data).unwrap();
    data[..info.buffer_size()]
        .chunks_exact(info.color_type.samples())
        .filter(|p| p[0] < 128)
        .count()
}

#[test]
fn straight_curves_are_drawn_like_lines() {
    let line = {
        let mut path = BezPath::new();
        path.move_to((20.0, 50.0));
        path.line_to((180.0, 50.0));
        dark_pixels(path)
    };
    assert!(line > 500);
    // Control points in order, beyond the end, before the start, and equal to an end
    for (a, b) in [
        (60.0, 120.0),
        (60.0, 240.0),
        (-10.0, 120.0),
        (20.0, 180.0),
        (180.0, 20.0),
        (180.0, 180.0),
    ] {
        let mut path = BezPath::new();
        path.move_to((20.0, 50.0));
        path.curve_to((a, 50.0), (b, 50.0), (180.0, 50.0));
        let cubic = dark_pixels(path);
        println!("cubic {a} {b}: {cubic} of {line}");
        assert!(cubic * 10 >= line * 9, "cubic {a} {b}: {cubic} of {line}");
    }
    for a in [100.0, 240.0, -10.0, 20.0, 180.0] {
        let mut path = BezPath::new();
        path.move_to((20.0, 50.0));
        path.quad_to((a, 50.0), (180.0, 50.0));
        let quad = dark_pixels(path);
        println!("quad {a}: {quad} of {line}");
        assert!(quad * 10 >= line * 9, "quad {a}: {quad} of {line}");
    }
}

/// The curve runs past its end and comes back. All of it has to be visible.
#[test]
fn straight_curves_that_turn_back_are_drawn_completely() {
    use kurbo::Shape;
    let mut cubic = BezPath::new();
    cubic.move_to((20.0, 50.0));
    cubic.curve_to((123.5, 50.0), (192.5, 50.0), (31.5, 50.0));
    let mut quad = BezPath::new();
    quad.move_to((20.0, 50.0));
    quad.quad_to((190.0, 50.0), (31.5, 50.0));
    let mut diagonal = BezPath::new();
    diagonal.move_to((20.0, 10.0));
    diagonal.curve_to((120.0, 60.0), (190.0, 95.0), (32.0, 16.0));
    for (name, path) in [("cubic", cubic), ("quad", quad), ("diagonal", diagonal)] {
        let bounds = path.bounding_box();
        let expected = bounds.width().hypot(bounds.height()) * 4.0;
        let dark = dark_pixels(path) as f64;
        println!("turning {name}: {dark} of {expected:.0}");
        assert!(dark > expected * 0.9, "{name}: {dark} of {expected:.0}");
    }
}
