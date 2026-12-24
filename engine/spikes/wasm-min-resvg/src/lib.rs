#[no_mangle]
pub extern "C" fn size_probe(n: u32) -> u32 {
    let opt = resvg::usvg::Options::default();
    let tree = resvg::usvg::Tree::from_str(
        "<svg xmlns='http://www.w3.org/2000/svg' width='64' height='64'><circle cx='32' cy='32' r='20' fill='red'/></svg>",
        &opt,
    );
    let Ok(tree) = tree else { return n };
    let mut pm = resvg::tiny_skia::Pixmap::new(64, 64).unwrap();
    resvg::render(&tree, resvg::tiny_skia::Transform::identity(), &mut pm.as_mut());
    pm.data()[0] as u32 + n
}
