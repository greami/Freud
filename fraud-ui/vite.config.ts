import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// In sviluppo le chiamate /api vengono inoltrate al fraud-engine locale (cookie incluso, stessa origine).
export default defineConfig({
  plugins: [react()],
  server: { port: 5173, proxy: { '/api': 'http://localhost:8080' } },
  test: {
    environment: 'jsdom',
    setupFiles: './src/test/setup.ts',
    coverage: {
      provider: 'v8',
      reporter: ['text', 'html', 'json-summary'],
      thresholds: { lines: 80 },
      exclude: ['src/test/**', '**/*.test.{ts,tsx}', '**/*.config.{js,ts}', 'src/main.tsx', 'dist/**'],
    },
  },
});
