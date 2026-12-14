import react from '@vitejs/plugin-react';
import { defineConfig } from 'vitest/config';

// Отдельный конфиг, чтобы тестовые настройки не попадали в сборку (vite build его не читает).
export default defineConfig({
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  plugins: [react() as any],
  test: {
    environment: 'jsdom',
    setupFiles: ['./src/test/setup.ts'],
    css: false,
    testTimeout: 15000,
  },
});
