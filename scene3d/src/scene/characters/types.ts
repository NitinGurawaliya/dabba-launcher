import type * as THREE from 'three';

/**
 * Joint layout shared by every character so one animator can drive them all.
 *
 *   root ─┬─ legL / legR       (hip pivots; stay planted)
 *         └─ body              (breathing / bob)
 *              ├─ armL / armR  (shoulder pivots, arm hangs along -Y)
 *              └─ head         (neck pivot)
 *
 * The character faces +Z. armL sits on +X, armR on -X.
 */
export interface CharacterRig {
  id: string;
  label: string;
  root: THREE.Group;
  body: THREE.Group;
  head: THREE.Group;
  armL: THREE.Group;
  armR: THREE.Group;
  legL: THREE.Group;
  legR: THREE.Group;
  /** Meshes squashed on Y to blink. */
  eyes: THREE.Object3D[];
  /** Resting outward arm angle (radians). */
  armRest: number;
  /** Height (world units) the camera looks at when focusing this character. */
  focusHeight: number;
  /** Per-character extra motion (rotors, antennae…). */
  extras?: (time: number, delta: number) => void;
}

export type Skeleton = Pick<
  CharacterRig,
  'id' | 'label' | 'root' | 'body' | 'head' | 'armL' | 'armR' | 'legL' | 'legR'
>;
