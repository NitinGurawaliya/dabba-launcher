import * as THREE from 'three';
import { Geo } from '../shared/geometries';
import { Mat, Palette as C } from '../shared/materials';
import { part } from '../shared/part';

export interface Prop {
  root: THREE.Group;
  update(time: number, delta: number): void;
}

const WIDTH = 1.7;
const HALF = WIDTH / 2;
const PILLAR_H = 1.9;

/** A freestanding arched portal with an animated swirl and drifting sparkles. */
export function createPortal(): Prop {
  const root = new THREE.Group();
  root.name = 'Portal';
  const frame = Mat.toon(C.portalFrame);
  const stone = Mat.toon(C.portalStone);

  part(root, Geo.box(WIDTH + 0.6, 0.12, 0.6), stone, { pos: [0, 0.06, 0], name: 'base' });
  for (const side of [1, -1]) {
    part(root, Geo.cylinder(0.11, 0.13, PILLAR_H), frame, { pos: [HALF * side, 0.12 + PILLAR_H / 2, 0] });
    part(root, Geo.box(0.32, 0.1, 0.32), stone, { pos: [HALF * side, 0.17, 0] });
  }
  part(root, Geo.torus(HALF, 0.11, Math.PI), frame, { pos: [0, 0.12 + PILLAR_H, 0], name: 'arch' });
  part(root, Geo.sphere(), Mat.toon(C.backpack), { pos: [0, 0.12 + PILLAR_H + HALF + 0.12, 0], scale: 0.08 });

  // Inner surface: rectangle + semicircle shape, filled with an animated swirl shader.
  const inner = Geo.custom('portal:inner', () => {
    const shape = new THREE.Shape();
    shape.moveTo(-HALF, 0);
    shape.lineTo(HALF, 0);
    shape.lineTo(HALF, PILLAR_H);
    shape.absarc(0, PILLAR_H, HALF, 0, Math.PI, false);
    shape.lineTo(-HALF, 0);
    return new THREE.ShapeGeometry(shape, 32);
  });
  const swirl = Mat.custom(
    'portal:swirl',
    () =>
      new THREE.ShaderMaterial({
        uniforms: {
          uTime: { value: 0 },
          uA: { value: new THREE.Color('#9be7ff') },
          uB: { value: new THREE.Color('#c7a6ff') },
        },
        vertexShader: /* glsl */ `
          varying vec2 vPos;
          void main() {
            vPos = position.xy;
            gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0);
          }`,
        fragmentShader: /* glsl */ `
          uniform float uTime;
          uniform vec3 uA;
          uniform vec3 uB;
          varying vec2 vPos;
          void main() {
            vec2 p = vPos - vec2(0.0, 1.2);
            float r = length(p);
            float a = atan(p.y, p.x);
            float s = sin(a * 4.0 + r * 9.0 - uTime * 2.2) * 0.5 + 0.5;
            vec3 col = mix(uA, uB, smoothstep(0.2, 0.8, s));
            col += (1.0 - smoothstep(0.0, 0.9, r)) * 0.35;
            gl_FragColor = vec4(col, 1.0);
          }`,
        side: THREE.DoubleSide,
      }),
  );
  const surface = part(root, inner, swirl, { pos: [0, 0.12, 0], shadow: false, name: 'portalSurface' });

  // Sparkles drifting around the arch.
  const sparkleGeo = Geo.custom('portal:sparkles', () => {
    const count = 60;
    const positions = new Float32Array(count * 3);
    for (let i = 0; i < count; i++) {
      const a = Math.random() * Math.PI * 2;
      const r = 1.1 + Math.random() * 0.6;
      positions.set([Math.cos(a) * r, 1.2 + Math.sin(a) * r * 0.9, (Math.random() - 0.5) * 0.8], i * 3);
    }
    const g = new THREE.BufferGeometry();
    g.setAttribute('position', new THREE.BufferAttribute(positions, 3));
    return g;
  });
  const sparkles = new THREE.Points(
    sparkleGeo,
    Mat.custom(
      'portal:sparkle',
      () => new THREE.PointsMaterial({ color: '#ffffff', size: 0.05, transparent: true, opacity: 0.85, depthWrite: false }),
    ),
  );
  root.add(sparkles);

  const uTime = (surface.material as THREE.ShaderMaterial).uniforms.uTime;
  return {
    root,
    update(time) {
      uTime.value = time;
      sparkles.rotation.z = time * 0.08;
      sparkles.position.y = Math.sin(time * 0.8) * 0.05;
    },
  };
}
