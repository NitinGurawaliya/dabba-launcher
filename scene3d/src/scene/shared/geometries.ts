import * as THREE from 'three';

/**
 * Process-wide geometry cache. Every builder asks for geometry through `Geo`, so identical
 * shapes (eyes, hands, limbs…) share one GPU buffer across characters and props.
 * Geometries are only freed by `disposeGeometries()`, which the app calls on teardown.
 */
const cache = new Map<string, THREE.BufferGeometry>();

function cached<T extends THREE.BufferGeometry>(key: string, make: () => T): T {
  let geometry = cache.get(key) as T | undefined;
  if (!geometry) {
    geometry = make();
    cache.set(key, geometry);
  }
  return geometry;
}

export const Geo = {
  /** Unit sphere (radius 1); scale the mesh to size it so all spheres share one buffer. */
  sphere: (w = 32, h = 24) => cached(`sphere:${w}:${h}`, () => new THREE.SphereGeometry(1, w, h)),
  /** Unit upper hemisphere (dome), used for hair and caps. */
  dome: () =>
    cached('dome', () => new THREE.SphereGeometry(1, 32, 16, 0, Math.PI * 2, 0, Math.PI / 2)),
  capsule: (radius: number, length: number) =>
    cached(`capsule:${radius}:${length}`, () => new THREE.CapsuleGeometry(radius, length, 8, 20)),
  cylinder: (top: number, bottom: number, height: number, segments = 28) =>
    cached(
      `cyl:${top}:${bottom}:${height}:${segments}`,
      () => new THREE.CylinderGeometry(top, bottom, height, segments),
    ),
  torus: (radius: number, tube: number, arc = Math.PI * 2) =>
    cached(`torus:${radius}:${tube}:${arc}`, () => new THREE.TorusGeometry(radius, tube, 14, 40, arc)),
  box: (w: number, h: number, d: number) =>
    cached(`box:${w}:${h}:${d}`, () => new THREE.BoxGeometry(w, h, d)),
  cone: (radius: number, height: number) =>
    cached(`cone:${radius}:${height}`, () => new THREE.ConeGeometry(radius, height, 16)),
  circle: (radius: number, segments = 64) =>
    cached(`circle:${radius}:${segments}`, () => new THREE.CircleGeometry(radius, segments)),
  /** One-off geometry that still goes through the cache so teardown frees it. */
  custom: <T extends THREE.BufferGeometry>(key: string, make: () => T) => cached(`custom:${key}`, make),
};

export function disposeGeometries(): void {
  cache.forEach((geometry) => geometry.dispose());
  cache.clear();
}
