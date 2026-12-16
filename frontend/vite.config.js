import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

const here = path.dirname(fileURLToPath(import.meta.url));

/**
 * Build «demo» (GitHub Pages): ogni import di api.js viene rimpiazzato dall'API simulata che gira nel browser.
 * Il codice delle pagine non cambia: stesse schermate, nessun server.
 */
function demoApi() {
  return {
    name: 'teach-english-demo-api',
    enforce: 'pre',
    resolveId(source, importer) {
      if (importer && !importer.includes('node_modules') && /(^|\/)api\.js$/.test(source)) {
        return path.resolve(here, 'src/demo/mockApi.js');
      }
      return null;
    },
  };
}

export default defineConfig(({ mode }) => ({
  base: mode === 'demo' ? './' : '/',     // la demo vive in una sottocartella di github.io
  plugins: [react(), mode === 'demo' ? demoApi() : null].filter(Boolean),
  server: { port: 5173, proxy: { '/api': 'http://localhost:8080', '/actuator': 'http://localhost:8080' } },
  test: { environment: 'node', include: ['src/**/*.test.{js,jsx}'] },
}));
