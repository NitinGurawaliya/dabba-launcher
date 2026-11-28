import { createKiko } from '../scene/characters/kiko';
import { castBuilder } from './castRig';

/** Party-mode rig for Kiko (3D). Usage: `import { build } from './kiko3d.js'; build(THREE)`. */
export const build = castBuilder(createKiko);
export const name = 'kiko3d';
