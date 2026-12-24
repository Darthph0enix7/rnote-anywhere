//! Freehand drawing.
//!
//! Upstream inserts a stroke into the store on the first event and modifies it while drawing. Here
//! the live stroke stays outside of the store until it is finished, so it can be discarded when a
//! touch turns out to be a gesture, and the document never holds an unfinished stroke.

// Imports
use super::pensconfig::BrushConfig;
use super::{PenBehaviour, PenStyle};
use crate::engine::{EngineView, EngineViewMut};
use crate::store::chrono_comp::StrokeLayer;
use crate::strokes::{BrushStroke, BrushTexture, Stroke, bristles};
use crate::{DrawableOnDoc, WidgetFlags};
use ink_compose::builders::buildable::{Buildable, BuilderCreator, BuilderProgress};
use ink_compose::builders::{
    PenPathBuilderType, PenPathCurvedBuilder, PenPathModeledBuilder, PenPathSimpleBuilder,
};
use ink_compose::eventresult::{EventPropagation, EventResult};
use ink_compose::penevent::PenProgress;
use ink_compose::penpath::{Element, Segment};
use ink_compose::scene::Scene;
use ink_compose::style::Composer;
use ink_compose::style::textured::TexturedOptions;
use ink_compose::time::Instant;
use ink_compose::{Constraints, PenEvent, PenPath, Style};
use p2d::bounding_volume::{Aabb, BoundingVolume};

#[derive(Debug)]
struct Live {
    builder: Box<dyn Buildable<Emit = Segment>>,
    path: PenPath,
    /// The style the finished stroke gets. Fixed when the stroke starts.
    style: Style,
    texture: BrushTexture,
    keep_end: bool,
    /// Fixed as well, so that changing the brush does not affect a stroke in progress.
    layer: StrokeLayer,
    /// Opaque version of the style. Its seed always belongs to the next segment to be drawn.
    preview_style: Style,
    /// How many segments were already returned by [Brush::take_new_ink].
    drawn: usize,
    /// The same for bristles, as the distance from the start of the stroke.
    inked: f64,
}

impl Live {
    fn bristles(&self) -> Option<&TexturedOptions> {
        match &self.preview_style {
            Style::Textured(options) if self.texture == BrushTexture::Bristles => Some(options),
            _ => None,
        }
    }
}

#[derive(Debug, Default)]
pub struct Brush {
    live: Option<Live>,
}

/// How far outside of the document a stroke can start.
const INPUT_OVERSHOOT: f64 = 30.0;

impl PenBehaviour for Brush {
    fn style(&self) -> PenStyle {
        PenStyle::Brush
    }

    fn handle_event(
        &mut self,
        event: PenEvent,
        now: Instant,
        engine_view: &mut EngineViewMut,
    ) -> (EventResult<PenProgress>, WidgetFlags) {
        let mut widget_flags = WidgetFlags::default();
        let result = |handled, progress| EventResult {
            handled,
            propagate: if handled {
                EventPropagation::Stop
            } else {
                EventPropagation::Proceed
            },
            progress,
        };

        let event_result = match event {
            PenEvent::Down { element, .. } if self.live.is_none() => {
                let area = engine_view.document.bounds().loosened(INPUT_OVERSHOOT);
                if element.filter_by_bounds(area) {
                    result(false, PenProgress::Idle)
                } else {
                    let config = &mut engine_view.config.pens_config.brush_config;
                    config.new_style_seeds();
                    self.start(element, now, config);
                    result(true, PenProgress::InProgress)
                }
            }
            _ if self.live.is_none() => result(false, PenProgress::Idle),
            event @ (PenEvent::Down { .. } | PenEvent::Up { .. } | PenEvent::Cancel) => {
                if let Some((stroke, layer)) = self.advance(event, now) {
                    engine_view
                        .store
                        .insert_stroke(Stroke::BrushStroke(stroke), Some(layer));
                    widget_flags |= engine_view.record_and_resize(now);
                    widget_flags.store_modified = true;
                    result(true, PenProgress::Finished)
                } else {
                    result(true, PenProgress::InProgress)
                }
            }
            _ => result(false, PenProgress::InProgress),
        };
        (event_result, widget_flags)
    }
}

/// The live stroke is not part of the overlay, because it is drawn piece by piece. See
/// [Brush::take_new_ink] and [Brush::tail].
impl DrawableOnDoc for Brush {
    fn bounds_on_doc(&self, _engine_view: &EngineView) -> Option<Aabb> {
        None
    }

    fn draw_on_doc(&self, _cx: &mut Scene, _engine_view: &EngineView) -> anyhow::Result<()> {
        Ok(())
    }
}

impl Brush {
    pub fn is_drawing(&self) -> bool {
        self.live.is_some()
    }

    /// Start a stroke, replacing any unfinished one.
    fn start(&mut self, element: Element, now: Instant, config: &BrushConfig) {
        let style = config.style_for_current_options();
        let mut preview_style = style.clone();
        if let Some(mut color) = style.stroke_color() {
            color.a = 1.0;
            preview_style.set_stroke_color(color);
        }
        self.live = Some(Live {
            builder: match config.builder_type {
                PenPathBuilderType::Simple => Box::new(PenPathSimpleBuilder::start(element, now)),
                PenPathBuilderType::Curved => Box::new(PenPathCurvedBuilder::start(element, now)),
                PenPathBuilderType::Modeled => Box::new(PenPathModeledBuilder::start(element, now)),
            },
            path: PenPath::new(element),
            style,
            texture: config.texture,
            keep_end: matches!(config.builder_type, PenPathBuilderType::Curved),
            layer: config.layer_for_current_options(),
            preview_style,
            drawn: 0,
            inked: 0.0,
        });
    }

    /// Continue the stroke. Returns it and its layer when it is finished.
    fn advance(&mut self, event: PenEvent, now: Instant) -> Option<(BrushStroke, StrokeLayer)> {
        let live = self.live.as_mut()?;
        let lifted_at = match &event {
            PenEvent::Up { element, .. } => Some(*element),
            _ => None,
        };
        let result = live
            .builder
            .handle_event(event, now, Constraints::default());
        match result.progress {
            BuilderProgress::InProgress => None,
            BuilderProgress::EmitContinue(segments) => {
                live.path.extend(segments);
                None
            }
            BuilderProgress::Finished(segments) => {
                let mut live = self.live.take()?;
                live.path.extend(segments);
                // Upstream's curved builder drops the last point, so strokes end too early. Fixed
                // here, to keep the builders identical to upstream.
                if let Some(end) = lifted_at
                    && live.keep_end
                    && live.path.segments.last().map(|s| s.end().pos) != Some(end.pos)
                {
                    live.path.extend([Segment::LineTo { end }]);
                }
                let stroke =
                    BrushStroke::from_penpath(live.path, live.style).with_texture(live.texture);
                Some((stroke, live.layer))
            }
        }
    }

    /// Drop the unfinished stroke.
    pub fn discard(&mut self) {
        self.live = None;
    }

    /// Whether the unfinished stroke belongs below ink, like highlighter strokes.
    pub fn live_is_below_ink(&self) -> bool {
        self.live
            .as_ref()
            .is_some_and(|live| !matches!(live.layer, StrokeLayer::UserLayer(_)))
    }

    /// The opacity to show the live ink with.
    ///
    /// Live ink is drawn opaque piece by piece. Applying the opacity to the result as a whole avoids
    /// dark spots where the pieces overlap.
    pub fn live_opacity(&self) -> f64 {
        self.live
            .as_ref()
            .and_then(|live| live.style.stroke_color())
            .map_or(1.0, |color| color.a)
    }

    /// Ink that is final and was not returned before. To be added to what is already drawn.
    pub fn take_new_ink(&mut self) -> Scene {
        let mut scene = Scene::new();
        let Some(live) = self.live.as_mut() else {
            return scene;
        };
        if let Some(options) = live.bristles().cloned() {
            live.inked = bristles::draw_settled(&live.path, &options, live.inked, &mut scene);
            return scene;
        }
        let new = &live.path.segments[live.drawn..];
        if new.is_empty() {
            return scene;
        }
        let start = match live.drawn {
            0 => live.path.start,
            n => live.path.segments[n - 1].end(),
        };
        PenPath::new_w_segments(start, new.iter().copied())
            .draw_composed(&mut scene, &live.preview_style);
        for _ in new {
            live.preview_style.advance_seed();
        }
        live.drawn = live.path.segments.len();
        scene
    }

    /// The end of the stroke that can still change, including predicted points. Replaces the
    /// previously returned tail.
    pub fn tail(&self, zoom: f64) -> Scene {
        let mut scene = Scene::new();
        if let Some(live) = &self.live {
            if let Some(options) = live.bristles() {
                let mut path = live.path.clone();
                path.extend(
                    (live.builder.pending().into_iter()).map(|end| Segment::LineTo { end }),
                );
                bristles::draw_from(&path, options, live.inked, &mut scene);
                return scene;
            }
            live.builder
                .draw_styled(&mut scene, &live.preview_style, zoom);
        }
        scene
    }
}
