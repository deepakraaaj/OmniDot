//! `--bench`: how many frames are late while ticking, scrolling and moving. Uses its own temporary goals.

use std::{
    f32::consts::TAU,
    time::{Duration, Instant},
};

use eframe::egui::{self, vec2};

const PHASES: [(&str, f32); 3] = [("ticks", 15.0), ("scroll", 10.0), ("move", 10.0)];
const WARM_UP: f32 = 2.0;

pub struct Bench {
    started: Instant,
    last: Option<Instant>,
    frames: [Vec<Duration>; 3],
    ticks: u32,
}

pub enum Step {
    Tick(usize),
    Scroll(f32),
    /// Pixels away from the starting position.
    Move(i32, i32),
    Nothing,
    Finished,
}

impl Bench {
    pub fn new() -> Self {
        Self { started: Instant::now(), last: None, frames: Default::default(), ticks: 0 }
    }

    pub fn step(&mut self) -> Step {
        let now = Instant::now();
        let gap = self.last.replace(now).map(|last| now - last);
        let mut t = (now - self.started).as_secs_f32() - WARM_UP;
        if t < 0.0 {
            return Step::Nothing;
        }
        for (phase, (_, seconds)) in PHASES.iter().enumerate() {
            if t < *seconds {
                self.frames[phase].extend(gap);
                return match phase {
                    0 if t > self.ticks as f32 * 0.4 => {
                        self.ticks += 1;
                        Step::Tick(self.ticks as usize * 5 % 12)
                    }
                    0 => Step::Nothing,
                    1 => Step::Scroll(if t % 4.0 < 2.0 { -8.0 } else { 8.0 }),
                    _ => Step::Move((-200.0 + 200.0 * (t * TAU / 4.0).cos()) as i32, (100.0 * (t * TAU / 4.0).sin()) as i32),
                };
            }
            t -= seconds;
        }
        Step::Finished
    }

    pub fn report(&self) {
        for ((name, _), frames) in PHASES.iter().zip(&self.frames) {
            let late = frames.iter().filter(|f| f.as_millis() > 25).count();
            let worst = frames.iter().max().map_or(0, |f| f.as_millis());
            let share = 100.0 * late as f32 / frames.len().max(1) as f32;
            println!("{name}: {} frames, {late} late ({share:.2}%), worst {worst} ms", frames.len());
        }
    }
}

pub fn wheel(points: f32) -> egui::Event {
    egui::Event::MouseWheel {
        unit: egui::MouseWheelUnit::Point,
        delta: vec2(0.0, points),
        phase: egui::TouchPhase::Move,
        modifiers: Default::default(),
    }
}
