//! The open document. Everything here is for the main thread.

use crate::convert::*;
use crate::native;
use crate::picture::Picture;
use anyhow::Context;
use ink_compose::penevent::{KeyboardKey, ModifierKey};
use ink_compose::penpath::Element;
use ink_compose::scene::Scene;
use ink_compose::shapes::Rectangle;
use ink_compose::time::Instant;
use ink_compose::{Color, Transform};
use ink_engine::image::{Image, ImageBytes};
use ink_engine::pens::ClipboardContent;
use ink_engine::store::StrokeKey;
use ink_engine::store::chrono_comp::StrokeLayer;
use ink_engine::strokes::{BitmapImage, Stroke, VectorImage};
use ink_engine::{Engine, EngineSnapshot, PenButton, WidgetFlags, protocol};
use jni::JNIEnv;
use jni::objects::{JByteArray, JDoubleArray, JString, JValue};
use jni::sys::{
    jboolean, jbyteArray, jdoubleArray, jint, jintArray, jlong, jlongArray, jobject, jobjectArray,
    jstring,
};
use nalgebra::{point, vector};
use parry2d_f64::bounding_volume::Aabb;
use slotmap::{Key, KeyData};

const SAMPLE_LEN: usize = 4;

#[derive(Default)]
struct Session {
    engine: Engine,
    /// Pictures that are inserted with the next call of `importFinish`.
    imports: Vec<(Stroke, Option<StrokeLayer>)>,
}

/// Bits returned by modifying calls. The numbers must match `Flags` in Engine.kt.
mod flags {
    pub const REDRAW: i32 = 1;
    pub const VIEW: i32 = 2;
    pub const MODIFIED: i32 = 4;
    pub const REFRESH_UI: i32 = 8;
    pub const RESIZE: i32 = 16;
    /// The input was used.
    pub const HANDLED: i32 = 32;
}

fn bits(f: WidgetFlags) -> jint {
    let bit = |set: bool, bit: i32| if set { bit } else { 0 };
    bit(f.redraw, flags::REDRAW)
        | bit(
            f.view_modified || f.zoomed || f.zoomed_temporarily,
            flags::VIEW,
        )
        | bit(f.store_modified, flags::MODIFIED)
        | bit(f.refresh_ui, flags::REFRESH_UI)
        | bit(f.resize, flags::RESIZE)
}

fn handled(value: bool) -> jint {
    if value { flags::HANDLED } else { 0 }
}

fn session<'a>(handle: jlong) -> anyhow::Result<&'a mut Session> {
    borrow_mut(handle)
}

fn inner<'a>(handle: jlong) -> anyhow::Result<&'a mut Engine> {
    Ok(&mut session(handle)?.engine)
}

fn time(now: f64) -> Instant {
    Instant::from_millis_f64(now)
}

fn key(raw: jlong) -> StrokeKey {
    KeyData::from_ffi(raw as u64).into()
}

fn raw(key: &StrokeKey) -> jlong {
    key.data().as_ffi() as jlong
}

fn commands(env: &JNIEnv, scene: &Scene) -> anyhow::Result<jdoubleArray> {
    let mut out = Vec::new();
    protocol::encode(scene.cmds(), &mut out);
    to_doubles(env, &out)
}

fn element(engine: &Engine, sample: &[f64]) -> (Element, Instant) {
    let camera = &engine.camera;
    let pos = (vector![sample[0], sample[1]] + camera.offset()) / camera.total_zoom();
    (Element::new(pos, sample[2]), time(sample[3]))
}

fn single(
    env: &JNIEnv,
    engine: &Engine,
    sample: &JDoubleArray,
) -> anyhow::Result<(Element, Instant)> {
    let sample = doubles(env, sample)?;
    anyhow::ensure!(sample.len() >= SAMPLE_LEN, "a pen sample has four numbers");
    Ok(element(engine, &sample))
}

fn placed(x: f64, y: f64, width: f64, height: f64) -> Rectangle {
    Rectangle {
        cuboid: parry2d_f64::shape::Cuboid::new(vector![width, height] * 0.5),
        transform: Transform::new_w_isometry(nalgebra::Isometry2::new(
            vector![x + width * 0.5, y + height * 0.5],
            0.0,
        )),
    }
}

native! {
    fn create(env) -> jlong {
        into_handle(Session::default())
    }

    fn free(env, engine: jlong) {
        drop(take::<Session>(engine)?);
    }

    // Files

    /// Show a document. Takes over the snapshot.
    fn load(env, engine: jlong, snapshot: jlong) -> jint {
        bits(inner(engine)?.load_snapshot(take::<EngineSnapshot>(snapshot)?))
    }

    fn newDocument(env, engine: jlong) -> jint {
        bits(inner(engine)?.load_snapshot(EngineSnapshot::default()))
    }

    fn snapshot(env, engine: jlong) -> jlong {
        into_handle(inner(engine)?.take_snapshot())
    }

    /// The document without the pixels of its images.
    fn recoverySnapshot(env, engine: jlong) -> jlong {
        into_handle(inner(engine)?.take_recovery_snapshot())
    }

    fn bitmapKeys(env, engine: jlong) -> jlongArray {
        let keys: Vec<jlong> = inner(engine)?.bitmap_keys().iter().map(raw).collect();
        to_longs(env, &keys)?
    }

    /// Only to be used directly after loading a recovery file.
    fn restorePixels(env, engine: jlong, stroke: jlong, pixels: JByteArray<'l>) -> jboolean {
        inner(engine)?.restore_pixels(key(stroke), bytes(env, &pixels)?).into()
    }

    /// The pixels of a bitmap for the recovery copy. Null if the data is damaged.
    fn bitmapPixels(env, engine: jlong, stroke: jlong) -> jbyteArray {
        match inner(engine)?.store.get_stroke_ref(key(stroke)) {
            Some(Stroke::BitmapImage(s)) if s.image.is_valid() => to_bytes(env, &s.image.data)?,
            _ => std::ptr::null_mut(),
        }
    }

    // Import and export

    fn selectionForExport(env, engine: jlong) -> jstring {
        match inner(engine)?.selection_content() {
            Some(content) => to_json(env, &content)?,
            None => std::ptr::null_mut(),
        }
    }

    /// Whether inserted pictures may cross a page border.
    fn setRespectBorders(env, engine: jlong, on: jboolean) {
        inner(engine)?.respect_borders = on != 0;
    }

    /// How much a picture has to be scaled down to be visible as a whole.
    fn fitRatio(env, engine: jlong, width: f64, height: f64, x: f64, y: f64) -> f64 {
        inner(engine)?.fit_ratio(vector![width, height], vector![x, y])
    }

    /// Prepare an SVG for `importFinish`. Pages are placed below everything else.
    fn importSvg(env, engine: jlong, data: JString<'l>, source_width: f64, source_height: f64,
                 x: f64, y: f64, width: f64, height: f64, is_page: jboolean) {
        let stroke = Stroke::VectorImage(VectorImage {
            svg_data: string(env, &data)?,
            intrinsic_size: vector![source_width, source_height],
            rectangle: placed(x, y, width, height),
        });
        session(engine)?.imports.push((stroke, (is_page != 0).then_some(StrokeLayer::Document)));
    }

    /// Prepare a bitmap for `importFinish`. The pixels are RGBA with premultiplied alpha.
    fn importBitmap(env, engine: jlong, pixels: JByteArray<'l>, pixel_width: jint, pixel_height: jint,
                    x: f64, y: f64, width: f64, height: f64, is_page: jboolean) {
        let (pixel_width, pixel_height) = (u32::try_from(pixel_width)?, u32::try_from(pixel_height)?);
        let size = point![f64::from(pixel_width), f64::from(pixel_height)];
        let stroke = Stroke::BitmapImage(BitmapImage {
            image: Image {
                data: ImageBytes::new(bytes(env, &pixels)?),
                rect: Rectangle::from_p2d_aabb(Aabb::new(point![0.0, 0.0], size)),
                pixel_width,
                pixel_height,
                ..Default::default()
            },
            rectangle: placed(x, y, width, height),
        });
        session(engine)?.imports.push((stroke, (is_page != 0).then_some(StrokeLayer::Document)));
    }

    /// Insert the prepared pictures as one step.
    fn importFinish(env, engine: jlong, adjust_document: jboolean, now: f64) -> jint {
        let session = session(engine)?;
        let strokes = std::mem::take(&mut session.imports);
        bits(session.engine.import_strokes(strokes, adjust_document != 0, time(now)))
    }

    fn importCancel(env, engine: jlong) {
        session(engine)?.imports.clear();
    }

    // Pen

    /// `button` is 0 for the tip, 1 for the eraser end, 2 and 3 for the side buttons of a pen and 4
    /// for the right mouse button. The result contains HANDLED if something started.
    fn penDown(env, engine: jlong, button: jint, sample: JDoubleArray<'l>) -> jint {
        let engine = inner(engine)?;
        let (element, now) = single(env, engine, &sample)?;
        let button = match button {
            1 => PenButton::Eraser,
            2 => PenButton::StylusPrimary,
            3 => PenButton::StylusSecondary,
            4 => PenButton::MouseSecondary,
            _ => PenButton::None,
        };
        let (accepted, f) = engine.pen_down(button, element, now);
        bits(f) | handled(accepted)
    }

    /// Takes any number of samples, oldest first.
    fn penMove(env, engine: jlong, samples: JDoubleArray<'l>) -> jint {
        let engine = inner(engine)?;
        doubles(env, &samples)?.chunks_exact(SAMPLE_LEN).fold(0, |all, sample| {
            let (element, now) = element(engine, sample);
            all | bits(engine.pen_move(element, now))
        })
    }

    fn penUp(env, engine: jlong, sample: JDoubleArray<'l>) -> jint {
        let engine = inner(engine)?;
        let (element, now) = single(env, engine, &sample)?;
        bits(engine.pen_up(element, now))
    }

    /// The pen or mouse moves without touching.
    fn penHover(env, engine: jlong, eraser_end: jboolean, sample: JDoubleArray<'l>) -> jint {
        let engine = inner(engine)?;
        let (element, now) = single(env, engine, &sample)?;
        bits(engine.pen_hover(eraser_end != 0, element, now))
    }

    fn takeNewInk(env, engine: jlong) -> jdoubleArray {
        commands(env, &inner(engine)?.take_new_ink())?
    }

    fn liveTail(env, engine: jlong) -> jdoubleArray {
        commands(env, &inner(engine)?.live_tail())?
    }

    fn liveIsBelowInk(env, engine: jlong) -> jboolean {
        inner(engine)?.live_is_below_ink().into()
    }

    fn liveOpacity(env, engine: jlong) -> f64 {
        inner(engine)?.live_opacity()
    }

    /// What the pen shows above the document, like handles or a shape that is being drawn.
    fn penOverlay(env, engine: jlong) -> jdoubleArray {
        commands(env, &inner(engine)?.pen_overlay())?
    }

    fn debugOverlay(env, engine: jlong) -> jdoubleArray {
        commands(env, &inner(engine)?.debug_overlay())?
    }

    /// Number of strokes: all, in the view, selected, trashed.
    fn debugStatistics(env, engine: jlong) -> jintArray {
        let s = inner(engine)?.debug_statistics();
        to_ints(env, &[s.total, s.in_viewport, s.selected, s.trashed].map(|n| n as i32))?
    }

    fn needsAnimationFrame(env, engine: jlong) -> jboolean {
        inner(engine)?.needs_animation_frame().into()
    }

    /// Returns whether another frame is needed.
    fn animationFrame(env, engine: jlong, now: f64) -> jboolean {
        inner(engine)?.animation_frame(time(now)).into()
    }

    /// The pen in use, including temporary changes. The names are those of the settings.
    fn penStyle(env, engine: jlong) -> jstring {
        to_string(env, &inner(engine)?.pen_style().to_string())?
    }

    fn changePenStyle(env, engine: jlong, style: JString<'l>, now: f64) -> jint {
        bits(inner(engine)?.change_pen_style(name(env, &style)?, time(now)))
    }

    /// Run the action assigned to a button. The names are those of the settings.
    fn shortcutKey(env, engine: jlong, button: JString<'l>, now: f64) -> jint {
        bits(inner(engine)?.pressed_shortcut_key(name(env, &button)?, time(now)))
    }

    // Keyboard and text

    /// Bits of the keys that are held: 1 for shift, 2 for ctrl, 4 for alt.
    fn setModifiers(env, engine: jlong, held: jint) {
        let keys = [ModifierKey::KeyboardShift, ModifierKey::KeyboardCtrl, ModifierKey::KeyboardAlt];
        inner(engine)?.modifier_keys = (keys.into_iter().enumerate())
            .filter(|(i, _)| held & (1 << i) != 0)
            .map(|(_, key)| key)
            .collect();
    }

    /// `pressed` is a single character or the name of a key as in browsers. The result contains
    /// HANDLED if it was used.
    fn keyPressed(env, engine: jlong, pressed: JString<'l>, now: f64) -> jint {
        let pressed = string(env, &pressed)?;
        let mut chars = pressed.chars();
        let key = match (pressed.as_str(), chars.next(), chars.next()) {
            (_, Some(c), None) => KeyboardKey::Unicode(c),
            ("Backspace", ..) => KeyboardKey::BackSpace,
            ("Tab", ..) => KeyboardKey::HorizontalTab,
            ("Enter", ..) => KeyboardKey::CarriageReturn,
            ("Escape", ..) => KeyboardKey::Escape,
            ("Delete", ..) => KeyboardKey::Delete,
            ("ArrowUp", ..) => KeyboardKey::NavUp,
            ("ArrowDown", ..) => KeyboardKey::NavDown,
            ("ArrowLeft", ..) => KeyboardKey::NavLeft,
            ("ArrowRight", ..) => KeyboardKey::NavRight,
            ("Home", ..) => KeyboardKey::Home,
            ("End", ..) => KeyboardKey::End,
            _ => return Ok(0),
        };
        let (used, f) = inner(engine)?.key_pressed(key, time(now));
        bits(f) | handled(used)
    }

    fn textInput(env, engine: jlong, text: JString<'l>, now: f64) -> jint {
        bits(inner(engine)?.text_input(string(env, &text)?, time(now)))
    }

    fn acceptsText(env, engine: jlong) -> jboolean {
        inner(engine)?.accepts_text().into()
    }

    /// Top x, top y, bottom x, bottom y of the text cursor in the view. Null if there is none.
    fn textCursor(env, engine: jlong) -> jdoubleArray {
        match inner(engine)?.text_cursor() {
            Some((top, bottom)) => to_doubles(env, &[top[0], top[1], bottom[0], bottom[1]])?,
            None => std::ptr::null_mut(),
        }
    }

    fn blinkTextCursor(env, engine: jlong) {
        inner(engine)?.blink_text_cursor();
    }

    /// Insert text at the cursor, or as a new text in the visible part of the document.
    fn insertText(env, engine: jlong, text: JString<'l>, now: f64) -> jint {
        bits(inner(engine)?.insert_text(string(env, &text)?, None, time(now)))
    }

    /// Insert a new text at a position in the document.
    fn insertTextAt(env, engine: jlong, text: JString<'l>, x: f64, y: f64, now: f64) -> jint {
        bits(inner(engine)?.insert_text(string(env, &text)?, Some(vector![x, y]), time(now)))
    }

    /// `attribute` as in the file format, for example `{"font_size": 20}`.
    fn setTextAttribute(env, engine: jlong, attribute: JString<'l>, now: f64) -> jint {
        bits(inner(engine)?.set_text_attribute(json(env, &attribute)?, time(now)))
    }

    fn toggleTextAttribute(env, engine: jlong, attribute: JString<'l>, now: f64) -> jint {
        bits(inner(engine)?.toggle_text_attribute(json(env, &attribute)?, time(now)))
    }

    /// `start`, `center`, `end` or `fill`.
    fn setTextAlignment(env, engine: jlong, alignment: JString<'l>, now: f64) -> jint {
        bits(inner(engine)?.set_text_alignment(name(env, &alignment)?, time(now)))
    }

    fn selectTextAtCursor(env, engine: jlong, line: jboolean) -> jint {
        bits(inner(engine)?.select_text_at_cursor(line != 0))
    }

    // Fonts belong to all documents

    /// Add a font file, also for exports. Returns the names of its new font families. Every engine
    /// needs `fontsChanged` afterwards.
    fn addFont(env, file: JByteArray<'l>) -> jobjectArray {
        let before = ink_engine::fonts::family_names();
        ink_transfer::fonts::add(bytes(env, &file)?);
        let mut names = ink_engine::fonts::family_names();
        names.retain(|name| !before.contains(name));
        to_strings(env, &names)?
    }

    fn fontFamilies(env) -> jobjectArray {
        to_strings(env, &ink_engine::fonts::family_names())?
    }

    /// Font files for Chinese, Japanese and Korean that the document needs. SVG images only need
    /// them for exports.
    fn cjkFiles(env, engine: jlong, with_images: jboolean) -> jobjectArray {
        to_strings(env, &inner(engine)?.cjk_files(with_images != 0))?
    }

    fn cjkFilesFor(env, text: JString<'l>) -> jobjectArray {
        let text = string(env, &text)?;
        to_strings(env, &ink_engine::fonts::cjk_files_for(&text))?
    }

    // Selection and clipboard

    fn selectionLen(env, engine: jlong) -> jint {
        inner(engine)?.selection_keys().len() as jint
    }

    /// Color values from 0 to 1.
    fn colorSelection(env, engine: jlong, fill: jboolean, r: f64, g: f64, b: f64, a: f64, now: f64) -> jint {
        let (engine, color) = (inner(engine)?, Color { r, g, b, a });
        bits(if fill != 0 {
            engine.change_selection_fill_color(color, time(now))
        } else {
            engine.change_selection_stroke_color(color, time(now))
        })
    }

    /// The selected strokes in the format desktop Rnote uses for its clipboard, or null.
    fn copyStrokes(env, engine: jlong) -> jstring {
        match inner(engine)?.clipboard_content() {
            Some(ClipboardContent::Strokes(content)) => to_json(env, &content)?,
            _ => std::ptr::null_mut(),
        }
    }

    /// The selected text, or null.
    fn copyText(env, engine: jlong) -> jstring {
        match inner(engine)?.clipboard_content() {
            Some(ClipboardContent::Text(text)) => to_string(env, &text)?,
            _ => std::ptr::null_mut(),
        }
    }

    /// Remove what is selected. To be used after copying it.
    fn cutSelection(env, engine: jlong, now: f64) -> jint {
        bits(inner(engine)?.cut_clipboard_content(time(now)).1)
    }

    /// Paste strokes and select them. The position is in document coordinates.
    fn pasteStrokes(env, engine: jlong, strokes: JString<'l>, x: f64, y: f64, fit: jboolean, now: f64) -> jint {
        let content = json(env, &strokes)?;
        bits(inner(engine)?.insert_stroke_content(content, vector![x, y], fit != 0, time(now)))
    }

    fn canUndo(env, engine: jlong) -> jboolean {
        inner(engine)?.can_undo().into()
    }

    fn canRedo(env, engine: jlong) -> jboolean {
        inner(engine)?.can_redo().into()
    }

    // View

    /// Offset x, offset y, zoom
    fn view(env, engine: jlong) -> jdoubleArray {
        let camera = &inner(engine)?.camera;
        to_doubles(env, &[camera.offset()[0], camera.offset()[1], camera.total_zoom()])?
    }

    fn setViewSize(env, engine: jlong, width: f64, height: f64, scale_factor: f64) -> jint {
        bits(inner(engine)?.set_view_size(vector![width, height], scale_factor))
    }

    fn setViewOffset(env, engine: jlong, x: f64, y: f64) -> jint {
        bits(inner(engine)?.set_view_offset(vector![x, y]))
    }

    fn zoomAround(env, engine: jlong, zoom: f64, x: f64, y: f64) -> jint {
        bits(inner(engine)?.zoom_around(zoom, vector![x, y]))
    }

    fn documentBounds(env, engine: jlong) -> jdoubleArray {
        let b = inner(engine)?.document.bounds();
        to_doubles(env, &[b.mins[0], b.mins[1], b.maxs[0], b.maxs[1]])?
    }

    // Drawing

    /// Changes since the last call.
    fn takeChanges(env, engine: jlong) -> jobject {
        let changes = inner(engine)?.take_render_changes();
        let strokes: Vec<jlong> = changes.strokes.iter().map(raw).collect();
        let damage: Vec<f64> = changes.damage.iter().flat_map(|b| [b.mins[0], b.mins[1], b.maxs[0], b.maxs[1]]).collect();
        let all = JValue::Bool(changes.all.into());
        let out = env.new_long_array(strokes.len() as i32)?;
        env.set_long_array_region(&out, 0, &strokes)?;
        let areas = env.new_double_array(damage.len() as i32)?;
        env.set_double_array_region(&areas, 0, &damage)?;
        let args = [all, JValue::Object(&out), JValue::Object(&areas)];
        env.new_object("com/rnote/android/engine/Changes", "(Z[J[D)V", &args)?.into_raw()
    }

    /// Strokes touching the rectangle, bottom first. Those below ink, like highlighter strokes and
    /// images, come before the others; their number is the first value.
    fn strokesIn(env, engine: jlong, x0: f64, y0: f64, x1: f64, y1: f64) -> jlongArray {
        let store = &inner(engine)?.store;
        let keys = store.stroke_keys_as_rendered_intersecting_bounds(Aabb::new(point![x0, y0], point![x1, y1]));
        let (ink, below): (Vec<_>, Vec<_>) =
            keys.iter().partition(|k| matches!(store.layer(**k), Some(StrokeLayer::UserLayer(_))));
        let mut out = vec![below.len() as jlong];
        out.extend(below.into_iter().chain(ink).map(raw));
        to_longs(env, &out)?
    }

    /// Drawing commands of a stroke. Null for images, which are drawn with `picture`.
    fn strokeCommands(env, engine: jlong, stroke: jlong) -> jdoubleArray {
        let mut scene = Scene::new();
        match inner(engine)?.store.get_stroke_ref(key(stroke)) {
            Some(Stroke::BrushStroke(s)) => s.draw(&mut scene),
            Some(Stroke::ShapeStroke(s)) => s.draw(&mut scene),
            Some(Stroke::TextStroke(s)) => s.draw(&mut scene),
            Some(_) => return Ok(std::ptr::null_mut()),
            None => {}
        }
        commands(env, &scene)?
    }

    fn isBelowInk(env, engine: jlong, stroke: jlong) -> jboolean {
        let layer = inner(engine)?.store.layer(key(stroke));
        (!matches!(layer, Some(StrokeLayer::UserLayer(_)))).into()
    }

    /// Where an image goes: transform a to f, half width, half height, source width, source height,
    /// and 1 for an SVG or 0 for a bitmap. The source size is in SVG units or pixels.
    fn imagePlacement(env, engine: jlong, stroke: jlong) -> jdoubleArray {
        let (rect, size, svg) = match inner(engine)?.store.get_stroke_ref(key(stroke)) {
            Some(Stroke::BitmapImage(s)) => {
                let size = vector![f64::from(s.image.pixel_width), f64::from(s.image.pixel_height)];
                (&s.rectangle, size, 0.0)
            }
            Some(Stroke::VectorImage(s)) => (&s.rectangle, s.intrinsic_size, 1.0),
            _ => return Ok(std::ptr::null_mut()),
        };
        let m = rect.transform.affine.matrix();
        let half = rect.cuboid.half_extents;
        let numbers = [
            m[(0, 0)], m[(1, 0)], m[(0, 1)], m[(1, 1)], m[(0, 2)], m[(1, 2)],
            half[0], half[1], size[0], size[1], svg,
        ];
        to_doubles(env, &numbers)?
    }

    /// The content of an image, see picture.rs.
    fn picture(env, engine: jlong, stroke: jlong) -> jlong {
        let stroke = inner(engine)?.store.get_stroke_ref(key(stroke)).context("the image is gone")?;
        into_handle(Picture::of(stroke).context("the image is damaged")?)
    }

    // Settings

    /// Format, background and layout.
    fn documentConfig(env, engine: jlong) -> jstring {
        to_json(env, &inner(engine)?.document.config)?
    }

    fn setDocumentConfig(env, engine: jlong, config: JString<'l>) -> jint {
        bits(inner(engine)?.set_document_config(json(env, &config)?))
    }

    /// All settings that belong to the app instead of the document.
    fn engineConfig(env, engine: jlong) -> jstring {
        to_json(env, &inner(engine)?.config)?
    }

    fn setEngineConfig(env, engine: jlong, config: JString<'l>, now: f64) -> jint {
        bits(inner(engine)?.set_config(json(env, &config)?, time(now)))
    }

    // Calls without other arguments

    fn selectAll(env, engine: jlong, now: f64) -> jint {
        bits(inner(engine)?.select_all(time(now)))
    }

    fn deselectAll(env, engine: jlong, now: f64) -> jint {
        bits(inner(engine)?.deselect_all(time(now)))
    }

    fn duplicateSelection(env, engine: jlong, now: f64) -> jint {
        bits(inner(engine)?.duplicate_selection(time(now)))
    }

    fn trashSelection(env, engine: jlong, now: f64) -> jint {
        bits(inner(engine)?.trash_selection(time(now)))
    }

    fn invertSelectionColors(env, engine: jlong, now: f64) -> jint {
        bits(inner(engine)?.invert_selection_colors(time(now)))
    }

    fn removeTextAttributes(env, engine: jlong, now: f64) -> jint {
        bits(inner(engine)?.remove_text_attributes(time(now)))
    }

    fn clearDocument(env, engine: jlong, now: f64) -> jint {
        bits(inner(engine)?.clear_document(time(now)))
    }

    fn removePage(env, engine: jlong, now: f64) -> jint {
        bits(inner(engine)?.remove_page(time(now)))
    }

    fn penFinish(env, engine: jlong, now: f64) -> jint {
        bits(inner(engine)?.pen_finish(time(now)))
    }

    fn penDiscard(env, engine: jlong, now: f64) -> jint {
        bits(inner(engine)?.pen_discard(time(now)))
    }

    fn penLeave(env, engine: jlong, now: f64) -> jint {
        bits(inner(engine)?.pen_leave(time(now)))
    }

    fn undo(env, engine: jlong, now: f64) -> jint {
        bits(inner(engine)?.undo(time(now)))
    }

    fn redo(env, engine: jlong, now: f64) -> jint {
        bits(inner(engine)?.redo(time(now)))
    }

    fn returnToOrigin(env, engine: jlong) -> jint {
        bits(inner(engine)?.return_to_origin())
    }

    fn resizeToFitContent(env, engine: jlong) -> jint {
        bits(inner(engine)?.resize_to_fit_content())
    }

    fn addPage(env, engine: jlong) -> jint {
        bits(inner(engine)?.add_page())
    }

    fn fontsChanged(env, engine: jlong) -> jint {
        bits(inner(engine)?.fonts_changed())
    }
}
