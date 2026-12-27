//! Import and export, for background threads. Errors the user can do something about start with a
//! code and a colon, like in ink-web-transfer.

use crate::convert::*;
use crate::native;
use anyhow::{Context, anyhow};
use ink_engine::Engine;
use ink_engine::engine::StrokeContent;
use ink_pdf::{PageLayoutPrefs, PageSpacing, PdfDocument, PdfError};
use ink_transfer::export::{self, DocPrefs, Exported, PagePrefs};
use jni::JNIEnv;
use jni::objects::{JByteArray, JString, JValue};
use jni::sys::{jdoubleArray, jint, jlong, jobject};
use parry2d_f64::bounding_volume::Aabb;
use serde::Deserialize;

struct Exporter {
    engine: Engine,
    pages: Vec<Aabb>,
}

fn damaged(e: anyhow::Error) -> anyhow::Error {
    anyhow!("damaged: {e:#}")
}

fn output(env: &mut JNIEnv, file: &[u8], problems: &[String]) -> anyhow::Result<jobject> {
    let file = env.byte_array_from_slice(file)?;
    let problems = string_array(env, problems)?;
    let args = [JValue::Object(&file), JValue::Object(&problems)];
    Ok(env
        .new_object(
            "com/rnote/android/engine/Output",
            "([B[Ljava/lang/String;)V",
            &args,
        )?
        .into_raw())
}

fn exported(env: &mut JNIEnv, e: Exported) -> anyhow::Result<jobject> {
    output(env, &e.bytes, &e.problems)
}

fn pixels(env: &mut JNIEnv, data: &[u8], width: u32, height: u32) -> anyhow::Result<jobject> {
    let data = env.byte_array_from_slice(data)?;
    let args = [
        JValue::Object(&data),
        JValue::Int(width as i32),
        JValue::Int(height as i32),
    ];
    Ok(env
        .new_object("com/rnote/android/engine/Pixels", "([BII)V", &args)?
        .into_raw())
}

fn svg(env: &mut JNIEnv, (data, size): (String, [f64; 2])) -> anyhow::Result<jobject> {
    let data = env.new_string(data)?;
    let args = [
        JValue::Object(&data),
        JValue::Double(size[0]),
        JValue::Double(size[1]),
    ];
    Ok(env
        .new_object(
            "com/rnote/android/engine/Svg",
            "(Ljava/lang/String;DD)V",
            &args,
        )?
        .into_raw())
}

#[derive(Deserialize)]
struct PdfPrefs {
    page_width_perc: f64,
    page_spacing: Spacing,
    adjust_document: bool,
}

#[derive(Deserialize)]
#[serde(rename_all = "snake_case")]
enum Spacing {
    Continuous,
    OnePerDocumentPage,
}

fn pdf_error(e: PdfError) -> anyhow::Error {
    let code = match &e {
        PdfError::PasswordNeeded => "password-needed",
        PdfError::PasswordWrong => "password-wrong",
        PdfError::NotPdf => "not-supported",
        PdfError::BitmapTooLarge { .. } => "too-large",
        PdfError::Damaged(_) | PdfError::NoSuchPage { .. } => "damaged",
    };
    anyhow!("{code}: {e}")
}

native! {
    fn exporterCreate(env, file: JByteArray<'l>) -> jlong {
        let mut engine = Engine::default();
        let _ = engine.load_rnote(&bytes(env, &file)?)?;
        into_handle(Exporter { engine, pages: Vec::new() })
    }

    fn exporterFree(env, exporter: jlong) {
        drop(take::<Exporter>(exporter)?);
    }

    fn exportDocument(env, exporter: jlong, title: JString<'l>, prefs: JString<'l>) -> jobject {
        let (title, prefs) = (string(env, &title)?, json::<DocPrefs>(env, &prefs)?);
        let e = export::document(&borrow::<Exporter>(exporter)?.engine, &title, &prefs)?;
        exported(env, e)?
    }

    /// Choose the order of the pages. Returns their number.
    fn exporterSelectPages(env, exporter: jlong, order: JString<'l>) -> jint {
        let exporter = borrow_mut::<Exporter>(exporter)?;
        exporter.pages = exporter.engine.pages_with_content(name(env, &order)?);
        exporter.pages.len() as jint
    }

    fn exportPage(env, exporter: jlong, index: jint, prefs: JString<'l>) -> jobject {
        let exporter = borrow::<Exporter>(exporter)?;
        let prefs: PagePrefs = json(env, &prefs)?;
        let bounds = *exporter.pages.get(usize::try_from(index)?).context("there is no such page")?;
        let e = export::content(&exporter.engine.area_content(bounds), &prefs)?;
        exported(env, e)?
    }

    /// `content` is the result of `selectionForExport`.
    fn exportSelection(env, content: JString<'l>, prefs: JString<'l>) -> jobject {
        let (content, prefs) = (json::<StrokeContent>(env, &content)?, json(env, &prefs)?);
        let e = export::content(&content, &prefs)?;
        exported(env, e)?
    }

    /// Read a PNG or JPEG file.
    fn decodeImage(env, file: JByteArray<'l>) -> jobject {
        let image = ink_transfer::xopp::decode_image(&bytes(env, &file)?).map_err(damaged)?;
        pixels(env, &image.data, image.pixel_width, image.pixel_height)?
    }

    /// Simplify an SVG and give its parts unique names, as desktop Rnote stores them.
    fn normalizeSvg(env, data: JString<'l>) -> jobject {
        let data = string(env, &data)?;
        svg(env, ink_transfer::svg::normalize(&data).map_err(damaged)?)?
    }

    /// Convert a Xournal++ file to a .rnote file.
    fn importXopp(env, file: JByteArray<'l>, dpi: f64) -> jobject {
        let imported = ink_transfer::xopp::import(&bytes(env, &file)?, dpi).map_err(damaged)?;
        output(env, &imported.snapshot.save_as_rnote_bytes()?, &imported.problems)?
    }

    fn pdfOpen(env, file: JByteArray<'l>, password: JString<'l>) -> jlong {
        let password = optional_string(env, &password)?;
        into_handle(PdfDocument::open(bytes(env, &file)?, password.as_deref()).map_err(pdf_error)?)
    }

    fn pdfFree(env, pdf: jlong) {
        drop(take::<PdfDocument>(pdf)?);
    }

    fn pdfPageCount(env, pdf: jlong) -> jint {
        borrow::<PdfDocument>(pdf)?.page_count() as jint
    }

    /// Where the pages from `first` up to, but not including `last` go. Five numbers for each: page,
    /// x, y, width, height.
    fn pdfPlace(env, pdf: jlong, prefs: JString<'l>, first: jint, last: jint, x: f64, y: f64, width: f64, height: f64) -> jdoubleArray {
        let prefs: PdfPrefs = json(env, &prefs)?;
        let layout = PageLayoutPrefs {
            page_width_perc: prefs.page_width_perc.clamp(1.0, 100.0),
            page_spacing: match prefs.page_spacing {
                Spacing::Continuous => PageSpacing::Continuous,
                Spacing::OnePerDocumentPage => PageSpacing::OnePerDocumentPage,
            },
            adjust_document: prefs.adjust_document,
        };
        let range = usize::try_from(first)?..usize::try_from(last)?;
        let sizes = borrow::<PdfDocument>(pdf)?.page_sizes();
        let rects = ink_pdf::page_rects(sizes, Some(range), (x, y), (width, height), &layout, None);
        let numbers: Vec<f64> = rects.iter().flat_map(|r| [r.page as f64, r.x, r.y, r.width, r.height]).collect();
        to_doubles(env, &numbers)?
    }

    fn pdfPageSvg(env, pdf: jlong, index: jint) -> jobject {
        let page = borrow::<PdfDocument>(pdf)?.page_svg(usize::try_from(index)?).map_err(pdf_error)?;
        svg(env, ink_transfer::svg::normalize_pdf_page(&page).map_err(damaged)?)?
    }

    /// `scale` is in pixels per document unit for a page that gets the given width.
    fn pdfPageBitmap(env, pdf: jlong, index: jint, width: f64, scale: f64) -> jobject {
        let (pdf, index) = (borrow::<PdfDocument>(pdf)?, usize::try_from(index)?);
        let size = pdf.page_size(index).map_err(pdf_error)?;
        let bitmap = pdf.page_rgba(index, scale.clamp(0.1, 10.0) * width / size.width).map_err(pdf_error)?;
        pixels(env, &bitmap.data, bitmap.width, bitmap.height)?
    }
}
