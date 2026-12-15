import cors from 'cors';
import express from 'express';
import helmet from 'helmet';
import { errorHandler } from './lib/errors.js';
import { accountsRouter, categoriesRouter, incomeRouter } from './modules/accounts.js';
import { alertsRouter, analyticsRouter, dataRouter } from './modules/analytics.js';
import { authRouter, meRouter } from './modules/auth.js';
import { budgetsRouter, goalsRouter, obligationsRouter } from './modules/planning.js';
import { importsRouter, transactionsRouter } from './modules/transactions.js';

export function createApp() {
  const app = express();
  app.use(helmet());
  app.use(cors({ origin: process.env.CORS_ORIGIN?.split(',') ?? true }));
  app.use(express.json({ limit: '1mb' }));

  app.get('/api/health', (_req, res) => res.json({ status: 'ok' }));

  app.use('/api/auth', authRouter);
  app.use('/api/me', meRouter);
  app.use('/api/accounts', accountsRouter);
  app.use('/api/categories', categoriesRouter);
  app.use('/api/income-plans', incomeRouter);
  app.use('/api/transactions', transactionsRouter);
  app.use('/api/imports', importsRouter);
  app.use('/api/obligations', obligationsRouter);
  app.use('/api/budgets', budgetsRouter);
  app.use('/api/goals', goalsRouter);
  app.use('/api/analytics', analyticsRouter);
  app.use('/api/alerts', alertsRouter);
  app.use('/api/data', dataRouter);

  app.use((_req, res) => res.status(404).json({ error: { code: 'route_not_found', message: 'المسار غير موجود' } }));
  app.use(errorHandler);
  return app;
}
