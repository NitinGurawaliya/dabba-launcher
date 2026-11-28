import * as THREE from 'three';

export type Vec3 = [number, number, number];

export interface PartOptions {
  pos?: Vec3;
  scale?: Vec3 | number;
  rot?: Vec3;
  /** Defaults to true; tiny face details turn this off to avoid shadow acne. */
  shadow?: boolean;
  name?: string;
}

/** Creates a mesh from shared geometry/material and places it inside `parent`. */
export function part(
  parent: THREE.Object3D,
  geometry: THREE.BufferGeometry,
  material: THREE.Material,
  { pos, scale, rot, shadow = true, name }: PartOptions = {},
): THREE.Mesh {
  const mesh = new THREE.Mesh(geometry, material);
  if (pos) mesh.position.set(...pos);
  if (rot) mesh.rotation.set(...rot);
  if (typeof scale === 'number') mesh.scale.setScalar(scale);
  else if (scale) mesh.scale.set(...scale);
  mesh.castShadow = shadow;
  mesh.receiveShadow = shadow;
  if (name) mesh.name = name;
  parent.add(mesh);
  return mesh;
}

/** An empty group used as a joint/pivot; children hang off it. */
export function pivot(parent: THREE.Object3D, name: string, pos: Vec3 = [0, 0, 0]): THREE.Group {
  const group = new THREE.Group();
  group.name = name;
  group.position.set(...pos);
  parent.add(group);
  return group;
}
