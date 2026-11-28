import { createBolt } from './bolt';
import { createKiko } from './kiko';
import type { CharacterRig } from './types';

export { CharacterAnimator } from './animator';
export type { CharacterRig } from './types';

/** Cast list: builder plus stage placement. Add a character here to put it on stage. */
export const CAST: ReadonlyArray<{ build: () => CharacterRig; x: number; turn: number }> = [
  { build: createBolt, x: -0.95, turn: 0.3 },
  { build: createKiko, x: 0.95, turn: -0.3 },
];
