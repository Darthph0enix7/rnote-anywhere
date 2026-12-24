//! Records what has to be redrawn.
//!
//! Upstream caches rendered images for every stroke. Here the platform draws tiles, so the store
//! only reports which strokes changed and which areas of the document they touch.

// Imports
use super::{StrokeKey, StrokeStore};
use p2d::bounding_volume::Aabb;
use std::collections::BTreeSet;

/// Changes since they were last taken.
#[derive(Debug, Clone, Default)]
pub struct RenderChanges {
    /// Everything changed, for example because a document was loaded. The other fields are empty.
    pub all: bool,
    /// Strokes that were added, modified, reordered, trashed or removed.
    pub strokes: BTreeSet<StrokeKey>,
    /// Areas that need to be redrawn, in document coordinates. They can overlap.
    pub damage: Vec<Aabb>,
}

impl RenderChanges {
    pub fn is_empty(&self) -> bool {
        !self.all && self.strokes.is_empty() && self.damage.is_empty()
    }

    pub(super) fn set_all(&mut self) {
        *self = Self {
            all: true,
            ..Default::default()
        };
    }

    fn mark(&mut self, key: StrokeKey, bounds: Option<Aabb>) {
        if self.all {
            return;
        }
        self.strokes.insert(key);
        if let Some(bounds) = bounds
            && self.damage.last() != Some(&bounds)
        {
            self.damage.push(bounds);
        }
    }
}

/// Systems that are related to rendering.
impl StrokeStore {
    /// Take all changes since the last call.
    pub fn take_render_changes(&mut self) -> RenderChanges {
        std::mem::take(&mut self.render_changes)
    }

    /// Mark the stroke and the area it covers as changed.
    pub(crate) fn set_rendering_dirty(&mut self, key: StrokeKey) {
        self.render_changes.mark(key, self.key_tree.bounds(key));
    }

    /// Update the indexed bounds of a stroke. Marks both the old and the new area as changed.
    pub(crate) fn update_bounds(&mut self, key: StrokeKey, bounds: Aabb) {
        self.set_rendering_dirty(key);
        self.key_tree.update_with_key(key, bounds);
        self.set_rendering_dirty(key);
    }
}
