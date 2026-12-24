use krilla::geom::{PathBuilder, Point};
use krilla::page::PageSettings;
use krilla::text::{Font, TextDirection};
use krilla::Document;
use std::sync::Arc;

// No embedded font: 64 zero bytes so the code path is kept without inflating the size.
static FONT: &[u8] = &[0u8; 64];

#[no_mangle]
pub extern "C" fn size_probe(n: u32) -> u32 {
    let mut doc = Document::new();
    let Some(settings) = PageSettings::from_wh(200.0, 200.0) else { return n };
    let mut page = doc.start_page_with(settings);
    let mut surface = page.surface();
    let mut pb = PathBuilder::new();
    pb.move_to(10.0, 10.0);
    pb.cubic_to(50.0, 0.0, 90.0, 40.0, 60.0, 90.0);
    pb.close();
    if let Some(p) = pb.finish() {
        surface.draw_path(&p);
    }
    if let Some(font) = Font::new(Arc::new(FONT.to_vec()).into(), 0) {
        surface.draw_text(Point::from_xy(10.0, 120.0), font, 16.0, "Hello spike", false, TextDirection::Auto);
    }
    surface.finish();
    page.finish();
    doc.finish().map(|v| v.len() as u32).unwrap_or(n)
}
