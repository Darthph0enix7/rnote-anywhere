//! Documents as files. A snapshot shares its images with the engine, so taking one is fast and the
//! slow part can be done on another thread.

use crate::convert::*;
use crate::native;
use ink_engine::EngineSnapshot;
use jni::objects::JByteArray;
use jni::sys::{jboolean, jbyteArray, jlong};

native! {
    fn snapshotRead(env, file: JByteArray<'l>) -> jlong {
        into_handle(EngineSnapshot::load_from_rnote_bytes(&bytes(env, &file)?)?)
    }

    /// `fast` makes a larger file, for passing it on to the exporter.
    fn snapshotWrite(env, snapshot: jlong, fast: jboolean) -> jbyteArray {
        let snapshot = borrow::<EngineSnapshot>(snapshot)?;
        let file = if fast != 0 { snapshot.save_as_rnote_bytes_fast() } else { snapshot.save_as_rnote_bytes() };
        to_bytes(env, &file?)?
    }

    fn snapshotFree(env, snapshot: jlong) {
        drop(take::<EngineSnapshot>(snapshot)?);
    }
}
