import { defineConfig } from 'vitest/config';

export default defineConfig({
  test: {
    globalSetup: ['./tests/globalSetup.ts'],
    fileParallelism: false,
    testTimeout: 20000,
    hookTimeout: 60000,
    env: {
      DATABASE_URL: process.env.TEST_DATABASE_URL ?? 'postgres://postgres@localhost:5432/expenses_test',
      ANALYTICS_URL: process.env.TEST_ANALYTICS_URL ?? 'http://127.0.0.1:8011',
      INTERNAL_TOKEN: 'test-internal-token',
      JWT_SECRET: 'test-secret',
    },
  },
});
