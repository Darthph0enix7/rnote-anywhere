#[no_mangle]
pub extern "C" fn size_probe(n: u32) -> u32 {
    let opt = usvg::Options::default();
    usvg::Tree::from_str(
        "<svg xmlns='http://www.w3.org/2000/svg' width='64' height='64'><circle cx='32' cy='32' r='20' fill='red'/></svg>",
        &opt,
    )
    .map(|t| t.root().children().len() as u32)
    .unwrap_or(n)
}
