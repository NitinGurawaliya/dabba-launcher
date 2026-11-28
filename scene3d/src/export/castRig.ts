import type * as T from 'three';
import type { CharacterRig } from '../scene/characters/types';
import { installThree } from './three-shim';

/** Joint map expected by the launcher's party-mode renderer (tools/dance-render). */
export interface CastRig {
  root: T.Group;
  torso: T.Group;
  head: T.Group;
  armL: T.Group;
  armR: T.Group;
  hipL: T.Group;
  hipR: T.Group;
  /** Extra info: eye meshes (for blinking) and the natural outward arm angle. */
  eyes: T.Object3D[];
  armRest: number;
}

/**
 * Wraps a character builder as `build(THREE)`: installs the caller's THREE, builds the rig and
 * returns it in neutral pose (all joints zeroed), standing on y=0 and facing +Z.
 */
export function castBuilder(create: () => CharacterRig) {
  return function build(three: typeof T): CastRig {
    installThree(three);
    const rig = create();
    for (const joint of [rig.body, rig.head, rig.armL, rig.armR, rig.legL, rig.legR]) {
      joint.rotation.set(0, 0, 0);
    }
    return {
      root: rig.root,
      torso: rig.body,
      head: rig.head,
      armL: rig.armL,
      armR: rig.armR,
      hipL: rig.legL,
      hipR: rig.legR,
      eyes: rig.eyes,
      armRest: rig.armRest,
    };
  };
}
