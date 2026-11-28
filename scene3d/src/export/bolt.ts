import { createBolt } from '../scene/characters/bolt';
import { castBuilder } from './castRig';

/** Party-mode rig for Bolt. Usage: `import { build } from './bolt.js'; build(THREE)`. */
export const build = castBuilder(createBolt);
export const name = 'bolt';
