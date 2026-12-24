// Imports
use super::pensconfig::eraserconfig::{EraserConfig, EraserStyle};
use super::{PenBehaviour, PenStyle};
use crate::engine::{EngineView, EngineViewMut};
use crate::store::StrokeStore;
use crate::{DrawableOnDoc, WidgetFlags};
use ink_compose::color;
use ink_compose::eventresult::{EventPropagation, EventResult};
use ink_compose::ext::AabbExt;
use ink_compose::penevent::{PenEvent, PenProgress};
use ink_compose::scene::Scene;
use ink_compose::time::Instant;
use p2d::bounding_volume::{Aabb, BoundingVolume};
use piet::RenderContext;

#[derive(Debug, Default)]
pub struct Eraser {
    /// The last position while erasing.
    last_pos: Option<na::Vector2<f64>>,
    /// The position while hovering.
    hover_pos: Option<na::Vector2<f64>>,
}

impl PenBehaviour for Eraser {
    fn style(&self) -> PenStyle {
        PenStyle::Eraser
    }

    fn handle_event(
        &mut self,
        event: PenEvent,
        now: Instant,
        engine_view: &mut EngineViewMut,
    ) -> (EventResult<PenProgress>, WidgetFlags) {
        let mut widget_flags = WidgetFlags::default();
        let erasing = self.last_pos.is_some();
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
            PenEvent::Down { element, .. } => {
                self.hover_pos = None;
                widget_flags |= self.erase_to(
                    element.pos,
                    &engine_view.config.pens_config.eraser_config,
                    engine_view.store,
                );
                result(true, PenProgress::InProgress)
            }
            PenEvent::Up { element, .. } if erasing => {
                widget_flags |= self.erase_to(
                    element.pos,
                    &engine_view.config.pens_config.eraser_config,
                    engine_view.store,
                );
                self.last_pos = None;
                widget_flags |= engine_view.record_and_resize(now);
                result(true, PenProgress::Finished)
            }
            PenEvent::Cancel if erasing => {
                self.last_pos = None;
                widget_flags |= engine_view.record_and_resize(now);
                result(true, PenProgress::Finished)
            }
            PenEvent::Up { .. } | PenEvent::Cancel => {
                self.hover_pos = None;
                result(false, PenProgress::Idle)
            }
            PenEvent::Proximity { element, .. } if !erasing => {
                self.hover_pos = Some(element.pos);
                result(false, PenProgress::Idle)
            }
            _ if erasing => result(false, PenProgress::InProgress),
            _ => result(false, PenProgress::Idle),
        };
        (event_result, widget_flags)
    }
}

impl DrawableOnDoc for Eraser {
    fn bounds_on_doc(&self, engine_view: &EngineView) -> Option<Aabb> {
        let config = &engine_view.config.pens_config.eraser_config;
        self.last_pos.or(self.hover_pos).map(|p| config.bounds(p))
    }

    fn draw_on_doc(&self, cx: &mut Scene, engine_view: &EngineView) -> anyhow::Result<()> {
        const OUTLINE_COLOR: piet::Color = color::GNOME_REDS[2].with_a8(240);
        const FILL_COLOR: piet::Color = color::GNOME_REDS[0].with_a8(160);
        const PROXIMITY_FILL_COLOR: piet::Color = color::GNOME_REDS[0].with_a8(51);
        let outline_width = 2.0 / engine_view.camera.total_zoom();

        if let Some(bounds) = self.bounds_on_doc(engine_view) {
            let fill = if self.last_pos.is_some() {
                FILL_COLOR
            } else {
                PROXIMITY_FILL_COLOR
            };
            cx.fill(bounds.to_kurbo_rect(), &fill);
            // Not wider than the eraser itself
            let inset = (outline_width * 0.5).min(bounds.half_extents().min() * 0.5);
            cx.stroke(
                bounds.tightened(inset).to_kurbo_rect(),
                &OUTLINE_COLOR,
                outline_width,
            );
        }
        Ok(())
    }
}

impl Eraser {
    /// Erase from the last position to the given one.
    ///
    /// Upstream only erases at the reported positions, so a fast movement leaves gaps.
    fn erase_to(
        &mut self,
        pos: na::Vector2<f64>,
        config: &EraserConfig,
        store: &mut StrokeStore,
    ) -> WidgetFlags {
        const MAX_STEPS: f64 = 256.0;
        let from = self.last_pos.replace(pos).unwrap_or(pos);
        let steps = ((pos - from).norm() / (config.width * 0.5))
            .ceil()
            .clamp(1.0, MAX_STEPS) as usize;
        let mut widget_flags = WidgetFlags::default();

        for step in 1..=steps {
            let bounds = config.bounds(from.lerp(&pos, step as f64 / steps as f64));
            // Only strokes that are hit matter. The viewport is not needed as a filter.
            widget_flags |= match config.style {
                EraserStyle::TrashCollidingStrokes => store.trash_colliding_strokes(bounds, bounds),
                EraserStyle::SplitCollidingStrokes => {
                    store.split_colliding_strokes(bounds, bounds).1
                }
            };
        }
        widget_flags
    }
}
