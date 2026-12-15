import type { NextFunction, Request, Response } from 'express';
import jwt from 'jsonwebtoken';
import { config } from '../config.js';
import { AppError } from './errors.js';

export interface AuthedRequest extends Request {
  userId: string;
}

export function signToken(userId: string) {
  return jwt.sign({ sub: userId }, config.jwtSecret, { expiresIn: config.jwtExpiresIn as any });
}

export function requireAuth(req: Request, _res: Response, next: NextFunction) {
  const h = req.headers.authorization;
  if (!h?.startsWith('Bearer ')) throw new AppError(401, 'unauthorized', 'يجب تسجيل الدخول');
  try {
    const payload = jwt.verify(h.slice(7), config.jwtSecret) as { sub: string };
    (req as AuthedRequest).userId = payload.sub;
    next();
  } catch {
    throw new AppError(401, 'invalid_token', 'انتهت الجلسة، سجل الدخول مرة أخرى');
  }
}

export const uid = (req: Request) => (req as AuthedRequest).userId;
