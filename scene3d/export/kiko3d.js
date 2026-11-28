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
  // Kiko (kid)
  skin: "#f4c9a3",
  blush: "#ff9a9a",
  hair: "#4a2f22",
  ink: "#1d1d24",
  white: "#fbfbf8",
  hoodie: "#3fae5a",
  shorts: "#b89c6a",
  cap: "#ff6b3d",
  sneaker: "#e84a4a",
  backpack: "#ffc845"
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
function createKiko() {
  const s = createSkeleton("kiko", "Kiko", {
    hipX: 0.1,
    hipY: 0.62,
    shoulderX: 0.25,
    shoulderY: 1.06,
    neckY: 1.14
  });
  const sphere = Geo.sphere();
  const skin = Mat.toon(Palette.skin);
  const hoodie = Mat.toon(Palette.hoodie);
  const white = Mat.toon(Palette.white);
  const shorts = Mat.toon(Palette.shorts);
  const hair = Mat.toon(Palette.hair);
  const ink = Mat.toon(Palette.ink);
  const cap = Mat.toon(Palette.cap);
  eachSide(s.legL, s.legR, (hip) => {
    part(hip, Geo.cylinder(0.11, 0.1, 0.18), shorts, { pos: [0, -0.07, 0] });
    part(hip, Geo.capsule(0.055, 0.22), skin, { pos: [0, -0.32, 0] });
    part(hip, Geo.cylinder(0.06, 0.06, 0.06), white, { pos: [0, -0.48, 0] });
    part(hip, sphere, Mat.toon(Palette.sneaker), { pos: [0, -0.55, 0.04], scale: [0.085, 0.06, 0.14] });
    part(hip, Geo.cylinder(0.09, 0.09, 0.03), white, {
      pos: [0, -0.595, 0.04],
      scale: [1, 1, 1.55],
      name: "sole"
    });
  });
  const b = s.body;
  part(b, Geo.cylinder(0.19, 0.2, 0.14), shorts, { pos: [0, 0.66, 0] });
  part(b, Geo.capsule(0.2, 0.22), hoodie, { pos: [0, 0.9, 0], name: "hoodie" });
  for (const y of [0.82, 0.92]) {
    part(b, Geo.cylinder(0.205, 0.205, 0.04), white, { pos: [0, y, 0], name: "stripe" });
  }
  part(b, Geo.box(0.22, 0.08, 0.04), hoodie, { pos: [0, 0.77, 0.19], rot: [-0.15, 0, 0], name: "pocket" });
  part(b, Geo.torus(0.13, 0.055), hoodie, { pos: [0, 1.1, -0.07], rot: [Math.PI / 2 - 0.35, 0, 0], name: "hood" });
  for (const side of [1, -1]) {
    part(b, Geo.cylinder(8e-3, 8e-3, 0.12), white, { pos: [0.05 * side, 1.02, 0.19], name: "drawstring" });
  }
  part(b, Geo.box(0.3, 0.32, 0.14), Mat.toon(Palette.backpack), { pos: [0, 0.92, -0.24], name: "backpack" });
  part(b, Geo.box(0.22, 0.1, 0.04), Mat.toon(Palette.cap), { pos: [0, 0.85, -0.32] });
  for (const side of [1, -1]) {
    part(b, Geo.box(0.04, 0.3, 0.02), ink, { pos: [0.12 * side, 0.94, 0.18], rot: [-0.1, 0, 0] });
  }
  eachSide(s.armL, s.armR, (shoulder) => {
    part(shoulder, sphere, hoodie, { scale: 0.075 });
    part(shoulder, Geo.capsule(0.065, 0.2), hoodie, { pos: [0, -0.15, 0] });
    part(shoulder, Geo.cylinder(0.068, 0.068, 0.04), white, { pos: [0, -0.29, 0] });
    part(shoulder, sphere, skin, { pos: [0, -0.35, 0], scale: 0.06, name: "hand" });
  });
  const h = s.head;
  part(h, Geo.cylinder(0.06, 0.07, 0.08), skin, { pos: [0, 0.02, 0] });
  part(h, sphere, skin, { pos: [0, 0.28, 0], scale: [0.3, 0.29, 0.28], name: "face" });
  for (const side of [1, -1]) {
    part(h, sphere, skin, { pos: [0.29 * side, 0.27, 0], scale: [0.04, 0.06, 0.04], name: "ear" });
    part(h, Geo.circle(0.04, 24), Mat.toon(Palette.blush), {
      pos: [0.16 * side, 0.2, 0.245],
      rot: [0, 0.55 * side, 0],
      shadow: false
    });
    part(h, Geo.box(0.08, 0.018, 0.02), hair, {
      pos: [0.1 * side, 0.4, 0.262],
      rot: [-0.25, 0, -0.12 * side],
      shadow: false,
      name: "brow"
    });
  }
  const eyes = [1, -1].map((side) => {
    const eye = part(h, sphere, ink, {
      pos: [0.1 * side, 0.3, 0.262],
      scale: [0.034, 0.05, 0.02],
      shadow: false,
      name: "eye"
    });
    part(eye, sphere, Mat.glow(Palette.white), { pos: [0.35, 0.4, 0.8], scale: 0.35, shadow: false });
    return eye;
  });
  part(h, sphere, skin, { pos: [0, 0.25, 0.285], scale: 0.025, shadow: false, name: "nose" });
  part(h, Geo.torus(0.04, 8e-3, Math.PI), ink, {
    pos: [0, 0.18, 0.262],
    rot: [0.3, 0, Math.PI],
    shadow: false,
    name: "smile"
  });
  part(h, sphere, hair, { pos: [0, 0.32, -0.05], scale: [0.31, 0.27, 0.27] });
  for (const [x, z, r] of [
    [0.24, -0.08, 0.6],
    [-0.24, -0.08, -0.6],
    [0, -0.24, 0]
  ]) {
    part(h, Geo.cone(0.06, 0.14), hair, { pos: [x, 0.18, z], rot: [z < -0.2 ? 0.6 : 0, 0, r + Math.PI] });
  }
  for (const x of [-0.12, 0, 0.12]) {
    part(h, Geo.cone(0.05, 0.11), hair, {
      pos: [x, 0.47, 0.22],
      rot: [2.3, 0, x * -2],
      shadow: false,
      name: "fringe"
    });
  }
  part(h, Geo.dome(), cap, { pos: [0, 0.38, -0.01], scale: [0.315, 0.25, 0.305], rot: [-0.08, 0, 0], name: "cap" });
  part(h, Geo.cylinder(0.17, 0.17, 0.02), cap, {
    pos: [0, 0.405, 0.25],
    scale: [1, 1, 0.9],
    rot: [0.12, 0, 0],
    name: "brim"
  });
  part(h, sphere, cap, { pos: [0, 0.63, -0.03], scale: 0.025 });
  return { ...s, eyes, armRest: 0.18, focusHeight: 1.05 };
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
const build = castBuilder(createKiko);
const name = "kiko3d";
export {
  build,
  name
};
