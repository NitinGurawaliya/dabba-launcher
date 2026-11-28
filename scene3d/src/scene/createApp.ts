import * as THREE from 'three';
import { OrbitControls } from 'three/examples/jsm/controls/OrbitControls.js';
import { createOverlay } from '../ui/overlay';
import { CameraDirector } from './cameraDirector';
import { CAST, CharacterAnimator } from './characters';
import { createPortal } from './props/portal';
import { disposeGeometries, Geo } from './shared/geometries';
import { disposeMaterials, Mat, Palette as C } from './shared/materials';

export interface App {
  dispose(): void;
}

const OVERVIEW_POS = new THREE.Vector3(0, 1.7, 5.4);
const OVERVIEW_TARGET = new THREE.Vector3(0, 0.95, 0);

export function createApp(container: HTMLElement): App {
  // Renderer
  const renderer = new THREE.WebGLRenderer({ antialias: true });
  renderer.setPixelRatio(Math.min(window.devicePixelRatio, 2));
  renderer.shadowMap.enabled = true;
  renderer.shadowMap.type = THREE.PCFSoftShadowMap;
  container.append(renderer.domElement);

  // Scene and camera
  const scene = new THREE.Scene();
  scene.background = new THREE.Color(C.sky);
  scene.fog = new THREE.Fog(C.sky, 9, 20);

  const camera = new THREE.PerspectiveCamera(40, 1, 0.1, 60);
  camera.position.copy(OVERVIEW_POS);

  const controls = new OrbitControls(camera, renderer.domElement);
  controls.target.copy(OVERVIEW_TARGET);
  controls.enableDamping = true;
  controls.minDistance = 1.4;
  controls.maxDistance = 12;
  controls.maxPolarAngle = Math.PI / 2 - 0.04;
  const director = new CameraDirector(camera, controls);

  // Soft anime-style lighting: sky/ground fill, warm shadow-casting key, cool rim.
  scene.add(new THREE.HemisphereLight('#ffffff', '#cbb9ec', 1.4));
  const key = new THREE.DirectionalLight('#fff3e2', 2.4);
  key.position.set(3.5, 7, 5);
  key.castShadow = true;
  key.shadow.mapSize.set(2048, 2048);
  key.shadow.camera.left = key.shadow.camera.bottom = -4;
  key.shadow.camera.right = key.shadow.camera.top = 4;
  key.shadow.camera.near = 1;
  key.shadow.camera.far = 20;
  key.shadow.bias = -0.0004;
  key.shadow.normalBias = 0.02;
  key.shadow.radius = 4;
  scene.add(key);
  const rim = new THREE.DirectionalLight('#bfe3ff', 0.9);
  rim.position.set(-4, 3, -5);
  scene.add(rim);

  // Stage
  const ground = new THREE.Mesh(Geo.circle(9), Mat.toon(C.ground));
  ground.rotation.x = -Math.PI / 2;
  ground.receiveShadow = true;
  scene.add(ground);
  const ring = new THREE.Mesh(Geo.torus(2.6, 0.02), Mat.toon(C.groundRing));
  ring.rotation.x = -Math.PI / 2;
  ring.position.y = 0.005;
  scene.add(ring);

  const portal = createPortal();
  portal.root.position.set(0, 0, -1.9);
  scene.add(portal.root);

  // Characters
  const animators = CAST.map(({ build, x, turn }, i) => {
    const rig = build();
    rig.root.position.x = x;
    rig.root.rotation.y = turn;
    scene.add(rig.root);
    return new CharacterAnimator(rig, i * 1.7);
  });
  const byId = new Map(animators.map((a) => [a.rig.id, a]));

  // Focus and wave actions
  const focus = (id: string | null) => {
    const animator = id ? byId.get(id) : undefined;
    if (!animator) {
      director.flyTo(OVERVIEW_POS, OVERVIEW_TARGET);
    } else {
      const { root, focusHeight } = animator.rig;
      const target = new THREE.Vector3(root.position.x, focusHeight, root.position.z);
      // Stand in front of the character along its facing direction, slightly above eye level.
      const facing = new THREE.Vector3(Math.sin(root.rotation.y), 0, Math.cos(root.rotation.y));
      const pos = target.clone().addScaledVector(facing, 2.6).add(new THREE.Vector3(0, 0.35, 0));
      director.flyTo(pos, target);
    }
    overlay.setFocused(animator ? id : null);
  };
  const wave = (id: string | null) => {
    if (id) byId.get(id)?.wave();
    else animators.forEach((a) => a.wave());
  };
  const overlay = createOverlay(container, {
    characters: animators.map((a) => ({ id: a.rig.id, label: a.rig.label })),
    onFocus: focus,
    onWave: wave,
  });

  // Click a character to make it wave (ignored if the pointer moved, i.e. an orbit drag).
  const raycaster = new THREE.Raycaster();
  const pointer = new THREE.Vector2();
  let downAt: { x: number; y: number } | null = null;
  const onPointerDown = (e: PointerEvent) => (downAt = { x: e.clientX, y: e.clientY });
  const onPointerUp = (e: PointerEvent) => {
    if (!downAt || Math.hypot(e.clientX - downAt.x, e.clientY - downAt.y) > 5) return;
    downAt = null;
    const rect = renderer.domElement.getBoundingClientRect();
    pointer.set(((e.clientX - rect.left) / rect.width) * 2 - 1, -((e.clientY - rect.top) / rect.height) * 2 + 1);
    raycaster.setFromCamera(pointer, camera);
    const hits = raycaster.intersectObjects(animators.map((a) => a.rig.root), true);
    for (let o: THREE.Object3D | null = hits[0]?.object ?? null; o; o = o.parent) {
      const id = o.userData.characterId as string | undefined;
      if (id) return wave(id);
    }
  };
  renderer.domElement.addEventListener('pointerdown', onPointerDown);
  renderer.domElement.addEventListener('pointerup', onPointerUp);

  // Resize
  const resize = () => {
    const { clientWidth: w, clientHeight: h } = container;
    if (!w || !h) return;
    renderer.setSize(w, h, false);
    camera.aspect = w / h;
    camera.updateProjectionMatrix();
  };
  const resizeObserver = new ResizeObserver(resize);
  resizeObserver.observe(container);
  resize();

  // Loop
  const clock = new THREE.Clock();
  renderer.setAnimationLoop(() => {
    const delta = Math.min(clock.getDelta(), 0.1);
    const time = clock.elapsedTime;
    for (const a of animators) a.update(time, delta);
    portal.update(time, delta);
    director.update(delta);
    controls.update();
    renderer.render(scene, camera);
  });

  return {
    dispose() {
      renderer.setAnimationLoop(null);
      resizeObserver.disconnect();
      renderer.domElement.removeEventListener('pointerdown', onPointerDown);
      renderer.domElement.removeEventListener('pointerup', onPointerUp);
      overlay.dispose();
      director.dispose();
      controls.dispose();
      scene.clear();
      // Geometries/materials are shared via caches, so free them once here, not per mesh.
      disposeGeometries();
      disposeMaterials();
      renderer.dispose();
      renderer.domElement.remove();
    },
  };
}
