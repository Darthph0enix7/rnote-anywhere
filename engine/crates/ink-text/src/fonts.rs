//! Font database for text layout.
//!
//! Fonts are passed in by the platform as bytes; nothing is read from disk, the network or the
//! system. The bundled font files live in `engine/crates/ink-text/fonts` (see its README) and are
//! added with [`FontDb::add_font`].
//!
//! An unknown family name falls back to the bundled fallback family, as upstream falls back to
//! the serif default (`crates/rnote-engine/src/strokes/textstroke.rs:242-244`). Generic names
//! (`serif`, `sans-serif`, `monospace`, `cursive`, `fantasy`, `emoji`) resolve through lists of
//! families, filtered to those present.

use parley::FontContext;
use parley::fontique::{self, Blob, Collection, CollectionOptions, FontInfoOverride};
use std::sync::Arc;

/// The generic font families that map to lists of families.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum Generic {
    /// `serif`.
    Serif,
    /// `sans-serif`.
    SansSerif,
    /// `monospace`.
    Monospace,
    /// `cursive`.
    Cursive,
    /// `fantasy`.
    Fantasy,
    /// `emoji`.
    Emoji,
}

impl Generic {
    fn to_fontique(self) -> fontique::GenericFamily {
        use fontique::GenericFamily as G;
        match self {
            Self::Serif => G::Serif,
            Self::SansSerif => G::SansSerif,
            Self::Monospace => G::Monospace,
            Self::Cursive => G::Cursive,
            Self::Fantasy => G::Fantasy,
            Self::Emoji => G::Emoji,
        }
    }

    /// Parses a CSS generic family name, case-insensitive.
    pub fn from_name(name: &str) -> Option<Self> {
        let n = name.trim();
        if n.eq_ignore_ascii_case("serif") {
            Some(Self::Serif)
        } else if n.eq_ignore_ascii_case("sans-serif") || n.eq_ignore_ascii_case("sans") {
            Some(Self::SansSerif)
        } else if n.eq_ignore_ascii_case("monospace") || n.eq_ignore_ascii_case("mono") {
            Some(Self::Monospace)
        } else if n.eq_ignore_ascii_case("cursive") {
            Some(Self::Cursive)
        } else if n.eq_ignore_ascii_case("fantasy") {
            Some(Self::Fantasy)
        } else if n.eq_ignore_ascii_case("emoji") {
            Some(Self::Emoji)
        } else {
            None
        }
    }
}

/// Styling overrides used when registering a font.
///
/// Needed for fonts whose name table does not give the family/style the way fontique expects, or
/// to make a font selectable under a name of our choosing.
#[derive(Debug, Clone, Copy, Default)]
pub struct FontOverride<'a> {
    /// Registers the font under this family name instead of the one in the file.
    pub family: Option<&'a str>,
    /// Registers the font with this weight instead of the one in the file.
    pub weight: Option<u16>,
    /// Registers the font as regular (`false`) or italic (`true`) instead of the file's style.
    pub italic: Option<bool>,
}

/// Result of adding a font.
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct AddedFont {
    /// Family names the font was registered under.
    pub families: Vec<String>,
}

/// The font database: a parley [`FontContext`] holding the registered fonts plus the generic
/// family lists.
///
/// Creation never loads system fonts, never opens threads and never reads the clock.
#[derive(Clone)]
pub struct FontDb {
    pub(crate) fcx: FontContext,
    registered: Vec<String>,
    generics_applied: bool,
}

impl core::fmt::Debug for FontDb {
    fn fmt(&self, f: &mut core::fmt::Formatter<'_>) -> core::fmt::Result {
        f.debug_struct("FontDb")
            .field("families", &self.registered)
            .finish()
    }
}

impl Default for FontDb {
    fn default() -> Self {
        Self::new()
    }
}

impl FontDb {
    /// Creates an empty font database. No fonts are loaded.
    ///
    /// Layout works without fonts: no glyphs are drawn, line heights are 1.0 times the font size
    /// (ascent 0.8, descent 0.2), and nothing panics. Calling any method is safe.
    pub fn new() -> Self {
        let collection = Collection::new(CollectionOptions {
            shared: false,
            system_fonts: false,
        });
        let fcx = FontContext {
            collection,
            source_cache: Default::default(),
        };
        Self {
            fcx,
            registered: Vec::new(),
            generics_applied: false,
        }
    }

    /// Adds a font file (TTF or OTF; for a TTC, its first face) and returns the families it was
    /// registered under. Invalid bytes are ignored and return an empty list.
    pub fn add_font(&mut self, data: Vec<u8>) -> AddedFont {
        self.add_font_with(data, None)
    }

    /// Adds a font file with style overrides. See [`FontDb::add_font`].
    pub fn add_font_with(&mut self, data: Vec<u8>, override_: Option<FontOverride<'_>>) -> AddedFont {
        if data.is_empty() {
            return AddedFont::default();
        }
        let info = override_.map(|o| FontInfoOverride {
            family_name: o.family,
            width: None,
            style: o.italic.map(|it| {
                if it {
                    fontique::FontStyle::Italic
                } else {
                    fontique::FontStyle::Normal
                }
            }),
            weight: o.weight.map(|w| fontique::FontWeight::new(w as f32)),
            axes: None,
        });
        let blob: Blob<u8> = Blob::new(Arc::new(data));
        let added = self.fcx.collection.register_fonts(blob, info);
        let mut families = Vec::with_capacity(added.len());
        for (id, _) in &added {
            if let Some(name) = self.fcx.collection.family_name(*id) {
                let name = name.to_string();
                if !self.registered.contains(&name) {
                    self.registered.push(name.clone());
                }
                families.push(name);
            }
        }
        if self.generics_applied {
            self.apply_generics();
        }
        AddedFont { families }
    }

    /// Adds a font under a family name of our choosing: for fonts whose name table is unusual,
    /// or to provide a family under a generic name.
    pub fn add_font_as(
        &mut self,
        data: Vec<u8>,
        family: &str,
        weight: Option<u16>,
        italic: bool,
    ) -> AddedFont {
        self.add_font_with(
            data,
            Some(FontOverride {
                family: Some(family),
                weight,
                italic: Some(italic),
            }),
        )
    }

    /// Lists the family names of all registered fonts, sorted and deduplicated.
    pub fn family_names(&mut self) -> Vec<String> {
        let mut names: Vec<String> = self
            .fcx
            .collection
            .family_names()
            .map(|s| s.to_string())
            .collect();
        names.sort();
        names.dedup();
        names
    }

    /// Whether a family with this name is available.
    pub fn has_family(&mut self, name: &str) -> bool {
        self.fcx.collection.family_by_name(name).is_some()
    }

    /// Sets the list of families a generic name resolves to. Names that are not present are
    /// skipped.
    pub fn set_generic(&mut self, generic: Generic, families: &[&str]) {
        let ids = self.family_ids(families);
        self.fcx
            .collection
            .set_generic_families(generic.to_fontique(), ids.into_iter());
    }

    /// Whether the default generic lists have been applied.
    pub(crate) fn are_fallbacks_applied(&self) -> bool {
        self.generics_applied
    }

    /// Applies the default generic family lists:
    ///
    /// * `serif`: Source Serif 4, then Noto Serif, DejaVu Serif, Liberation Serif
    /// * `sans-serif`: Source Sans 3, Noto Sans, DejaVu Sans, Liberation Sans
    /// * `monospace`: Source Code Pro, Noto Sans Mono, DejaVu Sans Mono, Liberation Mono
    /// * `cursive`: Virgil, Grape Nuts, OpenDyslexic
    /// * `fantasy`: Grape Nuts, TT2020 Base, Virgil
    /// * `emoji`: Noto Emoji (monochrome outlines), then Noto Color Emoji if present
    ///
    /// Each text generic also ends with the fallback family so that it never resolves to
    /// nothing when none of its own families are present. The fonts of [`crate::cjk`] are added
    /// for each text, because their order depends on it.
    pub fn apply_default_generics(&mut self) {
        self.generics_applied = true;
        self.apply_generics();
    }

    fn apply_generics(&mut self) {
        let lists: [(Generic, &[&str]); 6] = [
            (
                Generic::Serif,
                &["Source Serif 4", "Noto Serif", "DejaVu Serif", "Liberation Serif"],
            ),
            (
                Generic::SansSerif,
                &["Source Sans 3", "Noto Sans", "DejaVu Sans", "Liberation Sans"],
            ),
            (
                Generic::Monospace,
                &["Source Code Pro", "Noto Sans Mono", "DejaVu Sans Mono", "Liberation Mono"],
            ),
            (Generic::Cursive, &["Virgil", "Grape Nuts", "OpenDyslexic"]),
            (Generic::Fantasy, &["Grape Nuts", "TT2020 Base", "Virgil"]),
            (Generic::Emoji, &["Noto Emoji", "Noto Color Emoji"]),
        ];
        let fallback = self.fallback_ids();
        for (g, names) in lists {
            let mut ids = self.family_ids(names);
            if g != Generic::Emoji {
                for id in &fallback {
                    if !ids.contains(id) {
                        ids.push(*id);
                    }
                }
            }
            self.fcx
                .collection
                .set_generic_families(g.to_fontique(), ids.into_iter());
        }
    }

    /// Appends the fonts for Chinese, Japanese and Korean that are present, best one for the text
    /// first. A family that was asked for by name stays in front.
    fn with_cjk(&mut self, mut names: Vec<String>, text: &str) -> Vec<String> {
        for script in crate::cjk::font_order(text) {
            let name = script.family();
            if self.fcx.collection.family_id(name).is_some() && !names.iter().any(|n| n == name) {
                names.push(name.to_string());
            }
        }
        names
    }

    fn fallback_ids(&mut self) -> Vec<fontique::FamilyId> {
        for name in ["Virgil", "Grape Nuts", "OpenDyslexic", "TT2020 Base"] {
            if let Some(f) = self.fcx.collection.family_by_name(name) {
                return vec![f.id()];
            }
        }
        // With the bundled fonts absent, any registered family will do.
        let first = self
            .fcx
            .collection
            .family_names()
            .next()
            .map(|s| s.to_string());
        first
            .and_then(|n| self.fcx.collection.family_by_name(&n))
            .map(|f| vec![f.id()])
            .unwrap_or_default()
    }

    fn family_ids(&mut self, names: &[&str]) -> Vec<fontique::FamilyId> {
        let mut out = Vec::new();
        for name in names {
            let name = name.trim().trim_matches('"').trim_matches('\'');
            if let Some(id) = self.fcx.collection.family_id(name) {
                if !out.contains(&id) {
                    out.push(id);
                }
            }
        }
        out
    }

    /// Family names to try, in order, for a requested family list: known names as given,
    /// generic names expanded through the collection, unknown names skipped, and the fallback
    /// family appended last. Empty when no fonts are registered.
    pub(crate) fn family_names_for(&mut self, request: &str, text: &str) -> Vec<String> {
        let mut out: Vec<String> = Vec::new();
        let request = request.trim();
        let parts: Vec<&str> = if request.is_empty() {
            vec!["serif"]
        } else {
            request.split(',').map(|p| p.trim()).collect()
        };
        let mut had_any = false;
        for part in &parts {
            let part = part.trim_matches('"').trim_matches('\'');
            if part.is_empty() {
                continue;
            }
            if let Some(g) = Generic::from_name(part) {
                let ids: Vec<fontique::FamilyId> = self
                    .fcx
                    .collection
                    .generic_families(g.to_fontique())
                    .collect();
                for id in ids {
                    if let Some(n) = self.fcx.collection.family_name(id) {
                        let n = n.to_string();
                        if !out.contains(&n) {
                            out.push(n);
                        }
                    }
                }
                had_any = true;
            } else if let Some(id) = self.fcx.collection.family_id(part) {
                let n = self
                    .fcx
                    .collection
                    .family_name(id)
                    .unwrap_or(part)
                    .to_string();
                if !out.contains(&n) {
                    out.push(n);
                }
                had_any = true;
            } else if let Some(found) = self.case_insensitive_family(part) {
                if !out.contains(&found) {
                    out.push(found);
                }
                had_any = true;
            }
        }
        if !had_any || out.is_empty() {
            for id in self.fallback_ids() {
                if let Some(n) = self.fcx.collection.family_name(id) {
                    let n = n.to_string();
                    if !out.contains(&n) {
                        out.push(n);
                    }
                }
            }
        }
        self.with_cjk(out, text)
    }

    fn case_insensitive_family(&mut self, name: &str) -> Option<String> {
        let all: Vec<String> = self
            .fcx
            .collection
            .family_names()
            .map(|s| s.to_string())
            .collect();
        all.into_iter().find(|n| n.eq_ignore_ascii_case(name))
    }

    /// The ascent, descent and leading (in layout units) of the first font in `names` that is
    /// present, at `font_size` with the given weight and style, scaled from the font's metrics
    /// the way parley reads them (typographic metrics when the font sets USE_TYPO_METRICS, hhea
    /// otherwise). `None` when no font matches.
    pub(crate) fn line_metrics(
        &mut self,
        names: &[String],
        font_size: f64,
        weight: u16,
        italic: bool,
    ) -> Option<(f64, f64, f64)> {
        use parley::fontique::Attributes;
        use parley::fontique::{FontStyle as FStyle, FontWeight as FWeight, FontWidth};
        self.fcx.source_cache.prune(128, false);
        let ids: Vec<fontique::FamilyId> = names
            .iter()
            .filter_map(|n| self.fcx.collection.family_id(n))
            .collect();
        if ids.is_empty() {
            return None;
        }
        let attrs = Attributes::new(
            FontWidth::default(),
            if italic { FStyle::Italic } else { FStyle::Normal },
            FWeight::new(weight as f32),
        );
        let mut query = self.fcx.collection.query(&mut self.fcx.source_cache);
        query.set_families(ids.into_iter().map(fontique::QueryFamily::Id));
        query.set_attributes(attrs);
        let font = query.first_available_font()?;
        let font_ref = swash::FontRef::from_index(font.blob.as_ref(), font.index as usize)?;
        let m = font_ref.metrics(&[]).scale(font_size as f32);
        // Ascent is above the baseline; swash returns descent and leading as positive
        // magnitudes too.
        Some((m.ascent as f64, m.descent as f64, m.leading as f64))
    }

    /// The line height Pango gives to a line in the first font of `names`: each of ascent and
    /// descent rounded up to whole pixels and summed.
    pub(crate) fn pango_line_height(
        &mut self,
        names: &[String],
        font_size: f64,
        weight: u16,
        italic: bool,
    ) -> Option<f64> {
        let (a, d, _) = self.line_metrics(names, font_size, weight, italic)?;
        Some(a.ceil() + d.ceil())
    }
}
