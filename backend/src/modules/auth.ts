// العضو الأول: الحسابات والأمان — التسجيل والدخول وملف المستخدم.
import bcrypt from 'bcryptjs';
import { Router } from 'express';
import { z } from 'zod';
import { one, query, tx } from '../db.js';
import { requireAuth, signToken, uid } from '../lib/auth.js';
import { AppError } from '../lib/errors.js';

export const DEFAULT_CATEGORIES: { code: string; name: string; type: 'expense' | 'income' }[] = [
  { code: 'food', name: 'الطعام والمطاعم', type: 'expense' },
  { code: 'groceries', name: 'البقالة والسوبرماركت', type: 'expense' },
  { code: 'transport', name: 'المواصلات', type: 'expense' },
  { code: 'bills', name: 'الفواتير', type: 'expense' },
  { code: 'rent', name: 'الإيجار', type: 'expense' },
  { code: 'subscriptions', name: 'الاشتراكات', type: 'expense' },
  { code: 'health', name: 'الصحة', type: 'expense' },
  { code: 'shopping', name: 'التسوق', type: 'expense' },
  { code: 'entertainment', name: 'الترفيه', type: 'expense' },
  { code: 'education', name: 'التعليم', type: 'expense' },
  { code: 'installments', name: 'الأقساط', type: 'expense' },
  { code: 'other', name: 'أخرى', type: 'expense' },
  { code: 'salary', name: 'المرتب', type: 'income' },
  { code: 'other_income', name: 'دخل إضافي', type: 'income' },
];

const validTz = (tz: string) => { try { new Intl.DateTimeFormat('en', { timeZone: tz }); return true; } catch { return false; } };

const registerSchema = z.object({
  email: z.string().email().max(200).transform((s) => s.toLowerCase().trim()),
  password: z.string().min(8, 'كلمة المرور 8 أحرف على الأقل').max(200),
  full_name: z.string().min(1).max(120),
  timezone: z.string().refine(validTz, 'منطقة زمنية غير صالحة').default('Africa/Cairo'),
});

const PUBLIC_USER = 'user_id, email, full_name, timezone, currency, sms_import_enabled, settings, last_sync_at, created_at';

export const authRouter = Router();

authRouter.post('/register', async (req, res) => {
  const b = registerSchema.parse(req.body);
  const hash = await bcrypt.hash(b.password, 10);
  const user = await tx(async (c) => {
    const exists = await one('SELECT 1 FROM users WHERE email=$1', [b.email], c);
    if (exists) throw new AppError(409, 'email_taken', 'البريد الإلكتروني مسجل بالفعل');
    const u = await one(`INSERT INTO users(email,password_hash,full_name,timezone) VALUES ($1,$2,$3,$4) RETURNING ${PUBLIC_USER}`,
      [b.email, hash, b.full_name, b.timezone], c);
    for (const cat of DEFAULT_CATEGORIES) {
      await query('INSERT INTO categories(user_id,name,code,transaction_type,is_default) VALUES ($1,$2,$3,$4,true)',
        [u.user_id, cat.name, cat.code, cat.type], c);
    }
    await query(`INSERT INTO financial_accounts(user_id,name,type) VALUES ($1,'النقدية','cash')`, [u.user_id], c);
    return u;
  });
  res.status(201).json({ token: signToken(user.user_id), user });
});

authRouter.post('/login', async (req, res) => {
  const b = z.object({ email: z.string().email().transform((s) => s.toLowerCase().trim()), password: z.string() }).parse(req.body);
  const u = await one('SELECT user_id, password_hash FROM users WHERE email=$1', [b.email]);
  // نفس الرسالة في الحالتين حتى لا نكشف وجود البريد
  if (!u || !(await bcrypt.compare(b.password, u.password_hash))) {
    throw new AppError(401, 'invalid_credentials', 'البريد أو كلمة المرور غير صحيحة');
  }
  const user = await one(`SELECT ${PUBLIC_USER} FROM users WHERE user_id=$1`, [u.user_id]);
  res.json({ token: signToken(u.user_id), user });
});

export const meRouter = Router();
meRouter.use(requireAuth);

meRouter.get('/', async (req, res) => {
  const user = await one(`SELECT ${PUBLIC_USER} FROM users WHERE user_id=$1`, [uid(req)]);
  if (!user) throw new AppError(401, 'invalid_token', 'المستخدم غير موجود');
  res.json(user);
});

const settingsSchema = z.object({
  alerts: z.object({
    budget_limit: z.boolean(), due_soon: z.boolean(), monthly_summary: z.boolean(), daily_summary: z.boolean(),
  }).partial().optional(),
  due_soon_days: z.number().int().min(1).max(14).optional(),
  budget_warn_pct: z.number().int().min(50).max(100).optional(),
}).strict();

meRouter.patch('/', async (req, res) => {
  const b = z.object({
    full_name: z.string().min(1).max(120).optional(),
    timezone: z.string().refine(validTz).optional(),
    sms_import_enabled: z.boolean().optional(),
    settings: settingsSchema.optional(),
  }).strict().parse(req.body);
  const cur = await one('SELECT settings FROM users WHERE user_id=$1', [uid(req)]);
  const settings = b.settings
    ? { ...cur.settings, ...b.settings, alerts: { ...cur.settings.alerts, ...(b.settings.alerts ?? {}) } }
    : cur.settings;
  const user = await one(
    `UPDATE users SET full_name=COALESCE($2,full_name), timezone=COALESCE($3,timezone),
       sms_import_enabled=COALESCE($4,sms_import_enabled), settings=$5
     WHERE user_id=$1 RETURNING ${PUBLIC_USER}`,
    [uid(req), b.full_name ?? null, b.timezone ?? null, b.sms_import_enabled ?? null, settings]);
  res.json(user);
});

meRouter.post('/change-password', async (req, res) => {
  const b = z.object({ current_password: z.string(), new_password: z.string().min(8).max(200) }).parse(req.body);
  const u = await one('SELECT password_hash FROM users WHERE user_id=$1', [uid(req)]);
  if (!(await bcrypt.compare(b.current_password, u.password_hash))) {
    throw new AppError(400, 'wrong_password', 'كلمة المرور الحالية غير صحيحة');
  }
  await query('UPDATE users SET password_hash=$2 WHERE user_id=$1', [uid(req), await bcrypt.hash(b.new_password, 10)]);
  res.status(204).end();
});
