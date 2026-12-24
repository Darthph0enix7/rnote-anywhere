use parley::style::{FontFamily, StyleProperty};
use parley::{Alignment, AlignmentOptions, FontContext, LayoutContext};

// No embedded font: 64 zero bytes so the code path is kept without inflating the size.
static FONT: &[u8] = &[0u8; 64];

#[no_mangle]
pub extern "C" fn size_probe(n: u32) -> u32 {
    let mut fcx = FontContext {
        collection: parley::fontique::Collection::new(parley::fontique::CollectionOptions {
            shared: false,
            system_fonts: false,
        }),
        source_cache: Default::default(),
    };
    fcx.collection.register_fonts(parley::fontique::Blob::from(FONT.to_vec()), None);
    let mut lcx: LayoutContext<[u8; 4]> = LayoutContext::new();
    let mut b = lcx.ranged_builder(&mut fcx, "Hello spike", 1.0, false);
    b.push_default(StyleProperty::FontFamily(FontFamily::Source("Virgil 3 YOFF".into())));
    b.push_default(StyleProperty::FontSize(16.0));
    let mut layout = b.build("Hello spike");
    layout.break_all_lines(Some(100.0));
    layout.set_alignment(Alignment::Start, AlignmentOptions::default());
    layout.break_all_lines(Some(100.0));
    let w = layout.width();
    layout.lines().count() as u32 + w as u32 + n
}
