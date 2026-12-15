// كل الإعدادات من متغيرات البيئة. تُقرأ عند الاستدعاء حتى تقدر الاختبارات تغيّرها.
export const config = {
  get port() { return Number(process.env.PORT ?? 4000); },
  get databaseUrl() { return process.env.DATABASE_URL ?? 'postgres://postgres@localhost:5432/expenses'; },
  get jwtSecret() {
    const s = process.env.JWT_SECRET ?? 'dev-only-secret-change-me';
    if (process.env.NODE_ENV === 'production' && s.startsWith('dev-')) throw new Error('JWT_SECRET must be set in production');
    return s;
  },
  get jwtExpiresIn() { return process.env.JWT_EXPIRES_IN ?? '7d'; },
  get analyticsUrl() { return process.env.ANALYTICS_URL ?? 'http://localhost:8000'; },
  get internalToken() { return process.env.INTERNAL_TOKEN ?? 'dev-internal-token'; },
  get analyticsTimeoutMs() { return Number(process.env.ANALYTICS_TIMEOUT_MS ?? 4000); },
};
