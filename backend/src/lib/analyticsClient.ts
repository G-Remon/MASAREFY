// الاتصال الداخلي بخدمة Python. أي فشل يرجع AppError 503 والواجهات تعرض حالة "التحليل غير متاح مؤقتًا".
import { config } from '../config.js';
import { AppError } from './errors.js';

export async function callAnalytics<T = any>(path: string, body: unknown): Promise<T> {
  const ctrl = new AbortController();
  const timer = setTimeout(() => ctrl.abort(), config.analyticsTimeoutMs);
  try {
    const res = await fetch(`${config.analyticsUrl}${path}`, {
      method: 'POST',
      headers: { 'content-type': 'application/json', 'x-internal-token': config.internalToken },
      body: JSON.stringify(body),
      signal: ctrl.signal,
    });
    if (res.status === 422) {
      const j: any = await res.json().catch(() => ({}));
      throw new AppError(400, 'invalid_scenario', 'بيانات السيناريو غير مكتملة', j.detail);
    }
    if (!res.ok) throw new AppError(503, 'analytics_unavailable', 'خدمة التحليل غير متاحة مؤقتًا');
    return (await res.json()) as T;
  } catch (e) {
    if (e instanceof AppError) throw e;
    throw new AppError(503, 'analytics_unavailable', 'خدمة التحليل غير متاحة مؤقتًا');
  } finally {
    clearTimeout(timer);
  }
}

export interface ClassifyResult {
  id: string;
  category_code: string | null;
  confidence: number | null;
  source: 'rule' | 'model' | 'none';
  needs_review: boolean;
  model_version: string;
}

/** التصنيف لا يوقف تسجيل المعاملة أبدًا: عند الفشل ترجع null والمعاملة تروح للمراجعة. */
export async function classify(items: { id: string; text: string }[]): Promise<Map<string, ClassifyResult> | null> {
  if (!items.length) return new Map();
  try {
    const r = await callAnalytics<{ results: ClassifyResult[] }>('/v1/classify', { items });
    return new Map(r.results.map((x) => [x.id, x]));
  } catch {
    return null;
  }
}
