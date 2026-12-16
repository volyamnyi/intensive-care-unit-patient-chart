import { defineConfig } from '@playwright/test';

if (process.env.SPRING_PROFILES_ACTIVE !== 'llp-mssql-lab' ||
    process.env.APP_DATASOURCE_CORE_URL !== 'jdbc:postgresql://127.0.0.1:15433/lab_core') {
  throw new Error('Use docker/mssql/test.ps1 -E2E');
}

export default defineConfig({
  testDir: './specs/llp-lab',
  workers: 1,
  retries: 0,
  timeout: 90000,
  reporter: 'line',
  outputDir: './test-results/llp-lab',
  use: {
    baseURL: 'http://127.0.0.1:15173',
    locale: 'uk', timezoneId: 'Europe/Kyiv',
    trace: 'off', screenshot: 'off', video: 'off',
  },
  webServer: [
    { command: 'node mis-stub/server.cjs', url: 'http://127.0.0.1:9099/health' },
    {
      command: 'java -Duser.timezone=Europe/Kyiv -jar ../backend/app/target/app-1.0.0.jar --server.address=127.0.0.1 --server.port=18085 --logging.level.root=WARN --logging.level.com.superhumans=WARN',
      url: 'http://127.0.0.1:18085/api/users/me', timeout: 120000,
      stderr: 'ignore',
    },
    {
      command: 'node node_modules/vite/bin/vite.js --host 127.0.0.1 --port 15173 --strictPort',
      cwd: '../frontend', url: 'http://127.0.0.1:15173',
    },
  ],
});
