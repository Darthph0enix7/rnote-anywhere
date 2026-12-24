// Imports
use geo::line_string;
use p2d::bounding_volume::Aabb;
use std::ops::Range;

/// Convert an [Aabb] to [`geo::Polygon<f64>`]
pub fn p2d_aabb_to_geo_polygon(aabb: Aabb) -> geo::Polygon<f64> {
    let line_string = line_string![
        (x: aabb.mins[0], y: aabb.mins[1]),
        (x: aabb.maxs[0], y: aabb.mins[1]),
        (x: aabb.maxs[0], y: aabb.maxs[1]),
        (x: aabb.mins[0], y: aabb.maxs[1]),
        (x: aabb.mins[0], y: aabb.mins[1]),
    ];
    geo::Polygon::new(line_string, vec![])
}

/// A range from the smaller to the larger value.
pub fn positive_range<I: PartialOrd>(first: I, second: I) -> Range<I> {
    if first < second {
        first..second
    } else {
        second..first
    }
}
