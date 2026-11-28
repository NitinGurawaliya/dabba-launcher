import * as THREE from 'three';
import { pivot } from '../shared/part';
import type { Skeleton } from './types';

export interface JointLayout {
  hipX: number;
  hipY: number;
  shoulderX: number;
  shoulderY: number;
  neckY: number;
}

/** Builds the empty joint hierarchy described in `types.ts`; builders hang meshes on it. */
export function createSkeleton(id: string, label: string, j: JointLayout): Skeleton {
  const root = new THREE.Group();
  root.name = label;
  root.userData.characterId = id;
  const body = pivot(root, 'body');
  return {
    id,
    label,
    root,
    body,
    legL: pivot(root, 'legL', [j.hipX, j.hipY, 0]),
    legR: pivot(root, 'legR', [-j.hipX, j.hipY, 0]),
    armL: pivot(body, 'armL', [j.shoulderX, j.shoulderY, 0]),
    armR: pivot(body, 'armR', [-j.shoulderX, j.shoulderY, 0]),
    head: pivot(body, 'head', [0, j.neckY, 0]),
  };
}

/** Calls `build` once per side with the joint and a mirror sign (+1 = left/+X, -1 = right/-X). */
export function eachSide(
  left: THREE.Group,
  right: THREE.Group,
  build: (joint: THREE.Group, side: 1 | -1) => void,
): void {
  build(left, 1);
  build(right, -1);
}
