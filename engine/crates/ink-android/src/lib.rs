//! Android bindings. Only converts types; all behaviour belongs in ink-engine.
//!
//! The Kotlin side is `android/app/src/main/java/com/rnote/android/engine/Native.kt`. Objects are
//! passed as pointers in a `long`. Kotlin frees each of them exactly once and uses an engine only on
//! the main thread. Snapshots, pictures, exporters and PDFs may move to other threads.
//!
//! Values are passed like in ink-web: settings as JSON, rectangles as `[min x, min y, max x, max y]`
//! in document coordinates, pen samples as `[x, y, pressure, time]` in dp and milliseconds.

mod convert;
mod engine;
mod files;
mod picture;
mod transfer;

use jni::JNIEnv;
use std::panic::{AssertUnwindSafe, catch_unwind};

/// Run `work`. Errors and panics are thrown as `RuntimeException`, and `failed` is returned. A panic
/// must not end the app, so that unsaved work can be rescued.
fn guard<T>(env: &mut JNIEnv, failed: T, work: impl FnOnce(&mut JNIEnv) -> anyhow::Result<T>) -> T {
    let message = match catch_unwind(AssertUnwindSafe(|| work(env))) {
        Ok(Ok(value)) => return value,
        Ok(Err(e)) => format!("{e:#}"),
        Err(panic) => {
            let text = (panic.downcast_ref::<String>().map(String::as_str))
                .or_else(|| panic.downcast_ref::<&str>().copied());
            format!("panic: {}", text.unwrap_or("unknown"))
        }
    };
    if !env.exception_check().unwrap_or(true) {
        let _ = env.throw_new("java/lang/RuntimeException", message);
    }
    failed
}

/// Define static methods of the Kotlin object `Native`.
macro_rules! native {
    ($($(#[$doc:meta])* fn $name:ident($env:ident $(, $arg:ident: $ty:ty)* $(,)?) $(-> $ret:ty)? $body:block)*) => { $(
        $(#[$doc])*
        #[allow(non_snake_case)] // The names are those of the Kotlin side
        #[unsafe(export_name = concat!("Java_com_rnote_android_engine_Native_", stringify!($name)))]
        extern "system" fn $name<'l>(mut env: jni::JNIEnv<'l>, _: jni::objects::JClass<'l> $(, $arg: $ty)*) $(-> $ret)? {
            #[allow(unused_variables)]
            crate::guard(&mut env, crate::convert::Failed::failed(), |$env| Ok($body))
        }
    )* };
}
pub(crate) use native;
