import type * as T from 'three';

/**
 * Stand-in for `three` used only by the export build (vite.export.config / scripts/build-export.mjs
 * alias `three` to this file). The character builders keep their normal `import * as THREE from
 * 'three'`, but in the exported module those names resolve to these live bindings, which
 * `installThree()` fills from whatever THREE instance the caller passes to `build(THREE)`.
 * That keeps one source of truth for the rigs and lets the party-mode renderer use its own r160.
 *
 * Only the classes/constants the character builders use are listed. Everything here exists in r160.
 */
export let Group: typeof T.Group;
export let Mesh: typeof T.Mesh;
export let SphereGeometry: typeof T.SphereGeometry;
export let CapsuleGeometry: typeof T.CapsuleGeometry;
export let CylinderGeometry: typeof T.CylinderGeometry;
export let TorusGeometry: typeof T.TorusGeometry;
export let BoxGeometry: typeof T.BoxGeometry;
export let ConeGeometry: typeof T.ConeGeometry;
export let CircleGeometry: typeof T.CircleGeometry;
export let MeshToonMaterial: typeof T.MeshToonMaterial;
export let MeshBasicMaterial: typeof T.MeshBasicMaterial;
export let DataTexture: typeof T.DataTexture;
export let RedFormat: typeof T.RedFormat;
export let NearestFilter: typeof T.NearestFilter;

export function installThree(three: typeof T): void {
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
    NearestFilter,
  } = three);
}
