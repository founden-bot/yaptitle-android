//! Takes the noise out of one channel of sound, 480 samples (10 ms at 48 kHz) at a time, with DeepFilterNet3.
//! Kotlin's side is `Engine.kt`: it hands over a buffer, and finds the voice in its place.

use std::panic::{catch_unwind, AssertUnwindSafe};

use df::tract::{DfParams, DfTract, ReduceMask, RuntimeParams};
use jni_sys::{jclass, jint, jlong, jobject, JNIEnv};
use ndarray::{ArrayView2, ArrayViewMut2};

/// Samples in a step.
pub const STEP: usize = 480;

pub struct Voice {
    net: DfTract,
    heard: Vec<f32>,
}

impl Voice {
    /// `model` is DeepFilterNet's own file, a .tar.gz with its three networks and their settings.
    pub fn new(model: &[u8]) -> Result<Self, String> {
        // Every step goes through both stages of the network, as it was trained; the shortcuts for very clean or very
        // noisy steps (meant for calls) would be heard as steps in the sound.
        let how = RuntimeParams::default_with_ch(1).with_thresholds(-15., 35., 35.).with_post_filter(0.).with_mask_reduce(ReduceMask::NONE);
        Self::with(model, how)
    }

    pub fn with(model: &[u8], how: RuntimeParams) -> Result<Self, String> {
        let params = DfParams::from_bytes(model).map_err(|e| format!("{e:#}"))?;
        let net = DfTract::new(params, &how).map_err(|e| format!("{e:#}"))?;
        if net.hop_size != STEP || net.sr != 48000 {
            return Err(format!("a step of {} at {} Hz", net.hop_size, net.sr));
        }
        Ok(Self { net, heard: vec![0.; STEP] })
    }

    /// Another one for another channel, without reading the networks again.
    pub fn twin(&self) -> Self {
        Self { net: self.net.clone(), heard: vec![0.; STEP] }
    }

    /// How many samples later it answers than it hears: half a window, and the steps it looks ahead.
    pub fn late(&self) -> usize {
        self.net.fft_size - self.net.hop_size + self.net.lookahead * self.net.hop_size
    }

    /// Puts the voice in the place of what was heard. `sound` holds whole steps.
    pub fn clean(&mut self, sound: &mut [f32]) -> Result<(), String> {
        for step in sound.chunks_exact_mut(STEP) {
            self.heard.copy_from_slice(step);
            let heard = ArrayView2::from_shape((1, STEP), &self.heard).map_err(|e| e.to_string())?;
            let voice = ArrayViewMut2::from_shape((1, STEP), step).map_err(|e| e.to_string())?;
            self.net.process(heard, voice).map_err(|e| format!("{e:#}"))?;
        }
        Ok(())
    }
}

// What Kotlin calls. Nothing may unwind into Java: what goes wrong is a number below zero.

unsafe fn memory<'a>(env: *mut JNIEnv, buffer: jobject, bytes: usize) -> Option<&'a mut [u8]> {
    let at = ((**env).v1_4.GetDirectBufferAddress)(env, buffer) as *mut u8;
    let room = ((**env).v1_4.GetDirectBufferCapacity)(env, buffer);
    if at.is_null() || room < bytes as jlong {
        return None;
    }
    Some(std::slice::from_raw_parts_mut(at, bytes))
}

/// The engine for one channel, or 0.
///
/// # Safety
/// Called by Java with a direct buffer.
#[no_mangle]
pub unsafe extern "system" fn Java_cc_yapcam_yapclear_Engine_open(env: *mut JNIEnv, _: jclass, model: jobject, size: jint) -> jlong {
    let Some(model) = memory(env, model, size.max(0) as usize) else { return 0 };
    match catch_unwind(AssertUnwindSafe(|| Voice::new(model))) {
        Ok(Ok(voice)) => Box::into_raw(Box::new(voice)) as jlong,
        _ => 0,
    }
}

/// # Safety
/// `voice` came from `open` or `twin` and was not closed.
#[no_mangle]
pub unsafe extern "system" fn Java_cc_yapcam_yapclear_Engine_twin(_: *mut JNIEnv, _: jclass, voice: jlong) -> jlong {
    let Some(voice) = (voice as *const Voice).as_ref() else { return 0 };
    match catch_unwind(AssertUnwindSafe(|| voice.twin())) {
        Ok(twin) => Box::into_raw(Box::new(twin)) as jlong,
        _ => 0,
    }
}

/// # Safety
/// `voice` came from `open` or `twin` and was not closed.
#[no_mangle]
pub unsafe extern "system" fn Java_cc_yapcam_yapclear_Engine_late(_: *mut JNIEnv, _: jclass, voice: jlong) -> jint {
    (voice as *const Voice).as_ref().map_or(-1, |v| v.late() as jint)
}

/// Cleans `steps` steps of floats in place; 0 when it did.
///
/// # Safety
/// `voice` came from `open` or `twin`, was not closed, and is used by one thread at a time; `sound` is a direct buffer.
#[no_mangle]
pub unsafe extern "system" fn Java_cc_yapcam_yapclear_Engine_clean(env: *mut JNIEnv, _: jclass, voice: jlong, sound: jobject, steps: jint) -> jint {
    let Some(voice) = (voice as *mut Voice).as_mut() else { return -1 };
    let samples = steps.max(0) as usize * STEP;
    let Some(bytes) = memory(env, sound, samples * 4) else { return -2 };
    if bytes.as_ptr() as usize % std::mem::align_of::<f32>() != 0 {
        return -3;
    }
    let sound = std::slice::from_raw_parts_mut(bytes.as_mut_ptr() as *mut f32, samples);
    match catch_unwind(AssertUnwindSafe(|| voice.clean(sound))) {
        Ok(Ok(())) => 0,
        Ok(Err(_)) => -4,
        Err(_) => -5,
    }
}

/// # Safety
/// `voice` came from `open` or `twin`, and is not used again.
#[no_mangle]
pub unsafe extern "system" fn Java_cc_yapcam_yapclear_Engine_close(_: *mut JNIEnv, _: jclass, voice: jlong) {
    if voice != 0 {
        let _ = catch_unwind(AssertUnwindSafe(|| drop(Box::from_raw(voice as *mut Voice))));
    }
}
