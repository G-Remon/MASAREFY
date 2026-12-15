// يجهز قاعدة بيانات اختبار نظيفة ويشغل خدمة Python الحقيقية على منفذ 8011.
import { spawn, type ChildProcess } from 'node:child_process';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import pg from 'pg';

let py: ChildProcess | undefined;

export async function setup() {
  const url = process.env.TEST_DATABASE_URL ?? 'postgres://postgres@localhost:5432/expenses_test';
  const c = new pg.Client({ connectionString: url });
  await c.connect();
  await c.query('DROP SCHEMA public CASCADE; CREATE SCHEMA public;');
  await c.end();
  process.env.DATABASE_URL = url;
  const { migrate } = await import('../src/migrate.js');
  const { closePool } = await import('../src/db.js');
  await migrate(false);
  await closePool();

  if (!process.env.TEST_ANALYTICS_URL) {
    const cwd = join(dirname(fileURLToPath(import.meta.url)), '..', '..', 'analytics');
    py = spawn('python3', ['-m', 'uvicorn', 'app.main:app', '--port', '8011', '--log-level', 'warning'],
      { cwd, env: { ...process.env, INTERNAL_TOKEN: 'test-internal-token' }, stdio: 'inherit' });
    for (let i = 0; i < 60; i++) {
      try { if ((await fetch('http://127.0.0.1:8011/health')).ok) return; } catch { /* not yet */ }
      await new Promise((r) => setTimeout(r, 250));
    }
    throw new Error('analytics service did not start');
  }
}

export async function teardown() {
  py?.kill();
}
