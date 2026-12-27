//! Conversions between Java and Rust.

use jni::JNIEnv;
use jni::objects::{JByteArray, JDoubleArray, JObject, JObjectArray, JString};
use jni::sys::{jboolean, jbyteArray, jdoubleArray, jintArray, jlong, jlongArray, jobjectArray};
use serde::Serialize;
use serde::de::DeserializeOwned;

/// What a method returns after throwing an exception. Java ignores it.
pub trait Failed {
    fn failed() -> Self;
}

macro_rules! failed {
    ($($ty:ty = $value:expr),*) => { $(impl Failed for $ty { fn failed() -> Self { $value } })* };
}
failed!(() = (), i32 = 0, i64 = 0, f64 = 0.0, jboolean = 0);

impl<T> Failed for *mut T {
    fn failed() -> Self {
        std::ptr::null_mut()
    }
}

pub fn into_handle<T>(value: T) -> jlong {
    Box::into_raw(Box::new(value)) as jlong
}

/// The object behind a handle.
pub fn borrow<'a, T>(handle: jlong) -> anyhow::Result<&'a T> {
    // SAFETY: Kotlin passes handles made by `into_handle` for the same type, and frees them last.
    unsafe { (handle as *const T).as_ref() }.ok_or_else(|| anyhow::anyhow!("it is closed"))
}

/// Only for objects that are used by one thread at a time.
pub fn borrow_mut<'a, T>(handle: jlong) -> anyhow::Result<&'a mut T> {
    // SAFETY: as above, and Kotlin never makes two calls with such an object at once.
    unsafe { (handle as *mut T).as_mut() }.ok_or_else(|| anyhow::anyhow!("it is closed"))
}

/// Take the object out of its handle, which is invalid afterwards.
pub fn take<T>(handle: jlong) -> anyhow::Result<T> {
    anyhow::ensure!(handle != 0, "it is closed");
    // SAFETY: as above.
    Ok(*unsafe { Box::from_raw(handle as *mut T) })
}

pub fn string(env: &mut JNIEnv, s: &JString) -> anyhow::Result<String> {
    Ok(env.get_string(s)?.into())
}

/// None for null.
pub fn optional_string(env: &mut JNIEnv, s: &JString) -> anyhow::Result<Option<String>> {
    if s.is_null() {
        Ok(None)
    } else {
        string(env, s).map(Some)
    }
}

pub fn bytes(env: &JNIEnv, a: &JByteArray) -> anyhow::Result<Vec<u8>> {
    Ok(env.convert_byte_array(a)?)
}

pub fn doubles(env: &JNIEnv, a: &JDoubleArray) -> anyhow::Result<Vec<f64>> {
    let mut out = vec![0.0; env.get_array_length(a)? as usize];
    env.get_double_array_region(a, 0, &mut out)?;
    Ok(out)
}

pub fn json<T: DeserializeOwned>(env: &mut JNIEnv, s: &JString) -> anyhow::Result<T> {
    Ok(serde_json::from_str(&string(env, s)?)?)
}

/// A name as used in the settings.
pub fn name<T: DeserializeOwned>(env: &mut JNIEnv, s: &JString) -> anyhow::Result<T> {
    Ok(serde_json::from_value(string(env, s)?.into())?)
}

pub fn to_bytes(env: &JNIEnv, v: &[u8]) -> anyhow::Result<jbyteArray> {
    Ok(env.byte_array_from_slice(v)?.into_raw())
}

pub fn to_doubles(env: &JNIEnv, v: &[f64]) -> anyhow::Result<jdoubleArray> {
    let out = env.new_double_array(v.len() as i32)?;
    env.set_double_array_region(&out, 0, v)?;
    Ok(out.into_raw())
}

pub fn to_longs(env: &JNIEnv, v: &[i64]) -> anyhow::Result<jlongArray> {
    let out = env.new_long_array(v.len() as i32)?;
    env.set_long_array_region(&out, 0, v)?;
    Ok(out.into_raw())
}

pub fn to_ints(env: &JNIEnv, v: &[i32]) -> anyhow::Result<jintArray> {
    let out = env.new_int_array(v.len() as i32)?;
    env.set_int_array_region(&out, 0, v)?;
    Ok(out.into_raw())
}

pub fn to_string(env: &JNIEnv, s: &str) -> anyhow::Result<jni::sys::jstring> {
    Ok(env.new_string(s)?.into_raw())
}

pub fn to_json<T: Serialize>(env: &JNIEnv, value: &T) -> anyhow::Result<jni::sys::jstring> {
    to_string(env, &serde_json::to_string(value)?)
}

pub fn string_array<'l, S: AsRef<str>>(
    env: &mut JNIEnv<'l>,
    v: &[S],
) -> anyhow::Result<JObjectArray<'l>> {
    let out = env.new_object_array(v.len() as i32, "java/lang/String", JObject::null())?;
    for (i, s) in v.iter().enumerate() {
        let s = env.new_string(s.as_ref())?;
        env.set_object_array_element(&out, i as i32, &s)?;
        // A long list would otherwise use up the table of local references
        env.delete_local_ref(s)?;
    }
    Ok(out)
}

pub fn to_strings<S: AsRef<str>>(env: &mut JNIEnv, v: &[S]) -> anyhow::Result<jobjectArray> {
    Ok(string_array(env, v)?.into_raw())
}
