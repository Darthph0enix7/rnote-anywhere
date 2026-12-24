//! Loading and saving Rnote's `.rnote` file format
//!
//! Older formats can be added, with the naming scheme `RnoteFileMaj<X>Min<Y>`,
//! where X: semver major, Y: semver minor version.
//!
//! Then [TryFrom] can be implemented to allow conversions and chaining from older to newer versions.

// Modules
pub(crate) mod maj0min13;
pub(crate) mod maj0min5patch8;
pub(crate) mod maj0min5patch9;
pub(crate) mod maj0min6;
pub(crate) mod maj0min9;

// Imports
use self::maj0min5patch8::RnoteFileMaj0Min5Patch8;
use self::maj0min5patch9::RnoteFileMaj0Min5Patch9;
use self::maj0min6::RnoteFileMaj0Min6;
use self::maj0min9::RnoteFileMaj0Min9;
use self::maj0min13::RnoteFileMaj0Min13;

use super::FileFormatLoader;
use crate::engine::EngineSnapshot;
use anyhow::Context;
use serde::{Deserialize, Serialize};
use std::io::{BufReader, BufWriter, Read, Write};

/// Decompress from gzip.
fn decompress_from_gzip(compressed: &[u8]) -> Result<Vec<u8>, anyhow::Error> {
    // Optimization for the gzip format, defined by RFC 1952
    // capacity of the vector defined by the size of the uncompressed data
    // given in little endian format, by the last 4 bytes of "compressed"
    //
    //   ISIZE (Input SIZE)
    //     This contains the size of the original (uncompressed) input data modulo 2^32.
    let mut bytes: Vec<u8> = {
        let mut decompressed_size: [u8; 4] = [0; 4];
        let idx_start = compressed
            .len()
            .checked_sub(4)
            // only happens if the file has less than 4 bytes
            .ok_or_else(|| {
                anyhow::anyhow!("Invalid file")
                    .context("Failed to get the size of the decompressed data")
            })?;
        decompressed_size.copy_from_slice(&compressed[idx_start..]);
        // u32 -> usize to avoid issues on 32-bit architectures
        // also more reasonable since the uncompressed size is given by 4 bytes
        Vec::with_capacity(u32::from_le_bytes(decompressed_size) as usize)
    };

    let mut decoder = flate2::read::MultiGzDecoder::new(compressed);
    decoder.read_to_end(&mut bytes)?;
    Ok(bytes)
}

/// The rnote file wrapper.
///
/// Used to extract and match the version up front, before deserializing the data.
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename = "rnotefile_wrapper")]
struct RnotefileWrapper {
    #[serde(rename = "version")]
    version: semver::Version,
    #[serde(rename = "data")]
    data: ijson::IValue,
}

/// The Rnote file in the newest format version.
///
/// This struct exists to allow for upgrading older versions before loading the file in.
pub type RnoteFile = RnoteFileMaj0Min13;

impl RnoteFile {
    /// The upstream version whose format we write. Not the version of this crate: Rnote uses it to
    /// decide which migrations to run.
    pub const SEMVER: &'static str = "0.14.2";
}

impl FileFormatLoader for RnoteFile {
    fn load_from_bytes(bytes: &[u8]) -> anyhow::Result<Self> {
        let wrapper = serde_json::from_slice::<RnotefileWrapper>(
            &decompress_from_gzip(bytes).context("decompressing bytes failed.")?,
        )
        .context("deserializing RnotefileWrapper from bytes failed.")?;

        // Conversions for older file format versions happen here
        if semver::VersionReq::parse(">=0.13.0")
            .unwrap()
            .matches(&wrapper.version)
        {
            ijson::from_value::<RnoteFileMaj0Min13>(&wrapper.data)
                .context("deserializing RnoteFileMaj0Min13 failed.")
        } else if semver::VersionReq::parse(">=0.9.0")
            .unwrap()
            .matches(&wrapper.version)
        {
            ijson::from_value::<RnoteFileMaj0Min9>(&wrapper.data)
                .context("deserializing RnoteFileMaj0Min9 failed.")
                .and_then(RnoteFileMaj0Min13::try_from)
                .context("converting RnoteFileMaj0Min9 to newest file version failed.")
        } else if semver::VersionReq::parse(">=0.5.10")
            .unwrap()
            .matches(&wrapper.version)
        {
            ijson::from_value::<RnoteFileMaj0Min6>(&wrapper.data)
                .context("deserializing RnoteFileMaj0Min6 failed.")
                .and_then(RnoteFileMaj0Min9::try_from)
                .and_then(RnoteFileMaj0Min13::try_from)
                .context("converting RnoteFileMaj0Min6 to newest file version failed.")
        } else if semver::VersionReq::parse(">=0.5.9")
            .unwrap()
            .matches(&wrapper.version)
        {
            ijson::from_value::<RnoteFileMaj0Min5Patch9>(&wrapper.data)
                .context("deserializing RnoteFileMaj0Min5Patch9 failed.")
                .and_then(RnoteFileMaj0Min6::try_from)
                .and_then(RnoteFileMaj0Min9::try_from)
                .and_then(RnoteFileMaj0Min13::try_from)
                .context("converting RnoteFileMaj0Min5Patch9 to newest file version failed.")
        } else if semver::VersionReq::parse(">=0.5.0")
            .unwrap()
            .matches(&wrapper.version)
        {
            ijson::from_value::<RnoteFileMaj0Min5Patch8>(&wrapper.data)
                .context("deserializing RnoteFileMaj0Min5Patch8 failed")
                .and_then(RnoteFileMaj0Min5Patch9::try_from)
                .and_then(RnoteFileMaj0Min6::try_from)
                .and_then(RnoteFileMaj0Min9::try_from)
                .and_then(RnoteFileMaj0Min13::try_from)
                .context("converting RnoteFileMaj0Min5Patch8 to newest file version failed.")
        } else {
            Err(anyhow::anyhow!(
                "failed to load rnote file from bytes, unsupported version: {}.",
                wrapper.version
            ))
        }
    }
}

/// The current file layout, without the detour through a generic JSON tree.
#[derive(Serialize, Deserialize)]
struct CurrentFile<S> {
    version: semver::Version,
    data: CurrentData<S>,
}

#[derive(Serialize, Deserialize)]
struct CurrentData<S> {
    engine_snapshot: S,
}

/// Load a file of any supported version.
///
/// Files in the current format are read as a stream, so the uncompressed text, which can be many
/// times larger than the file, is never held in memory. Older files need the generic tree.
pub fn load_snapshot(bytes: &[u8]) -> anyhow::Result<EngineSnapshot> {
    let current = semver::VersionReq::parse(">=0.13.0")?;
    if peek_version(bytes).is_some_and(|version| current.matches(&version)) {
        let reader = BufReader::with_capacity(1 << 16, flate2::read::MultiGzDecoder::new(bytes));
        let file: CurrentFile<EngineSnapshot> =
            serde_json::from_reader(reader).context("reading the document failed.")?;
        return Ok(file.data.engine_snapshot);
    }
    let file = RnoteFile::load_from_bytes(bytes).context("loading RnoteFile from bytes failed.")?;
    Ok(ijson::from_value(&file.engine_snapshot)?)
}

/// Compression of saved files, the same as in upstream.
pub const COMPRESSION: u32 = 5;
/// For data that is only passed on inside of the app.
pub const COMPRESSION_FAST: u32 = 1;

/// Save in the current format, as a stream.
pub fn save_snapshot<W: Write>(
    snapshot: &EngineSnapshot,
    writer: W,
    compression: u32,
) -> anyhow::Result<W> {
    let encoder = flate2::write::GzEncoder::new(writer, flate2::Compression::new(compression));
    let mut encoder = BufWriter::with_capacity(1 << 16, encoder);
    serde_json::to_writer(
        &mut encoder,
        &CurrentFile {
            version: semver::Version::parse(RnoteFile::SEMVER)?,
            data: CurrentData {
                engine_snapshot: snapshot,
            },
        },
    )
    .context("writing the document failed.")?;
    let encoder = encoder.into_inner().map_err(|e| e.into_error())?;
    Ok(encoder.finish()?)
}

/// The version, if it is the first field as in all files written by Rnote.
fn peek_version(bytes: &[u8]) -> Option<semver::Version> {
    let mut start = Vec::new();
    flate2::read::MultiGzDecoder::new(bytes)
        .take(128)
        .read_to_end(&mut start)
        .ok()?;
    let text = String::from_utf8_lossy(&start);
    let rest = text.trim_start().strip_prefix('{')?.trim_start();
    let rest = rest.strip_prefix("\"version\"")?.trim_start();
    let rest = rest.strip_prefix(':')?.trim_start().strip_prefix('"')?;
    semver::Version::parse(rest.split_once('"')?.0).ok()
}
