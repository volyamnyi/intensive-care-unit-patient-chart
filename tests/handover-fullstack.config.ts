import { defineConfig, devices } from '@playwright/test';

/** Opt-in full-stack browser acceptance; the launcher script starts the real backend and Vite. */
export default defineConfig({
  testDir: './specs/handover-fullstack',
  fullyParallel: false,
  workers: 1,
  retries: 0,
  timeout: 90000,
  reporter: 'list',
  outputDir: './test-results/handover-fullstack',
  use: {
    ...devices['Desktop Chrome'],
    baseURL: process.env.HANDOVER_E2E_BASE_URL,
    trace: 'retain-on-failure',
    video: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
});