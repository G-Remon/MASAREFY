import type { NextFunction, Request, Response } from 'express';
import { ZodError } from 'zod';

/** خطأ معروف يرجع للواجهات بكود ثابت ورسالة عربية. */
export class AppError extends Error {
  constructor(public status: number, public code: string, message: string, public details?: unknown) {
    super(message);
  }
}

export const notFound = (what = 'العنصر') => new AppError(404, 'not_found', `${what} غير موجود`);

export function errorHandler(err: any, _req: Request, res: Response, _next: NextFunction) {
  if (err instanceof ZodError) {
    return res.status(400).json({ error: { code: 'validation_error', message: 'بيانات غير صحيحة', details: err.issues } });
  }
  if (err instanceof AppError) {
    return res.status(err.status).json({ error: { code: err.code, message: err.message, details: err.details } });
  }
  // أخطاء قيود قاعدة البيانات
  if (err?.code === '23505') return res.status(409).json({ error: { code: 'conflict', message: 'القيمة موجودة بالفعل' } });
  if (err?.code === '23503') return res.status(400).json({ error: { code: 'invalid_reference', message: 'مرجع غير صالح' } });
  if (err?.code === '22P02') return res.status(400).json({ error: { code: 'invalid_id', message: 'معرف غير صالح' } });
  if (err?.type === 'entity.parse.failed') return res.status(400).json({ error: { code: 'invalid_json', message: 'JSON غير صالح' } });
  // لا نطبع جسم الطلب أبدًا (قد يحتوي بيانات مالية)
  console.error('[unhandled]', err?.message ?? err);
  return res.status(500).json({ error: { code: 'internal_error', message: 'حدث خطأ غير متوقع' } });
}
