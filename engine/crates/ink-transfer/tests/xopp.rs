//! Reading Xournal++ files.

use ink_compose::shapes::Shapeable;
use ink_engine::strokes::Stroke;
use ink_transfer::xopp::import;
use std::io::Write;

/// One red pixel.
const PNG: &str = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8DwHwAFBQIAX8jx0gAAAABJRU5ErkJggg==";

fn document(content: &str) -> String {
    format!(
        "<?xml version=\"1.0\" standalone=\"no\"?>\n<xournal creator=\"Xournal++ 1.2\" fileversion=\"4\">\n<title>t</title>\n{content}</xournal>"
    )
}

fn page(content: &str) -> String {
    format!(
        "<page width=\"600.0\" height=\"800.0\">\n<background type=\"solid\" color=\"#ffffffff\" style=\"lined\"/>\n<layer>\n{content}</layer>\n</page>\n"
    )
}

fn gzip(text: &str) -> Vec<u8> {
    let mut encoder = flate2::write::GzEncoder::new(Vec::new(), flate2::Compression::fast());
    encoder.write_all(text.as_bytes()).unwrap();
    encoder.finish().unwrap()
}

#[test]
fn pages_strokes_images_and_text_are_converted() {
    let first = page(
        "<stroke tool=\"pen\" color=\"yellow\" width=\"2.0 1.0 2.0\">72 72 144 72 144 144</stroke>\n\
         <stroke tool=\"highlighter\" color=\"#ff0000ff\" width=\"8\">72 200 200 200</stroke>\n",
    );
    let second = page(&format!(
        "<text font=\"Sans\" size=\"12\" x=\"72\" y=\"72\" color=\"black\">a &amp; b</text>\n\
         <image left=\"72\" top=\"144\" right=\"144\" bottom=\"216\">{PNG}</image>\n"
    ));
    let imported = import(&gzip(&document(&(first + &second))), 96.0).unwrap();
    assert!(imported.problems.is_empty(), "{:?}", imported.problems);
    let format = imported.snapshot.document.config.format;
    assert_eq!(format.width(), 800.0);
    assert!((format.height() - 800.0 * 96.0 / 72.0).abs() < 1e-9);

    let strokes: Vec<_> = imported.snapshot.stroke_components.values().collect();
    assert_eq!(strokes.len(), 4);
    let Stroke::BrushStroke(pen) = strokes[0].as_ref() else {
        panic!("not a brush stroke")
    };
    let color = pen.style.stroke_color().unwrap();
    assert_eq!((color.r, color.g, color.b), (1.0, 1.0, 0.0));
    assert!((pen.style.stroke_width() - 2.0 * 96.0 / 72.0).abs() < 1e-9);
    assert_eq!(pen.path.start.pos, nalgebra::vector![96.0, 96.0]);
    assert_eq!(pen.path.start.pressure, 0.5);
    let Stroke::BrushStroke(marker) = strokes[1].as_ref() else {
        panic!("not a brush stroke")
    };
    assert_eq!(marker.style.stroke_color().unwrap().a, 0.5);

    let page_height = 800.0 * 96.0 / 72.0;
    let image = strokes
        .iter()
        .find(|s| matches!(s.as_ref(), Stroke::BitmapImage(b) if b.image.is_valid()))
        .unwrap();
    let bounds = image.bounds();
    assert!(
        (bounds.mins[1] - (page_height + 192.0)).abs() < 1e-9,
        "{bounds:?}"
    );
    assert!((bounds.extents()[0] - 96.0).abs() < 1e-9);
    let text = strokes.iter().find_map(|s| match s.as_ref() {
        Stroke::TextStroke(t) => Some(t),
        _ => None,
    });
    assert_eq!(text.unwrap().text, "a & b");
    assert_eq!(text.unwrap().text_style.font_size, 16.0);
    // The result is a document that can be saved
    assert!(imported.snapshot.save_as_rnote_bytes().is_ok());
}

#[test]
fn files_without_compression_are_read() {
    let text = document(&page(
        "<stroke tool=\"pen\" color=\"black\" width=\"1\">1 1 2 2</stroke>",
    ));
    let imported = import(text.as_bytes(), 72.0).unwrap();
    assert_eq!(imported.snapshot.stroke_components.len(), 1);
}

#[test]
fn unusable_parts_are_reported_and_the_rest_is_kept() {
    let content = page(
        "<stroke tool=\"pen\" color=\"black\" width=\"1\"></stroke>\n\
         <stroke tool=\"pen\" color=\"black\" width=\"0 0 0\">1 1 2 2 3 3</stroke>\n\
         <image left=\"1\" top=\"1\" right=\"9\" bottom=\"9\">AAAA</image>\n\
         <stroke tool=\"pen\" color=\"black\" width=\"1\">1 1 2 2</stroke>\n",
    );
    let imported = import(&gzip(&document(&content)), 96.0).unwrap();
    assert_eq!(imported.snapshot.stroke_components.len(), 1);
    assert_eq!(imported.problems.len(), 3, "{:?}", imported.problems);

    let pdf = "<page width=\"600\" height=\"800\"><background type=\"pdf\" domain=\"absolute\" filename=\"a.pdf\" pageno=\"1\"/><layer/></page>";
    let imported = import(document(pdf).as_bytes(), 96.0).unwrap();
    assert_eq!(imported.problems.len(), 1);
}

#[test]
fn broken_files_are_errors() {
    let valid = gzip(&document(&page("")));
    for bytes in [
        &b""[..],
        b"no xml",
        &valid[..valid.len() / 2],
        document("").as_bytes(),
    ] {
        assert!(import(bytes, 96.0).is_err());
    }
    assert!(import(&valid, 0.0).is_err());
    assert!(import(&valid, f64::NAN).is_err());
}

#[test]
fn an_exported_document_can_be_imported_again() {
    let source = document(&page(&format!(
        "<stroke tool=\"pen\" color=\"#112233ff\" width=\"2 1 2\">72 72 144 72 144 144</stroke>\n\
         <stroke tool=\"highlighter\" color=\"#ff0000ff\" width=\"8\">72 200 200 200</stroke>\n\
         <image left=\"72\" top=\"144\" right=\"144\" bottom=\"216\">{PNG}</image>\n"
    )));
    let first = import(source.as_bytes(), 96.0).unwrap().snapshot;
    let mut engine = ink_engine::Engine::default();
    let _ = engine.load_snapshot(first.clone());
    let (bytes, problems) = ink_transfer::xopp::export(&engine, Default::default()).unwrap();
    assert!(problems.is_empty(), "{problems:?}");
    let second = import(&bytes, 96.0).unwrap();
    assert!(second.problems.is_empty(), "{:?}", second.problems);
    let bounds = |snapshot: &ink_engine::EngineSnapshot| {
        let mut all: Vec<_> = snapshot
            .stroke_components
            .values()
            .map(|s| s.bounds())
            .collect();
        all.sort_by(|a, b| a.mins[1].total_cmp(&b.mins[1]));
        all
    };
    let (a, b) = (bounds(&first), bounds(&second.snapshot));
    assert_eq!(a.len(), b.len());
    for (a, b) in a.iter().zip(&b) {
        assert!(
            (a.mins - b.mins).norm() < 0.01 && (a.maxs - b.maxs).norm() < 0.01,
            "{a:?} {b:?}"
        );
    }
}

#[test]
fn a_picture_that_fills_a_page_is_only_exported_on_that_page() {
    let picture = |y: f64| {
        page(&format!(
            "<image left=\"0\" top=\"{y}\" right=\"600\" bottom=\"{}\">{PNG}</image>\n",
            y + 800.0
        ))
    };
    let source = document(&(picture(0.0) + &picture(0.0) + &picture(0.0)));
    let mut engine = ink_engine::Engine::default();
    let _ = engine.load_snapshot(import(source.as_bytes(), 96.0).unwrap().snapshot);
    let (bytes, _) = ink_transfer::xopp::export(&engine, Default::default()).unwrap();
    let again = import(&bytes, 96.0).unwrap().snapshot;
    assert_eq!(again.stroke_components.len(), 3);
}
