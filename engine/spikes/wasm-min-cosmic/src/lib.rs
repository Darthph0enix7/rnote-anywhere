use cosmic_text::{Attrs, Buffer, FontSystem, Metrics, Shaping, Wrap};

// No embedded font: 64 zero bytes so the code path is kept without inflating the size.
static FONT: &[u8] = &[0u8; 64];

#[no_mangle]
pub extern "C" fn size_probe(n: u32) -> u32 {
    let mut db = fontdb::Database::new();
    db.load_font_data(FONT.to_vec());
    let mut fs = FontSystem::new_with_locale_and_db("en-US".to_string(), db);
    let mut buffer = Buffer::new_empty(Metrics::relative(16.0, 1.0));
    buffer.set_text("Hello spike", &Attrs::new(), Shaping::Advanced, None);
    buffer.set_wrap(Wrap::WordOrGlyph);
    buffer.set_size(Some(100.0), None);
    buffer.shape_until_scroll(&mut fs, false);
    buffer.layout_runs().count() as u32 + n
}
