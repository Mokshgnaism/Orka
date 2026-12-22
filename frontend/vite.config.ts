import tailwindcss from '@tailwindcss/vite';
import react from '@vitejs/plugin-react';
import { defineConfig } from 'vitest/config';

/** The API. Going through this server keeps the sign-in cookie on one address. */
const ORKA = process.env.ORKA_API ?? 'http://localhost:4536';
const NOTIFICATIONS = process.env.ORKA_NOTIFICATIONS ?? 'http://localhost:4646';

export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: { port: 8080, strictPort: true, proxy: { '/api/notifications': NOTIFICATIONS, '/ws': { target: NOTIFICATIONS, ws: true }, '/api': ORKA, '/create': ORKA } },
  test: { include: ['tests/**/*.test.ts'] },
});
