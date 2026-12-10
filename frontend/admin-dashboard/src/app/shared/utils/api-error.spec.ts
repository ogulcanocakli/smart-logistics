import { HttpErrorResponse } from '@angular/common/http';
import { toApiError } from './api-error';

const http = (status: number, error: unknown) => new HttpErrorResponse({ status, error });

describe('toApiError', () => {
  it('uses the server detail for client errors', () => {
    const e = toApiError(http(409, { title: 'Conflict', detail: 'Order is already shipped', status: 409 }));
    expect(e.status).toBe(409);
    expect(e.title).toBe('Conflict');
    expect(e.message).toBe('Order is already shipped');
  });

  it('maps field validation errors from both "errors" and "violations"', () => {
    const e = toApiError(http(400, { errors: [{ field: 'sku', message: 'must not be blank' }], violations: ['Password is too short'] }));
    expect(e.fieldErrors).toEqual({ sku: 'must not be blank' });
    expect(e.violations).toEqual(['Password is too short']);
  });

  it('never leaks internal details of server errors', () => {
    const e = toApiError(http(500, { detail: 'NullPointerException at com.secret.Internal' }));
    expect(e.message).not.toContain('NullPointer');
    expect(e.message).toBe('Something went wrong.');
  });

  it('explains common situations in plain language', () => {
    expect(toApiError(http(0, null)).message).toContain('cannot be reached');
    expect(toApiError(http(403, {})).message).toContain('permission');
    expect(toApiError(http(429, {})).message).toContain('Too many requests');
    expect(toApiError(http(503, { detail: 'internal host x' })).message).toContain('temporarily unavailable');
  });

  it('handles non-HTTP errors', () => {
    expect(toApiError(new Error('boom')).message).toBe('Something went wrong.');
  });
});
