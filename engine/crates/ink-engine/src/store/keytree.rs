// Imports
use super::StrokeKey;
use p2d::bounding_volume::Aabb;
use rstar::primitives::GeomWithData;
use slotmap::SecondaryMap;

/// The rtree object that holds the bounds and [StrokeKey].
type KeyTreeObject = GeomWithData<rstar::primitives::Rectangle<[f64; 2]>, StrokeKey>;

/// A Rtree with [StrokeKey]'s as associated data.
///
/// Used for faster spatial queries. Upstream searches the whole tree to remove a key. Here the
/// indexed bounds are remembered, so updating a stroke does not get slower with document size.
#[derive(Debug, Default)]
pub(super) struct KeyTree {
    tree: rstar::RTree<KeyTreeObject, rstar::DefaultParams>,
    bounds: SecondaryMap<StrokeKey, Aabb>,
}

impl KeyTree {
    /// Insert the given [StrokeKey] and bounds, replacing any previous bounds of the key.
    ///
    /// Bounds that are not finite can not be indexed. Such a key is not found by any query.
    pub(crate) fn insert_with_key(&mut self, key: StrokeKey, bounds: Aabb) {
        self.remove_with_key(key);
        if is_finite(&bounds) {
            self.tree.insert(new_keytree_object(key, bounds));
            self.bounds.insert(key, bounds);
        }
    }

    /// Removes the given key. Returns its bounds if it was present.
    pub(crate) fn remove_with_key(&mut self, key: StrokeKey) -> Option<Aabb> {
        let bounds = self.bounds.remove(key)?;
        self.tree.remove(&new_keytree_object(key, bounds));
        Some(bounds)
    }

    /// Update the Tree with new bounds for the given key.
    ///
    /// Has to be called when the geometry of the stroke has changed.
    pub(crate) fn update_with_key(&mut self, key: StrokeKey, new_bounds: Aabb) {
        self.insert_with_key(key, new_bounds);
    }

    /// The indexed bounds of the given key.
    pub(crate) fn bounds(&self, key: StrokeKey) -> Option<Aabb> {
        self.bounds.get(key).copied()
    }

    /// Return the keys that intersect with the given bounds.
    pub(crate) fn keys_intersecting_bounds(&self, bounds: Aabb) -> Vec<StrokeKey> {
        self.tree
            .locate_in_envelope_intersecting(&envelope(bounds))
            .map(|object| object.data)
            .collect()
    }

    /// Return the keys that are completely contained in the given bounds.
    pub(crate) fn keys_in_bounds(&self, bounds: Aabb) -> Vec<StrokeKey> {
        self.tree
            .locate_in_envelope(&envelope(bounds))
            .map(|object| object.data)
            .collect()
    }

    /// Iterate over all indexed keys and their bounds.
    pub(crate) fn iter(&self) -> impl Iterator<Item = (StrokeKey, Aabb)> {
        self.bounds.iter().map(|(key, bounds)| (key, *bounds))
    }

    /// Rebuild the entire rtree from the given Vec of (key, bounds).
    pub(crate) fn rebuild_from_vec(&mut self, strokes: Vec<(StrokeKey, Aabb)>) {
        self.bounds = strokes
            .into_iter()
            .filter(|(_, bounds)| is_finite(bounds))
            .collect();
        self.tree = rstar::RTree::bulk_load(
            self.bounds
                .iter()
                .map(|(key, bounds)| new_keytree_object(key, *bounds))
                .collect(),
        );
    }

    /// Clear the entire tree.
    pub(crate) fn clear(&mut self) {
        *self = Self::default()
    }
}

fn is_finite(bounds: &Aabb) -> bool {
    bounds
        .mins
        .iter()
        .chain(bounds.maxs.iter())
        .all(|v| v.is_finite())
}

fn envelope(bounds: Aabb) -> rstar::AABB<[f64; 2]> {
    rstar::AABB::from_corners(
        [bounds.mins[0], bounds.mins[1]],
        [bounds.maxs[0], bounds.maxs[1]],
    )
}

fn new_keytree_object(key: StrokeKey, bounds: Aabb) -> KeyTreeObject {
    KeyTreeObject::new(
        rstar::primitives::Rectangle::from_corners(
            [bounds.mins[0], bounds.mins[1]],
            [bounds.maxs[0], bounds.maxs[1]],
        ),
        key,
    )
}

#[cfg(test)]
mod tests {
    use super::*;
    use slotmap::SlotMap;

    fn aabb(x: f64, size: f64) -> Aabb {
        Aabb::new(na::point![x, 0.0], na::point![x + size, size])
    }

    #[test]
    fn updating_moves_a_key_without_leaving_the_old_entry() {
        let mut keys = SlotMap::<StrokeKey, ()>::with_key();
        let (a, b) = (keys.insert(()), keys.insert(()));
        let mut tree = KeyTree::default();
        tree.insert_with_key(a, aabb(0.0, 10.0));
        tree.insert_with_key(b, aabb(0.0, 10.0));

        tree.update_with_key(a, aabb(100.0, 10.0));
        assert_eq!(tree.keys_intersecting_bounds(aabb(0.0, 10.0)), vec![b]);
        assert_eq!(tree.keys_in_bounds(aabb(99.0, 20.0)), vec![a]);
        assert!(tree.keys_in_bounds(aabb(99.0, 5.0)).is_empty());
        assert_eq!(tree.keys_intersecting_bounds(aabb(99.0, 20.0)), vec![a]);

        assert!(tree.remove_with_key(a).is_some());
        assert!(tree.remove_with_key(a).is_none());
        assert_eq!(tree.iter().count(), 1);
    }

    #[test]
    fn bounds_that_are_not_finite_are_not_indexed() {
        let mut keys = SlotMap::<StrokeKey, ()>::with_key();
        let key = keys.insert(());
        let mut tree = KeyTree::default();
        tree.insert_with_key(key, aabb(0.0, 10.0));
        tree.update_with_key(key, aabb(f64::NAN, 10.0));
        assert_eq!(tree.iter().count(), 0);
        assert!(tree.keys_intersecting_bounds(aabb(0.0, 10.0)).is_empty());
    }
}
