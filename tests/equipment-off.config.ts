import { defineConfig, devices } from '@playwright/test';

/**
 * OFF-mode verification for epic #519/#538. Start the OFF backend on :8086 and
 * the OFF preview on :5174 (built with Git unavailable), then run:
 *   npx playwright test -c equipment-off.config.ts
 */
export default defineConfig({
  testDir: './specs/equipment-off',
  fullyParallel: false,
  workers: 1,
  reporter: [['line']],
  use: {
    baseURL: 'http://localhost:5174',
    locale: 'uk',
    trace: 'off',
  },
  projects: [
    {
      name: 'equipment-off-chromium',
      use: { ...devices['Desktop Chrome'] },
    },
  ],
});