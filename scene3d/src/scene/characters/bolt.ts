import { Geo } from '../shared/geometries';
import { Mat, Palette as C } from '../shared/materials';
import { part, pivot } from '../shared/part';
import { createSkeleton, eachSide } from './skeleton';
import type { CharacterRig } from './types';

/**
 * Bolt: an original boxy workshop robot. Mustard box body and head, charcoal joints and
 * chest panel, a screen face with glowing eyes, ear bolts, block feet and one springy antenna.
 * Light body vs dark panels/joints keeps it readable in luminance-only party-mode renders.
 */
export function createBolt(): CharacterRig {
  const s = createSkeleton('bolt', 'Bolt', {
    hipX: 0.14,
    hipY: 0.34,
    shoulderX: 0.33,
    shoulderY: 0.82,
    neckY: 0.94,
  });
  const sphere = Geo.sphere();
  const body = Mat.toon(C.boltBody);
  const dark = Mat.toon(C.boltDark);
  const accent = Mat.toon(C.boltAccent);
  const metal = Mat.toon(C.metal);
  const glow = Mat.glow(C.boltGlow);

  // Legs: short charcoal strut and a chunky block foot.
  eachSide(s.legL, s.legR, (hip) => {
    part(hip, Geo.cylinder(0.055, 0.055, 0.2), dark, { pos: [0, -0.12, 0] });
    part(hip, Geo.box(0.16, 0.1, 0.22), body, { pos: [0, -0.29, 0.03], name: 'foot' });
    part(hip, Geo.box(0.17, 0.03, 0.23), dark, { pos: [0, -0.325, 0.03] });
  });

  // Torso: box with hip block, chest panel, LEDs, dial and side vents.
  const b = s.body;
  part(b, Geo.box(0.4, 0.08, 0.3), dark, { pos: [0, 0.37, 0], name: 'hipBlock' });
  part(b, Geo.box(0.52, 0.5, 0.36), body, { pos: [0, 0.63, 0], name: 'torso' });
  part(b, Geo.box(0.32, 0.26, 0.02), dark, { pos: [0, 0.66, 0.185], name: 'chestPanel' });
  for (const x of [-0.08, 0, 0.08]) {
    part(b, sphere, glow, { pos: [x, 0.73, 0.198], scale: [0.025, 0.025, 0.01], shadow: false });
  }
  part(b, Geo.cylinder(0.045, 0.045, 0.03), accent, {
    pos: [0.08, 0.6, 0.2],
    rot: [Math.PI / 2, 0, 0],
    shadow: false,
    name: 'dial',
  });
  part(b, Geo.box(0.1, 0.03, 0.015), metal, { pos: [-0.07, 0.6, 0.2], shadow: false });
  for (const side of [1, -1]) {
    for (const y of [0.56, 0.62, 0.68]) {
      part(b, Geo.box(0.015, 0.025, 0.2), dark, { pos: [0.262 * side, y, 0], shadow: false });
    }
  }
  part(b, Geo.cylinder(0.06, 0.07, 0.08), dark, { pos: [0, 0.9, 0], name: 'neck' });

  // Arms: shoulder ball, upper arm, elbow, forearm, round grabber hand.
  eachSide(s.armL, s.armR, (shoulder) => {
    part(shoulder, sphere, dark, { scale: 0.075 });
    part(shoulder, Geo.cylinder(0.05, 0.05, 0.18), body, { pos: [0, -0.12, 0] });
    part(shoulder, sphere, dark, { pos: [0, -0.23, 0], scale: 0.055 });
    part(shoulder, Geo.cylinder(0.055, 0.05, 0.14), body, { pos: [0, -0.32, 0] });
    part(shoulder, sphere, dark, { pos: [0, -0.43, 0], scale: [0.07, 0.06, 0.07], name: 'hand' });
  });

  // Head (pivot at neck): box with a screen face.
  const h = s.head;
  part(h, Geo.box(0.46, 0.36, 0.38), body, { pos: [0, 0.2, 0], name: 'headBox' });
  part(h, Geo.box(0.36, 0.22, 0.02), dark, { pos: [0, 0.2, 0.195], name: 'screen' });
  const eyes = ([1, -1] as const).map((side) =>
    part(h, sphere, glow, {
      pos: [0.08 * side, 0.22, 0.207],
      scale: [0.045, 0.055, 0.01],
      shadow: false,
      name: 'eye',
    }),
  );
  part(h, Geo.box(0.1, 0.015, 0.01), glow, { pos: [0, 0.14, 0.207], shadow: false, name: 'mouth' });
  for (const side of [1, -1]) {
    part(h, Geo.cylinder(0.05, 0.05, 0.04), accent, {
      pos: [0.25 * side, 0.2, 0],
      rot: [0, 0, Math.PI / 2],
      name: 'earBolt',
    });
  }
  part(h, Geo.box(0.3, 0.03, 0.26), dark, { pos: [0, 0.395, 0], name: 'headCap' });

  // Single springy antenna, offset to one side.
  const antenna = pivot(h, 'antenna', [0.1, 0.41, 0]);
  part(antenna, Geo.cylinder(0.012, 0.016, 0.2), metal, { pos: [0, 0.1, 0] });
  part(antenna, sphere, accent, { pos: [0, 0.22, 0], scale: 0.04 });

  return {
    ...s,
    eyes,
    armRest: 0.12,
    focusHeight: 0.9,
    extras: (time) => {
      antenna.rotation.z = Math.sin(time * 3.2) * 0.12;
      antenna.rotation.x = Math.sin(time * 2.3) * 0.06;
    },
  };
}
