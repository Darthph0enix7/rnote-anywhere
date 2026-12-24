//! Helpers shared by all parity tests.

#![allow(dead_code)]

/// A seeded generator. SplitMix64, so it depends on nothing in the dependency tree and
/// cannot drift alongside a crate it is meant to test.
pub struct Rng(u64);

impl Rng {
    pub fn new(seed: u64) -> Self {
        Self(seed)
    }

    pub fn next_u64(&mut self) -> u64 {
        self.0 = self.0.wrapping_add(0x9e37_79b9_7f4a_7c15);
        let mut z = self.0;
        z = (z ^ (z >> 30)).wrapping_mul(0xbf58_476d_1ce4_e5b9);
        z = (z ^ (z >> 27)).wrapping_mul(0x94d0_49bb_1331_11eb);
        z ^ (z >> 31)
    }

    /// Uniform in `[lo, hi)`.
    pub fn f64(&mut self, lo: f64, hi: f64) -> f64 {
        let u = (self.next_u64() >> 11) as f64 / (1u64 << 53) as f64;
        lo + (hi - lo) * u
    }

    /// Integer in `[lo, hi]`.
    pub fn range(&mut self, lo: i64, hi: i64) -> i64 {
        lo + (self.next_u64() % (hi - lo + 1) as u64) as i64
    }

    pub fn chance(&mut self, p: f64) -> bool {
        self.f64(0.0, 1.0) < p
    }

    pub fn pick<'a, T>(&mut self, items: &'a [T]) -> &'a T {
        &items[(self.next_u64() % items.len() as u64) as usize]
    }
}

/// Both crates compute the same value from the same input. Floats are compared by exact
/// bits: neither crate branches on the host, both are compiled by the same rustc for the
/// same target, and `assert_eq!` would treat two NaNs as equal, which is not agreement.
pub fn same<T: PartialEq + std::fmt::Debug>(what: &str, up: &T, ink: &T) {
    if up == ink {
        return;
    }
    panic!("parity mismatch in {what}\n  upstream: {up:?}\n  ink:      {ink:?}");
}

pub fn same_f64(what: &str, up: f64, ink: f64) {
    if up.to_bits() == ink.to_bits() {
        return;
    }
    panic!(
        "parity mismatch in {what}\n  upstream: {up:?} ({:#018x})\n  ink:      {ink:?} ({:#018x})\n  difference: {:e}",
        up.to_bits(),
        ink.to_bits(),
        ink - up
    );
}

pub fn same_json(what: &str, up: &impl serde::Serialize, ink: &impl serde::Serialize) {
    let up = serde_json::to_string(up).expect("upstream serializes");
    let ink = serde_json::to_string(ink).expect("ink serializes");
    if up != ink {
        panic!("parity mismatch in {what}\n  upstream: {up}\n  ink:      {ink}");
    }
}

/// Compare two strings with an excerpt around the first divergence.
pub fn same_debug(what: &str, up: &str, ink: &str) {
    if up == ink {
        return;
    }
    let at = up
        .bytes()
        .zip(ink.bytes())
        .position(|(x, y)| x != y)
        .unwrap_or(up.len().min(ink.len()));
    let lo = at.saturating_sub(160);
    let a_hi = (lo + 400).min(up.len());
    let b_hi = (lo + 400).min(ink.len());
    panic!(
        "parity mismatch in {what} at byte {at}\n  upstream: ...{}\n  ink:      ...{}\n  lengths: {} vs {}",
        &up[lo..a_hi],
        &ink[lo..b_hi],
        up.len(),
        ink.len(),
    );
}

pub fn panic_message(e: Box<dyn std::any::Any + Send>) -> String {
    if let Some(s) = e.downcast_ref::<String>() {
        s.clone()
    } else if let Some(s) = e.downcast_ref::<&str>() {
        s.to_string()
    } else {
        "<non-string panic>".to_string()
    }
}

/// Deterministic schedule of event kinds: `D` Down, `U` Up, `P` Proximity, `K` KeyPressed,
/// `C` Cancel.
pub fn schedule(rng: &mut Rng, len: usize) -> Vec<char> {
    let mut out = vec!['D'];
    while out.len() < len {
        let r: f64 = rng.f64(0.0, 1.0);
        out.push(if r < 0.55 {
            'D'
        } else if r < 0.9 {
            'U'
        } else if r < 0.95 {
            'P'
        } else if r < 0.98 {
            'K'
        } else {
            'C'
        });
    }
    out
}

/// Cairo surfaces: the upstream crate draws straight into one; a recorded `Scene` is
/// replayed into one by `replay`, which is the reference the pixel tests check.
pub mod cairo {
    use ink_compose::scene::{DrawCmd, Scene};
    use cairo::{Format, ImageSurface};
    use piet::RenderContext;
    use piet_cairo::CairoRenderContext;

    pub const W: i32 = 240;
    pub const H: i32 = 180;

    pub fn new_surface(w: i32, h: i32) -> ImageSurface {
        let surface = ImageSurface::create(Format::ARgb32, w, h).expect("surface");
        {
            let cr = ::cairo::Context::new(&surface).expect("cairo context");
            cr.set_source_rgba(1.0, 1.0, 1.0, 1.0);
            cr.paint().expect("clear white");
        }
        surface
    }

    pub fn new_context(surface: &ImageSurface) -> ::cairo::Context {
        ::cairo::Context::new(surface).expect("cairo context")
    }

    pub fn render<'a>(cr: &'a ::cairo::Context) -> CairoRenderContext<'a> {
        CairoRenderContext::new(cr)
    }

    /// Pixels of the surface as ARGB32 bytes in row order.
    pub fn pixels(surface: &ImageSurface, w: i32, h: i32) -> Vec<u8> {
        surface.flush();
        let mut out = Vec::with_capacity((w * h * 4) as usize);
        surface
            .with_data(|data| {
                let stride = surface.stride() as usize;
                for y in 0..h as usize {
                    out.extend_from_slice(&data[y * stride..y * stride + (w * 4) as usize]);
                }
            })
            .expect("surface data");
        out
    }

    fn rgba(u: u32) -> piet::Color {
        piet::Color::rgba8(
            ((u >> 24) & 0xff) as u8,
            ((u >> 16) & 0xff) as u8,
            ((u >> 8) & 0xff) as u8,
            (u & 0xff) as u8,
        )
    }

    /// Replay a recorded Scene into Cairo. This interprets only the commands the recorder
    /// documents: the same commands a platform renderer receives.
    pub fn replay(scene: &Scene, cr: &::cairo::Context) {
        let mut cx = CairoRenderContext::new(cr);
        for cmd in scene.cmds() {
            match cmd {
                DrawCmd::Save => {
                    cx.save().unwrap();
                }
                DrawCmd::Restore => {
                    cx.restore().unwrap();
                }
                DrawCmd::Transform(a) => {
                    cx.transform(*a);
                }
                DrawCmd::Clip(p) => {
                    cx.clip(p.clone());
                }
                DrawCmd::Fill { path, rgba: u, even_odd } => {
                    if *even_odd {
                        // rough_piet fills with the even-odd rule; piet's RenderContext
                        // exposes that as fill_even_odd.
                        cx.fill_even_odd(path.clone(), &rgba(*u));
                    } else {
                        cx.fill(path.clone(), &rgba(*u));
                    }
                }
                DrawCmd::Stroke { path, rgba: u, width, style } => {
                    cx.stroke_styled(path.clone(), &rgba(*u), *width, style);
                }
            }
        }
        cx.finish().expect("finish replay");
    }

    /// Compare two pixel buffers; the message names the first differing pixel.
    pub fn same_pixels(what: &str, up: &[u8], ink: &[u8], w: i32) {
        if up == ink {
            return;
        }
        let mut differing = 0usize;
        let mut first = None;
        for (i, (a, b)) in up.iter().zip(ink.iter()).enumerate() {
            if a != b {
                differing += 1;
                if first.is_none() {
                    first = Some(i);
                }
            }
        }
        let i = first.unwrap();
        let px = i / 4;
        panic!(
            "{what}: {differing} differing byte(s); first at byte {i} (pixel ({}, {})): upstream {:?} vs ink {:?}",
            px as i32 % w,
            px as i32 / w,
            &up[i..(i + 4).min(up.len())],
            &ink[i..(i + 4).min(ink.len())],
        );
    }
}
