import type { CharacterRig } from './types';

const WAVE_DURATION = 2.6;
const RAISE_TIME = 0.35;
const LOWER_TIME = 0.45;
const BLINK_TIME = 0.14;

const clamp01 = (x: number) => Math.min(Math.max(x, 0), 1);
const smooth = (x: number) => {
  const c = clamp01(x);
  return c * c * (3 - 2 * c);
};
const lerp = (a: number, b: number, t: number) => a + (b - a) * t;

/** Drives idle breathing, arm sway, blinking and the wave gesture for any CharacterRig. */
export class CharacterAnimator {
  private waveClock = -1;
  private blinkIn: number;
  private blinkClock = -1;
  private readonly eyeBaseY: number[];

  constructor(
    readonly rig: CharacterRig,
    private readonly phase = 0,
  ) {
    this.blinkIn = 1.5 + phase;
    this.eyeBaseY = rig.eyes.map((eye) => eye.scale.y);
  }

  wave(): void {
    // Restart only if idle or already lowering, so repeated clicks don't stutter.
    if (this.waveClock < 0 || this.waveClock > WAVE_DURATION - LOWER_TIME) this.waveClock = 0;
  }

  update(time: number, delta: number): void {
    const { rig } = this;
    const p = time + this.phase;

    // Breathing: slight vertical bob plus squash and stretch.
    const breath = Math.sin(p * 2.1);
    rig.body.position.y = breath * 0.012;
    rig.body.scale.set(1 - breath * 0.006, 1 + breath * 0.01, 1 - breath * 0.006);

    // Wave envelope 0 → 1 → 0, with a fast side-to-side oscillation while raised.
    let w = 0;
    let osc = 0;
    if (this.waveClock >= 0) {
      this.waveClock += delta;
      const c = this.waveClock;
      w = smooth(c / RAISE_TIME) * (1 - smooth((c - (WAVE_DURATION - LOWER_TIME)) / LOWER_TIME));
      osc = Math.sin((c - RAISE_TIME) * 11);
      if (c >= WAVE_DURATION) this.waveClock = -1;
    }

    const sway = Math.sin(p * 1.4) * 0.07;
    const breatheArm = Math.sin(p * 2.1) * 0.02;
    rig.armL.rotation.set(sway, 0, rig.armRest + breatheArm);
    rig.armR.rotation.set(
      lerp(-sway, 0.35, w),
      0,
      lerp(-rig.armRest - breatheArm, -2.55 + osc * 0.35, w),
    );

    rig.head.rotation.set(
      Math.sin(p * 0.7) * 0.03 - w * 0.06,
      Math.sin(p * 0.5) * 0.12,
      Math.sin(p * 0.9) * 0.04 + w * 0.14,
    );

    rig.legL.rotation.x = Math.sin(p * 1.4) * 0.025;
    rig.legR.rotation.x = -Math.sin(p * 1.4) * 0.025;

    this.updateBlink(delta);
    rig.extras?.(time, delta);
  }

  private updateBlink(delta: number): void {
    let open = 1;
    if (this.blinkClock >= 0) {
      this.blinkClock += delta;
      open = Math.abs(1 - (2 * this.blinkClock) / BLINK_TIME);
      if (this.blinkClock >= BLINK_TIME) {
        this.blinkClock = -1;
        open = 1;
        this.blinkIn = 2.5 + Math.random() * 3;
      }
    } else if ((this.blinkIn -= delta) <= 0) {
      this.blinkClock = 0;
    }
    const factor = Math.max(open, 0.08);
    this.rig.eyes.forEach((eye, i) => (eye.scale.y = this.eyeBaseY[i] * factor));
  }
}
