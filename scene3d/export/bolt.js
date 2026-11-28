let Group;
let Mesh;
let SphereGeometry;
let CapsuleGeometry;
let CylinderGeometry;
let TorusGeometry;
let BoxGeometry;
let ConeGeometry;
let CircleGeometry;
let MeshToonMaterial;
let MeshBasicMaterial;
let DataTexture;
let RedFormat;
let NearestFilter;
function installThree(three) {
  ({
    Group,
    Mesh,
    SphereGeometry,
    CapsuleGeometry,
    CylinderGeometry,
    TorusGeometry,
    BoxGeometry,
    ConeGeometry,
    CircleGeometry,
    MeshToonMaterial,
    MeshBasicMaterial,
    DataTexture,
    RedFormat,
    NearestFilter
  } = three);
}
const cache$1 = /* @__PURE__ */ new Map();
function cached$1(key, make) {
  let geometry = cache$1.get(key);
  if (!geometry) {
    geometry = make();
    cache$1.set(key, geometry);
  }
  return geometry;
}
const Geo = {
  /** Unit sphere (radius 1); scale the mesh to size it so all spheres share one buffer. */
  sphere: (w = 32, h = 24) => cached$1(`sphere:${w}:${h}`, () => new SphereGeometry(1, w, h)),
  /** Unit upper hemisphere (dome), used for hair and caps. */
  dome: () => cached$1("dome", () => new SphereGeometry(1, 32, 16, 0, Math.PI * 2, 0, Math.PI / 2)),
  capsule: (radius, length) => cached$1(`capsule:${radius}:${length}`, () => new CapsuleGeometry(radius, length, 8, 20)),
  cylinder: (top, bottom, height, segments = 28) => cached$1(
    `cyl:${top}:${bottom}:${height}:${segments}`,
    () => new CylinderGeometry(top, bottom, height, segments)
  ),
  torus: (radius, tube, arc = Math.PI * 2) => cached$1(`torus:${radius}:${tube}:${arc}`, () => new TorusGeometry(radius, tube, 14, 40, arc)),
  box: (w, h, d) => cached$1(`box:${w}:${h}:${d}`, () => new BoxGeometry(w, h, d)),
  cone: (radius, height) => cached$1(`cone:${radius}:${height}`, () => new ConeGeometry(radius, height, 16)),
  circle: (radius, segments = 64) => cached$1(`circle:${radius}:${segments}`, () => new CircleGeometry(radius, segments)),
  /** One-off geometry that still goes through the cache so teardown frees it. */
  custom: (key, make) => cached$1(`custom:${key}`, make)
};
const Palette = {
  // Bolt (boxy robot)
  boltBody: "#f2b632",
  boltDark: "#2e3440",
  boltAccent: "#ff7a59",
  boltGlow: "#7ff6ff",
  metal: "#b9c2cc"
};
const cache = /* @__PURE__ */ new Map();
let gradientMap = null;
function toonRamp() {
  if (!gradientMap) {
    gradientMap = new DataTexture(new Uint8Array([90, 175, 255]), 3, 1, RedFormat);
    gradientMap.minFilter = NearestFilter;
    gradientMap.magFilter = NearestFilter;
    gradientMap.generateMipmaps = false;
    gradientMap.needsUpdate = true;
  }
  return gradientMap;
}
function cached(key, make) {
  let material = cache.get(key);
  if (!material) {
    material = make();
    cache.set(key, material);
  }
  return material;
}
const Mat = {
  /** Shared cel-shaded material per colour. */
  toon: (color) => cached(`toon:${color}`, () => new MeshToonMaterial({ color, gradientMap: toonRamp() })),
  /** Unlit material for glowing bits (eyes, LEDs). */
  glow: (color) => cached(`glow:${color}`, () => new MeshBasicMaterial({ color })),
  custom: (key, make) => cached(`custom:${key}`, make)
};
function part(parent, geometry, material, { pos, scale, rot, shadow = true, name: name2 } = {}) {
  const mesh = new Mesh(geometry, material);
  if (pos) mesh.position.set(...pos);
  if (rot) mesh.rotation.set(...rot);
  if (typeof scale === "number") mesh.scale.setScalar(scale);
  else if (scale) mesh.scale.set(...scale);
  mesh.castShadow = shadow;
  mesh.receiveShadow = shadow;
  if (name2) mesh.name = name2;
  parent.add(mesh);
  return mesh;
}
function pivot(parent, name2, pos = [0, 0, 0]) {
  const group = new Group();
  group.name = name2;
  group.position.set(...pos);
  parent.add(group);
  return group;
}
function createSkeleton(id, label, j) {
  const root = new Group();
  root.name = label;
  root.userData.characterId = id;
  const body = pivot(root, "body");
  return {
    id,
    label,
    root,
    body,
    legL: pivot(root, "legL", [j.hipX, j.hipY, 0]),
    legR: pivot(root, "legR", [-j.hipX, j.hipY, 0]),
    armL: pivot(body, "armL", [j.shoulderX, j.shoulderY, 0]),
    armR: pivot(body, "armR", [-j.shoulderX, j.shoulderY, 0]),
    head: pivot(body, "head", [0, j.neckY, 0])
  };
}
function eachSide(left, right, build2) {
  build2(left, 1);
  build2(right, -1);
}
function createBolt() {
  const s = createSkeleton("bolt", "Bolt", {
    hipX: 0.14,
    hipY: 0.34,
    shoulderX: 0.33,
    shoulderY: 0.82,
    neckY: 0.94
  });
  const sphere = Geo.sphere();
  const body = Mat.toon(Palette.boltBody);
  const dark = Mat.toon(Palette.boltDark);
  const accent = Mat.toon(Palette.boltAccent);
  const metal = Mat.toon(Palette.metal);
  const glow = Mat.glow(Palette.boltGlow);
  eachSide(s.legL, s.legR, (hip) => {
    part(hip, Geo.cylinder(0.055, 0.055, 0.2), dark, { pos: [0, -0.12, 0] });
    part(hip, Geo.box(0.16, 0.1, 0.22), body, { pos: [0, -0.29, 0.03], name: "foot" });
    part(hip, Geo.box(0.17, 0.03, 0.23), dark, { pos: [0, -0.325, 0.03] });
  });
  const b = s.body;
  part(b, Geo.box(0.4, 0.08, 0.3), dark, { pos: [0, 0.37, 0], name: "hipBlock" });
  part(b, Geo.box(0.52, 0.5, 0.36), body, { pos: [0, 0.63, 0], name: "torso" });
  part(b, Geo.box(0.32, 0.26, 0.02), dark, { pos: [0, 0.66, 0.185], name: "chestPanel" });
  for (const x of [-0.08, 0, 0.08]) {
    part(b, sphere, glow, { pos: [x, 0.73, 0.198], scale: [0.025, 0.025, 0.01], shadow: false });
  }
  part(b, Geo.cylinder(0.045, 0.045, 0.03), accent, {
    pos: [0.08, 0.6, 0.2],
    rot: [Math.PI / 2, 0, 0],
    shadow: false,
    name: "dial"
  });
  part(b, Geo.box(0.1, 0.03, 0.015), metal, { pos: [-0.07, 0.6, 0.2], shadow: false });
  for (const side of [1, -1]) {
    for (const y of [0.56, 0.62, 0.68]) {
      part(b, Geo.box(0.015, 0.025, 0.2), dark, { pos: [0.262 * side, y, 0], shadow: false });
    }
  }
  part(b, Geo.cylinder(0.06, 0.07, 0.08), dark, { pos: [0, 0.9, 0], name: "neck" });
  eachSide(s.armL, s.armR, (shoulder) => {
    part(shoulder, sphere, dark, { scale: 0.075 });
    part(shoulder, Geo.cylinder(0.05, 0.05, 0.18), body, { pos: [0, -0.12, 0] });
    part(shoulder, sphere, dark, { pos: [0, -0.23, 0], scale: 0.055 });
    part(shoulder, Geo.cylinder(0.055, 0.05, 0.14), body, { pos: [0, -0.32, 0] });
    part(shoulder, sphere, dark, { pos: [0, -0.43, 0], scale: [0.07, 0.06, 0.07], name: "hand" });
  });
  const h = s.head;
  part(h, Geo.box(0.46, 0.36, 0.38), body, { pos: [0, 0.2, 0], name: "headBox" });
  part(h, Geo.box(0.36, 0.22, 0.02), dark, { pos: [0, 0.2, 0.195], name: "screen" });
  const eyes = [1, -1].map(
    (side) => part(h, sphere, glow, {
      pos: [0.08 * side, 0.22, 0.207],
      scale: [0.045, 0.055, 0.01],
      shadow: false,
      name: "eye"
    })
  );
  part(h, Geo.box(0.1, 0.015, 0.01), glow, { pos: [0, 0.14, 0.207], shadow: false, name: "mouth" });
  for (const side of [1, -1]) {
    part(h, Geo.cylinder(0.05, 0.05, 0.04), accent, {
      pos: [0.25 * side, 0.2, 0],
      rot: [0, 0, Math.PI / 2],
      name: "earBolt"
    });
  }
  part(h, Geo.box(0.3, 0.03, 0.26), dark, { pos: [0, 0.395, 0], name: "headCap" });
  const antenna = pivot(h, "antenna", [0.1, 0.41, 0]);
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
    }
  };
}
function castBuilder(create) {
  return function build2(three) {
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
      armRest: rig.armRest
    };
  };
}
const build = castBuilder(createBolt);
const name = "bolt";
export {
  build,
  name
};
