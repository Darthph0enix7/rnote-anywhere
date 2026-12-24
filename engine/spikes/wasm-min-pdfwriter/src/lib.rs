use pdf_writer::{Content, Finish, Pdf, Rect};
use pdf_writer::Name;

#[no_mangle]
pub extern "C" fn size_probe(n: u32) -> u32 {
    let mut pdf = Pdf::new();
    let cat = pdf_writer::Ref::new(1);
    let page = pdf_writer::Ref::new(2);
    pdf.catalog(cat).pages(page);
    let content = Content::new().finish();
    pdf.stream(page, &content).finish();
    pdf.finish().len() as u32 + n
}
