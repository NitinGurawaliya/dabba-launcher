import * as THREE from 'three';

export const Palette = {
  // Bolt (boxy robot)
  boltBody: '#f2b632',
  boltDark: '#2e3440',
  boltAccent: '#ff7a59',
  boltGlow: '#7ff6ff',
  metal: '#b9c2cc',
  // Kiko (kid)
  skin: '#f4c9a3',
  blush: '#ff9a9a',
  hair: '#4a2f22',
  ink: '#1d1d24',
  white: '#fbfbf8',
  hoodie: '#3fae5a',
  shorts: '#b89c6a',
  cap: '#ff6b3d',
  sneaker: '#e84a4a',
  backpack: '#ffc845',
  // Stage
  ground: '#ece6f4',
  groundRing: '#d9cfea',
  portalFrame: '#7a5cff',
  portalStone: '#cfc6e3',
  sky: '#f3eefb',
} as const;

const cache = new Map<string, THREE.Material>();
let gradientMap: THREE.DataTexture | null = null;

/** 3-step ramp that gives MeshToonMaterial its flat anime-style banding. */
function toonRamp(): THREE.DataTexture {
  if (!gradientMap) {
    gradientMap = new THREE.DataTexture(new Uint8Array([90, 175, 255]), 3, 1, THREE.RedFormat);
    gradientMap.minFilter = THREE.NearestFilter;
    gradientMap.magFilter = THREE.NearestFilter;
    gradientMap.generateMipmaps = false;
    gradientMap.needsUpdate = true;
  }
  return gradientMap;
}

function cached<T extends THREE.Material>(key: string, make: () => T): T {
  let material = cache.get(key) as T | undefined;
  if (!material) {
    material = make();
    cache.set(key, material);
  }
  return material;
}

export const Mat = {
  /** Shared cel-shaded material per colour. */
  toon: (color: string) =>
    cached(`toon:${color}`, () => new THREE.MeshToonMaterial({ color, gradientMap: toonRamp() })),
  /** Unlit material for glowing bits (eyes, LEDs). */
  glow: (color: string) => cached(`glow:${color}`, () => new THREE.MeshBasicMaterial({ color })),
  custom: <T extends THREE.Material>(key: string, make: () => T) => cached(`custom:${key}`, make),
};

export function disposeMaterials(): void {
  cache.forEach((material) => material.dispose());
  cache.clear();
  gradientMap?.dispose();
  gradientMap = null;
}
