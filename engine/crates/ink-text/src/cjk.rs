//! Chinese, Japanese and Korean text.
//!
//! The fonts for these scripts are large, so the platform only loads them when a text needs them.
//! This module tells which ones, and in which order layout tries them.
//!
//! The same Han character looks different in each language, and nothing in a text says which one it
//! is. The rule, applied to each text as a whole: kana means Japanese, otherwise hangul means Korean,
//! otherwise it is Simplified Chinese.

/// A script with a font of its own.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum CjkScript {
    /// Simplified Chinese. Its font has the traditional characters as well.
    Chinese,
    /// Japanese.
    Japanese,
    /// Korean.
    Korean,
}

impl CjkScript {
    const ALL: [Self; 3] = [Self::Chinese, Self::Japanese, Self::Korean];

    /// The name of the font file.
    pub fn file(self) -> &'static str {
        match self {
            Self::Chinese => "NotoSansCJKsc-Regular.ttf",
            Self::Japanese => "NotoSansCJKjp-Regular.ttf",
            Self::Korean => "NotoSansCJKkr-Regular.ttf",
        }
    }

    /// The font family in the file.
    pub fn family(self) -> &'static str {
        match self {
            Self::Chinese => "Noto Sans CJK SC",
            Self::Japanese => "Noto Sans CJK JP",
            Self::Korean => "Noto Sans CJK KR",
        }
    }
}

fn is_kana(c: char) -> bool {
    matches!(c, '\u{3040}'..='\u{30FF}' | '\u{31F0}'..='\u{31FF}' | '\u{FF66}'..='\u{FF9F}'
        | '\u{1AFF0}'..='\u{1B16F}')
}

fn is_hangul(c: char) -> bool {
    matches!(c, '\u{1100}'..='\u{11FF}' | '\u{3130}'..='\u{318F}' | '\u{A960}'..='\u{A97F}'
        | '\u{AC00}'..='\u{D7FF}' | '\u{FFA0}'..='\u{FFDC}')
}

/// Han characters, and signs that no other bundled font has.
fn is_other(c: char) -> bool {
    matches!(c, '\u{2E80}'..='\u{312F}' | '\u{3190}'..='\u{9FFF}' | '\u{F900}'..='\u{FAFF}'
        | '\u{FE30}'..='\u{FE4F}' | '\u{FF01}'..='\u{FFEF}' | '\u{20000}'..='\u{323AF}')
}

/// The scripts whose fonts the text needs. Empty for texts in other scripts.
pub fn needed_scripts(text: &str) -> Vec<CjkScript> {
    let mut out = Vec::new();
    if text.chars().any(is_kana) {
        out.push(CjkScript::Japanese);
    }
    if text.chars().any(is_hangul) {
        out.push(CjkScript::Korean);
    }
    if out.is_empty() && text.chars().any(is_other) {
        out.push(CjkScript::Chinese);
    }
    out
}

/// All scripts, in the order their fonts are tried for the text. The others are only reached if the
/// right font is missing or does not have a character.
pub(crate) fn font_order(text: &str) -> Vec<CjkScript> {
    let mut out = needed_scripts(text);
    for script in CjkScript::ALL {
        if !out.contains(&script) {
            out.push(script);
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::CjkScript::*;
    use super::*;

    #[test]
    fn the_script_follows_from_the_characters() {
        for (text, expected) in [
            ("Hello, café 12:45 “quoted” … ☺", &[][..]),
            ("你好，世界。", &[Chinese]),
            ("ＡＢＣ１２３", &[Chinese]),
            ("「」", &[Chinese]),
            ("こんにちは", &[Japanese]),
            ("日本語のテスト", &[Japanese]),
            ("안녕하세요", &[Korean]),
            ("한국어 漢字", &[Korean]),
            ("한국어 と 日本語", &[Japanese, Korean]),
        ] {
            assert_eq!(needed_scripts(text), expected, "{text}");
        }
    }
}
