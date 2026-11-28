// Builds one self-contained, dependency-free ES module per character into scene3d/export/.
// `three` is aliased to src/export/three-shim.ts, so the output never imports three itself:
// callers pass their own THREE (r160+) to build(THREE).
import { fileURLToPath } from 'node:url';
import { dirname, resolve } from 'node:path';
import { build } from 'vite';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const characters = ['kiko3d', 'bolt'];

for (const [i, name] of characters.entries()) {
  await build({
    root,
    configFile: false,
    logLevel: 'warn',
    resolve: { alias: [{ find: /^three$/, replacement: resolve(root, 'src/export/three-shim.ts') }] },
    build: {
      outDir: resolve(root, 'export'),
      emptyOutDir: i === 0,
      minify: false,
      target: 'es2020',
      lib: {
        entry: resolve(root, `src/export/${name}.ts`),
        formats: ['es'],
        fileName: () => `${name}.js`,
      },
    },
  });
  console.log(`export/${name}.js`);
}
