import pg from 'pg';
import { config } from './config.js';

// BIGINT (المبالغ بالقروش) يرجع رقم JS عادي — آمن حتى 90 تريليون جنيه تقريبًا.
pg.types.setTypeParser(20, (v) => Number(v));
// DATE يرجع نص YYYY-MM-DD بدون تحويل منطقة زمنية.
pg.types.setTypeParser(1082, (v) => v);
// NUMERIC يرجع رقم.
pg.types.setTypeParser(1700, (v) => Number(v));

let pool: pg.Pool | null = null;

export function getPool(): pg.Pool {
  if (!pool) pool = new pg.Pool({ connectionString: config.databaseUrl, max: 10 });
  return pool;
}

export async function closePool() {
  if (pool) { await pool.end(); pool = null; }
}

export type Db = pg.Pool | pg.PoolClient;

export async function query<T extends pg.QueryResultRow = any>(text: string, params: unknown[] = [], db: Db = getPool()) {
  return db.query<T>(text, params);
}

export async function one<T extends pg.QueryResultRow = any>(text: string, params: unknown[] = [], db: Db = getPool()) {
  const r = await db.query<T>(text, params);
  return r.rows[0] as T | undefined;
}

/** ينفذ الدالة داخل معاملة قاعدة بيانات واحدة (كل شيء أو لا شيء). */
export async function tx<T>(fn: (c: pg.PoolClient) => Promise<T>): Promise<T> {
  const client = await getPool().connect();
  try {
    await client.query('BEGIN');
    const out = await fn(client);
    await client.query('COMMIT');
    return out;
  } catch (e) {
    await client.query('ROLLBACK');
    throw e;
  } finally {
    client.release();
  }
}
