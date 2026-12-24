#[no_mangle]
pub extern "C" fn size_probe(x: u32) -> u32 {
    x.wrapping_mul(2654435761) ^ 0x5a5a
}
