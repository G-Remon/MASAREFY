import { z } from 'zod';

/** المبالغ بالقروش: عدد صحيح موجب. */
export const money = z.number().int().positive().max(1e13);
export const moneyOrZero = z.number().int().min(0).max(1e13);
export const uuid = z.string().uuid();
export const dateStr = z.string().regex(/^\d{4}-\d{2}-\d{2}$/, 'YYYY-MM-DD');
export const isoDateTime = z.string().datetime({ offset: true });

export const paging = z.object({
  limit: z.coerce.number().int().min(1).max(200).default(50),
  offset: z.coerce.number().int().min(0).default(0),
});
