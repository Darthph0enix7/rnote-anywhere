//! Draw the matrix pages with our own renderer (ink-export, tiny-skia) at the same
//! scale and area as rnote-cli's page export: 1.8 px per document unit, one PNG per
//! page in `output/ours/`.
//!
//! Loads `output/matrix-pages.rnote` (written by `page_matrix`), builds a page of
//! recorded drawing commands per page, and rasterises it.
//!
//! Run: cargo test --manifest-path matrix/Cargo.toml --test our_pages -- --nocapture

use ink_compose::scene::Scene;
use ink_engine::EngineSnapshot;
use ink_engine::strokes::Stroke;
use ink_export::{Area, Item, Page, PngOptions};
use matrix::report;
use parry2d_f64::bounding_volume::Aabb;

const SCALE: f64 = 1.8;

#[test]
fn render_pages_with_ink_export() {
    matrix::fonts::add();
    let path = report::output_dir().join("matrix-pages.rnote");
    let bytes = std::fs::read(&path).expect("matrix-pages.rnote");
    let snapshot = EngineSnapshot::load_from_rnote_bytes(&bytes).expect("load pages");
    let pages = (snapshot.document.height.div_euclid(matrix::PAGE_H).round()) as usize;
    let pages = pages.max(1);
    let mut engine = ink_engine::Engine::default();
    let _ = engine.load_snapshot(snapshot);
    let out_dir = report::output_dir().join("ours");
    std::fs::create_dir_all(&out_dir).unwrap();

    for page in 0..pages {
        let y0 = page as f64 * matrix::PAGE_H;
        let page_bounds = Aabb::new(
            nalgebra::point![0.0, y0],
            nalgebra::point![matrix::PAGE_W, y0 + matrix::PAGE_H],
        );
        let mut scene = Scene::new();
        let mut drawn = 0;
        for key in engine
            .store
            .stroke_keys_as_rendered_intersecting_bounds(page_bounds)
        {
            match engine.store.get_stroke_ref(key).unwrap() {
                Stroke::BrushStroke(s) => {
                    s.draw(&mut scene);
                    drawn += 1;
                }
                Stroke::ShapeStroke(s) => {
                    s.draw(&mut scene);
                    drawn += 1;
                }
                Stroke::TextStroke(s) => {
                    s.draw(&mut scene);
                    drawn += 1;
                }
                _ => {}
            }
        }
        let mut page_out = Page::new(matrix::PAGE_W, matrix::PAGE_H);
        page_out.background = Some(0xffffffff);
        // Work in page coordinates: shift the page's absolute document coordinates.
        let mut cmds = vec![ink_export::DrawCmd::Transform(kurbo::Affine::translate((
            0.0, -y0,
        )))];
        cmds.extend_from_slice(scene.cmds());
        page_out.push(Item::Commands(cmds));
        let opts = PngOptions {
            scale: SCALE,
            area: Some(Area {
                x: 0.0,
                y: 0.0,
                width: matrix::PAGE_W,
                height: matrix::PAGE_H,
            }),
            fonts: Default::default(),
        };
        let out = ink_export::export_png(&page_out, &opts).expect("export page png");
        let name = format!("page {:02}.png", page + 1);
        std::fs::write(out_dir.join(&name), &out.bytes).unwrap();
        println!(
            "page {:02}: {}x{} drawn {} strokes",
            page + 1,
            out.width,
            out.height,
            drawn
        );
    }
}
