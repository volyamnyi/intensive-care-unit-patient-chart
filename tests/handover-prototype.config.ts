import { defineConfig } from '@playwright/test';

// Opt-in UX checks only. No auth setup, MIS, LDAP or backend dependencies.
// Not a project in the clinical E2E suite; does not certify server behavior.
export default defineConfig({
  testDir: './prototypes',
  testMatch: 'handover.spec.ts',
  workers: 1,
  retries: 0,
  reporter: 'list',
  use: { baseURL: 'http://127.0.0.1:5173', locale: 'uk', screenshot: 'only-on-failure' },
  webServer: {
    command: 'npm --prefix ../frontend run dev -- --host 127.0.0.1 --port 5173 --strictPort',
    url: 'http://127.0.0.1:5173/handover-prototype.html',
    reuseExistingServer: true,
  },
  projects: [360, 768, 1280].map(width => ({
    name: `prototype-${width}`,
    use: { browserName: 'chromium' as const, viewport: { width, height: 900 } },
  })),
});
