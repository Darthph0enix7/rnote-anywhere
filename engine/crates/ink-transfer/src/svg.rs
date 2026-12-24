//! Preparation of SVG files for storing them in a document.

// Imports
use anyhow::Context;

/// Simplify an SVG. Returns it together with its size.
///
/// Names inside of it get a random prefix, because an export can contain many SVGs in one file.
pub fn normalize(svg: &str) -> anyhow::Result<(String, [f64; 2])> {
    let tree = usvg::Tree::from_str(svg, &crate::fonts::for_svg().options())
        .context("the SVG can not be read")?;
    let size = [
        f64::from(tree.size().width()),
        f64::from(tree.size().height()),
    ];
    let options = usvg::WriteOptions {
        id_prefix: Some(ink_compose::utils::svg_random_id_prefix()),
        preserve_text: true,
        coordinates_precision: 3,
        transforms_precision: 8,
        use_single_quote: false,
        indent: xmlwriter::Indent::None,
        attributes_indent: xmlwriter::Indent::None,
    };
    Ok((tree.to_string(&options), size))
}

/// Prepare a page of a PDF.
///
/// PDFs ask for hard pixels in enlarged images, and the converter passes that on. On a screen, where
/// pages are mostly made smaller, scans and pictures of text get jagged that way.
pub fn normalize_pdf_page(svg: &str) -> anyhow::Result<(String, [f64; 2])> {
    normalize(&svg.replace("image-rendering: pixelated", "image-rendering: smooth"))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn text_survives_with_fonts() {
        let dir = concat!(env!("CARGO_MANIFEST_DIR"), "/../ink-text/fonts/");
        let font = std::fs::read(format!("{dir}SourceSans3-Regular.ttf")).unwrap();
        crate::fonts::add(font);
        let svg = r#"<svg xmlns="http://www.w3.org/2000/svg" width="40" height="20"><text y="15" font-family="sans-serif">Word</text></svg>"#;
        assert!(normalize(svg).unwrap().0.contains("Word"));
    }

    #[test]
    fn images_of_pdf_pages_are_smooth() {
        let png = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8DwHwAFBQIAX8jx0gAAAABJRU5ErkJggg==";
        let svg = format!(
            r#"<svg xmlns="http://www.w3.org/2000/svg" width="40" height="20"><image width="9" height="9" style="image-rendering: pixelated" href="data:image/png;base64,{png}"/></svg>"#
        );
        let (page, _) = normalize_pdf_page(&svg).unwrap();
        assert!(
            page.contains("<image") && !page.contains("pixelated"),
            "{page}"
        );
    }

    #[test]
    fn size_and_names() {
        let svg = r#"<svg xmlns="http://www.w3.org/2000/svg" width="40" height="20" viewBox="0 0 80 40"><defs><linearGradient id="g"><stop stop-color="red"/><stop offset="1" stop-color="blue"/></linearGradient></defs><rect width="80" height="40" fill="url(#g)"/></svg>"#;
        let (a, size) = normalize(svg).unwrap();
        let (b, _) = normalize(svg).unwrap();
        assert_eq!(size, [40.0, 20.0]);
        assert_ne!(a, b);
        assert!(!a.contains("\"g\"") && !a.contains("(#g)"), "{a}");
        // The result can be read again
        assert_eq!(normalize(&a).unwrap().1, size);
    }

    #[test]
    fn broken_files_are_errors() {
        for svg in [
            "",
            "no svg",
            "<svg xmlns=\"http://www.w3.org/2000/svg\"><rect",
        ] {
            assert!(normalize(svg).is_err(), "{svg}");
        }
    }
}
