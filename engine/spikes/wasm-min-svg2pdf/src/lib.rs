#[no_mangle]
pub extern "C" fn size_probe(n: u32) -> u32 {
    let opt = svg2pdf::usvg::Options::default();
    let Ok(tree) = svg2pdf::usvg::Tree::from_str(
        "<svg xmlns='http://www.w3.org/2000/svg' width='64' height='64'><circle cx='32' cy='32' r='20' fill='red'/></svg>",
        &opt,
    ) else { return n };
    svg2pdf::to_pdf(&tree, svg2pdf::ConversionOptions::default(), svg2pdf::PageOptions::default())
        .map(|v| v.len() as u32)
        .unwrap_or(n)
}
