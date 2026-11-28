import * as THREE from 'three';
import type { OrbitControls } from 'three/examples/jsm/controls/OrbitControls.js';

const easeInOutCubic = (t: number) => (t < 0.5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2);

/** Smoothly flies the camera + orbit target to a new framing; user drag cancels the flight. */
export class CameraDirector {
  private readonly fromPos = new THREE.Vector3();
  private readonly fromTarget = new THREE.Vector3();
  private readonly toPos = new THREE.Vector3();
  private readonly toTarget = new THREE.Vector3();
  private progress = 1;
  private readonly cancel = () => (this.progress = 1);

  constructor(
    private readonly camera: THREE.PerspectiveCamera,
    private readonly controls: OrbitControls,
    private readonly duration = 1.1,
  ) {
    controls.addEventListener('start', this.cancel);
  }

  flyTo(position: THREE.Vector3, target: THREE.Vector3): void {
    this.fromPos.copy(this.camera.position);
    this.fromTarget.copy(this.controls.target);
    this.toPos.copy(position);
    this.toTarget.copy(target);
    this.progress = 0;
  }

  update(delta: number): void {
    if (this.progress >= 1) return;
    this.progress = Math.min(1, this.progress + delta / this.duration);
    const e = easeInOutCubic(this.progress);
    this.camera.position.lerpVectors(this.fromPos, this.toPos, e);
    this.controls.target.lerpVectors(this.fromTarget, this.toTarget, e);
  }

  dispose(): void {
    this.controls.removeEventListener('start', this.cancel);
  }
}
