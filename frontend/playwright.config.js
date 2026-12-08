import { defineConfig } from '@playwright/test';

export default defineConfig({
  testDir: './tests',
  timeout: 90_000,
  expect: { timeout: 30_000 },
  workers: 1,
  use: {
    browserName: 'chromium',
    baseURL: process.env.LOANFLOW_URL || 'http://127.0.0.1:14173',
  },
});
