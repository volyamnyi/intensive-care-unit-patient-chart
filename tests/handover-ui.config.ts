import { defineConfig, devices } from '@playwright/test';

/** Hermetic browser UI contracts only, not backend/auth integration or a clinical pilot. */
export default defineConfig({
  testDir: './specs/handover-ui',
  fullyParallel: false,
  workers: 1,
  retries: 0,
  timeout: 30000,
  reporter: 'list',
  outputDir: './test-results/handover-ui',
  use: {
    ...devices['Desktop Chrome'],
    baseURL: 'http://127.0.0.1:5189',
    trace: 'retain-on-failure',
    video: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
  webServer: {
    command: 'npm run dev -- --host 127.0.0.1 --port 5189 --strictPort',
    cwd: '../frontend',
    url: 'http://127.0.0.1:5189',
    reuseExistingServer: false,
    timeout: 60000,
  },
});
