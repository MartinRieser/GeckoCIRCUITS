import fs from 'node:fs';
import path from 'node:path';
import { defineConfig } from 'vitest/config';
import react from '@vitejs/plugin-react';

function loadChangelogMarkdown(): string {
  try {
    const changelogPath = path.resolve(process.cwd(), '../docs/resources/changelog.md');
    return fs.readFileSync(changelogPath, 'utf8');
  } catch {
    return '';
  }
}

export default defineConfig({
  plugins: [react()],
  define: {
    __GECKO_CHANGELOG_MD__: JSON.stringify(loadChangelogMarkdown()),
  },
  // relative asset paths so the built SPA also works when served by
  // Spring Boot under the context path /gecko
  base: './',
  build: {
    chunkSizeWarningLimit: 650,
    rolldownOptions: {
      output: {
        codeSplitting: {
          groups: [
            {
              name: 'vendor-react',
              test: /[\\/]node_modules[\\/](react|react-dom|scheduler)[\\/]/,
            },
          ],
        },
      },
    },
  },
  server: {
    fs: {
      // Allow Vitest cross-layer contract tests to read backend/tests fixtures via ?raw
      allow: [path.resolve(process.cwd(), '..')],
    },
    proxy: {
      // Backend: Spring Boot app with context path /gecko on port 8080
      '/gecko': {
        target: 'http://localhost:8080',
        ws: true,
      },
    },
  },
  test: {
    environment: 'jsdom',
    globals: true,
    coverage: {
      provider: 'v8',
      reporter: ['text', 'json', 'html'],
      include: ['src/**/*.{ts,tsx}'],
      exclude: ['src/main.tsx', 'src/**/*.d.ts'],
      thresholds: {
        statements: 72,
        branches: 65,
        functions: 67,
        lines: 74,
      },
    },
  },
});
