import { readFileSync } from 'node:fs';
import { defineConfig, type Plugin } from 'vitest/config';
import react from '@vitejs/plugin-react';
import tailwindcss from '@tailwindcss/vite';
import { buildAssetLinks } from './src/lib/assetLinks.ts';

const ASSET_LINKS_PATH = '/.well-known/assetlinks.json';

/** Serves and emits /.well-known/assetlinks.json from config/android-app-links.json. */
function androidAssetLinks(): Plugin {
  const render = () =>
    `${JSON.stringify(
      buildAssetLinks(
        JSON.parse(
          readFileSync(new URL('./config/android-app-links.json', import.meta.url), 'utf8'),
        ) as unknown,
      ),
      null,
      2,
    )}\n`;
  return {
    name: 'handover-android-asset-links',
    configureServer(server) {
      server.middlewares.use(ASSET_LINKS_PATH, (_req, res) => {
        res.setHeader('Content-Type', 'application/json');
        res.end(render());
      });
    },
    generateBundle() {
      this.emitFile({ type: 'asset', fileName: ASSET_LINKS_PATH.slice(1), source: render() });
    },
  };
}

export default defineConfig({
  plugins: [react(), tailwindcss(), androidAssetLinks()],
  server: { port: 5173, strictPort: false },
  build: {
    target: 'es2022',
    // Not `assets`: /assets/… was an address of the app and still leads to /items/….
    assetsDir: 'static',
    sourcemap: false,
  },
  test: {
    environment: 'jsdom',
    globals: true,
    setupFiles: ['./src/test/setup.ts'],
    css: false,
    restoreMocks: true,
  },
});
