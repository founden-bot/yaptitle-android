//! Cleans a file of 16-bit samples (one channel, 48 kHz) and says how long it took:
//! measure <model> <in.raw> <out.raw> [post filter] [least dB] [most dB, stage 1] [most dB, stage 2]
use std::time::Instant;

use df::tract::{ReduceMask, RuntimeParams};
use yapclear::{Voice, STEP};

fn main() {
    let args: Vec<String> = std::env::args().collect();
    let number = |i: usize, or: f32| args.get(i).and_then(|a| a.parse().ok()).unwrap_or(or);
    let model = std::fs::read(&args[1]).unwrap();
    let bytes = std::fs::read(&args[2]).unwrap();
    let mut sound: Vec<f32> = bytes.chunks_exact(2).map(|b| i16::from_le_bytes([b[0], b[1]]) as f32 / 32768.).collect();
    let length = sound.len();
    let began = Instant::now();
    let how = RuntimeParams::default_with_ch(1).with_thresholds(number(5, -15.), number(6, 35.), number(7, 35.)).with_post_filter(number(4, 0.)).with_mask_reduce(ReduceMask::NONE);
    let mut voice = Voice::with(&model, how).unwrap();
    let ready = began.elapsed();
    let late = voice.late();
    sound.resize((length + late).div_ceil(STEP) * STEP, 0.);
    let began = Instant::now();
    voice.clean(&mut sound).unwrap();
    let took = began.elapsed().as_secs_f64();
    let out: Vec<u8> = sound[late..late + length].iter().flat_map(|s| ((s.clamp(-1., 1.) * 32767.) as i16).to_le_bytes()).collect();
    std::fs::write(&args[3], out).unwrap();
    println!("{}: ready in {} ms, {:.1} s of sound in {:.2} s: {:.1} times real time, answers {} samples late", args[2], ready.as_millis(), length as f64 / 48000., took, length as f64 / 48000. / took, late);
}
