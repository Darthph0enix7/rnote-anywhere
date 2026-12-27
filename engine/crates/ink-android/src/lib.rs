//! Android bindings. Only converts types; all behaviour belongs in ink-engine.
//!
//! A panic becomes a Java exception instead of ending the app, so that unsaved work can be rescued.

use jni::JNIEnv;
use jni::objects::{JByteArray, JClass};
use jni::sys::jbyteArray;
use std::panic::{AssertUnwindSafe, catch_unwind};

/// Run `work`. Errors and panics are thrown as `RuntimeException`, and `failed` is returned.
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

/// Read a .rnote file and write it again.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_rnote_android_engine_Native_rewrite(
    mut env: JNIEnv,
    _: JClass,
    bytes: JByteArray,
) -> jbyteArray {
    guard(&mut env, std::ptr::null_mut(), |env| {
        let bytes = env.convert_byte_array(&bytes)?;
        let snapshot = ink_engine::EngineSnapshot::load_from_rnote_bytes(&bytes)?;
        Ok(env.byte_array_from_slice(&snapshot.save_as_rnote_bytes()?)?.into_raw())
    })
}
