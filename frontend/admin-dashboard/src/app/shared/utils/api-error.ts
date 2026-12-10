import { HttpErrorResponse } from '@angular/common/http';
import { ProblemDetails } from '../models/api';

/** Kullaniciya gosterilecek, ham sunucu ayrintisi sizdirmayan hata modeli. */
export interface ApiError {
  status: number;
  title: string;
  message: string;
  /** Alan bazli dogrulama mesajlari (varsa). */
  fieldErrors: Record<string, string>;
  /** Alan disi dogrulama ayrintilari (ornegin parola politikasi). */
  violations: string[];
}

const FRIENDLY: Record<number, string> = {
  0: 'The server cannot be reached. Check your connection and try again.',
  401: 'Your session has expired. Please sign in again.',
  403: 'You do not have permission to do this.',
  404: 'The requested item was not found.',
  409: 'This conflicts with the current state. Reload and try again.',
  429: 'Too many requests. Please wait a moment and try again.',
  503: 'This service is temporarily unavailable. Try again later.',
  504: 'The server took too long to respond. Try again.',
};

export function toApiError(error: unknown): ApiError {
  if (!(error instanceof HttpErrorResponse)) {
    return { status: -1, title: 'Error', message: 'Something went wrong.', fieldErrors: {}, violations: [] };
  }
  const body = (typeof error.error === 'object' && error.error !== null ? error.error : {}) as ProblemDetails;
  const fieldErrors: Record<string, string> = {};
  const violations: string[] = [];
  for (const e of body.errors ?? []) {
    fieldErrors[e.field] = e.message;
  }
  for (const v of body.violations ?? []) {
    if (typeof v === 'string') {
      violations.push(v);
    } else {
      fieldErrors[v.field] = v.message;
    }
  }
  const status = error.status;
  // Sunucunun detay metni (Problem Details) kullaniciya yonelik ve guvenli kabul edilir; 5xx icin genel mesaj.
  const detail = status >= 500 && status !== 503 && status !== 504 ? undefined : body.detail;
  return {
    status,
    title: body.title ?? 'Error',
    message: (status === 400 || status === 404 || status === 409) && detail ? detail : (FRIENDLY[status] ?? detail ?? 'Something went wrong.'),
    fieldErrors,
    violations,
  };
}
