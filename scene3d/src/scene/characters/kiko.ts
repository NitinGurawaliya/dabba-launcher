import { Geo } from '../shared/geometries';
import { Mat, Palette as C } from '../shared/materials';
import { part } from '../shared/part';
import { createSkeleton, eachSide } from './skeleton';
import type { CharacterRig } from './types';

/**
 * Kiko: an original chibi kid (the same name as the launcher's 2D dancer). Green-and-white
 * striped hoodie, orange cap, khaki shorts, yellow backpack and red sneakers.
 */
export function createKiko(): CharacterRig {
  const s = createSkeleton('kiko', 'Kiko', {
    hipX: 0.1,
    hipY: 0.62,
    shoulderX: 0.25,
    shoulderY: 1.06,
    neckY: 1.14,
  });
  const sphere = Geo.sphere();
  const skin = Mat.toon(C.skin);
  const hoodie = Mat.toon(C.hoodie);
  const white = Mat.toon(C.white);
  const shorts = Mat.toon(C.shorts);
  const hair = Mat.toon(C.hair);
  const ink = Mat.toon(C.ink);
  const cap = Mat.toon(C.cap);

  // Legs: short leg, skin shin, sock, sneaker with white sole.
  eachSide(s.legL, s.legR, (hip) => {
    part(hip, Geo.cylinder(0.11, 0.1, 0.18), shorts, { pos: [0, -0.07, 0] });
    part(hip, Geo.capsule(0.055, 0.22), skin, { pos: [0, -0.32, 0] });
    part(hip, Geo.cylinder(0.06, 0.06, 0.06), white, { pos: [0, -0.48, 0] });
    part(hip, sphere, Mat.toon(C.sneaker), { pos: [0, -0.55, 0.04], scale: [0.085, 0.06, 0.14] });
    part(hip, Geo.cylinder(0.09, 0.09, 0.03), white, {
      pos: [0, -0.595, 0.04],
      scale: [1, 1, 1.55],
      name: 'sole',
    });
  });

  // Torso: shorts waist, hoodie with stripes, hood, front pocket.
  const b = s.body;
  part(b, Geo.cylinder(0.19, 0.2, 0.14), shorts, { pos: [0, 0.66, 0] });
  part(b, Geo.capsule(0.2, 0.22), hoodie, { pos: [0, 0.9, 0], name: 'hoodie' });
  for (const y of [0.82, 0.92]) {
    part(b, Geo.cylinder(0.205, 0.205, 0.04), white, { pos: [0, y, 0], name: 'stripe' });
  }
  part(b, Geo.box(0.22, 0.08, 0.04), hoodie, { pos: [0, 0.77, 0.19], rot: [-0.15, 0, 0], name: 'pocket' });
  part(b, Geo.torus(0.13, 0.055), hoodie, { pos: [0, 1.1, -0.07], rot: [Math.PI / 2 - 0.35, 0, 0], name: 'hood' });
  for (const side of [1, -1]) {
    part(b, Geo.cylinder(0.008, 0.008, 0.12), white, { pos: [0.05 * side, 1.02, 0.19], name: 'drawstring' });
  }
  // Backpack with straps.
  part(b, Geo.box(0.3, 0.32, 0.14), Mat.toon(C.backpack), { pos: [0, 0.92, -0.24], name: 'backpack' });
  part(b, Geo.box(0.22, 0.1, 0.04), Mat.toon(C.cap), { pos: [0, 0.85, -0.32] });
  for (const side of [1, -1]) {
    part(b, Geo.box(0.04, 0.3, 0.02), ink, { pos: [0.12 * side, 0.94, 0.18], rot: [-0.1, 0, 0] });
  }

  // Arms: sleeve, white cuff, hand.
  eachSide(s.armL, s.armR, (shoulder) => {
    part(shoulder, sphere, hoodie, { scale: 0.075 });
    part(shoulder, Geo.capsule(0.065, 0.2), hoodie, { pos: [0, -0.15, 0] });
    part(shoulder, Geo.cylinder(0.068, 0.068, 0.04), white, { pos: [0, -0.29, 0] });
    part(shoulder, sphere, skin, { pos: [0, -0.35, 0], scale: 0.06, name: 'hand' });
  });

  // Head (pivot at neck).
  const h = s.head;
  part(h, Geo.cylinder(0.06, 0.07, 0.08), skin, { pos: [0, 0.02, 0] });
  part(h, sphere, skin, { pos: [0, 0.28, 0], scale: [0.3, 0.29, 0.28], name: 'face' });
  for (const side of [1, -1]) {
    part(h, sphere, skin, { pos: [0.29 * side, 0.27, 0], scale: [0.04, 0.06, 0.04], name: 'ear' });
    part(h, Geo.circle(0.04, 24), Mat.toon(C.blush), {
      pos: [0.16 * side, 0.2, 0.245],
      rot: [0, 0.55 * side, 0],
      shadow: false,
    });
    part(h, Geo.box(0.08, 0.018, 0.02), hair, {
      pos: [0.1 * side, 0.4, 0.262],
      rot: [-0.25, 0, -0.12 * side],
      shadow: false,
      name: 'brow',
    });
  }
  const eyes = ([1, -1] as const).map((side) => {
    const eye = part(h, sphere, ink, {
      pos: [0.1 * side, 0.3, 0.262],
      scale: [0.034, 0.05, 0.02],
      shadow: false,
      name: 'eye',
    });
    part(eye, sphere, Mat.glow(C.white), { pos: [0.35, 0.4, 0.8], scale: 0.35, shadow: false });
    return eye;
  });
  part(h, sphere, skin, { pos: [0, 0.25, 0.285], scale: 0.025, shadow: false, name: 'nose' });
  part(h, Geo.torus(0.04, 0.008, Math.PI), ink, {
    pos: [0, 0.18, 0.262],
    rot: [0.3, 0, Math.PI],
    shadow: false,
    name: 'smile',
  });

  // Hair: back/side tufts peeking out under the cap, plus fringe.
  part(h, sphere, hair, { pos: [0, 0.32, -0.05], scale: [0.31, 0.27, 0.27] });
  for (const [x, z, r] of [
    [0.24, -0.08, 0.6],
    [-0.24, -0.08, -0.6],
    [0, -0.24, 0],
  ] as const) {
    part(h, Geo.cone(0.06, 0.14), hair, { pos: [x, 0.18, z], rot: [z < -0.2 ? 0.6 : 0, 0, r + Math.PI] });
  }
  for (const x of [-0.12, 0, 0.12]) {
    part(h, Geo.cone(0.05, 0.11), hair, {
      pos: [x, 0.47, 0.22],
      rot: [2.3, 0, x * -2],
      shadow: false,
      name: 'fringe',
    });
  }

  // Cap: dome, brim, button.
  part(h, Geo.dome(), cap, { pos: [0, 0.38, -0.01], scale: [0.315, 0.25, 0.305], rot: [-0.08, 0, 0], name: 'cap' });
  part(h, Geo.cylinder(0.17, 0.17, 0.02), cap, {
    pos: [0, 0.405, 0.25],
    scale: [1, 1, 0.9],
    rot: [0.12, 0, 0],
    name: 'brim',
  });
  part(h, sphere, cap, { pos: [0, 0.63, -0.03], scale: 0.025 });

  return { ...s, eyes, armRest: 0.18, focusHeight: 1.05 };
}
