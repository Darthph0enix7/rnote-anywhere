//! Unique ids within one output file.

/// Hands out ids that are unique across an entire output document.
///
/// Used for the SVG writer: clip paths, and the prefix that renames the ids
/// of every embedded SVG image so two images on one page cannot clash.
pub(crate) struct Ids {
    next: usize,
}

impl Ids {
    pub(crate) fn new() -> Self {
        Self { next: 0 }
    }

    /// An id with the given prefix that no other id of this document uses.
    pub(crate) fn next(&mut self, prefix: &str) -> String {
        let id = format!("rn-{prefix}-{}", self.next);
        self.next += 1;
        id
    }
}
#[cfg(test)]
mod tests {
    use super::Ids;

    #[test]
    fn ids_are_unique_and_prefixed() {
        let mut ids = Ids::new();
        assert_eq!(ids.next("clip"), "rn-clip-0");
        assert_eq!(ids.next("svg"), "rn-svg-1");
        assert_eq!(ids.next("clip"), "rn-clip-2");
    }
}
