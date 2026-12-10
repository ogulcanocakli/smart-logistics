import { HttpParams } from '@angular/common/http';

/** null/undefined/bos degerleri atlayarak sorgu parametreleri uretir. */
export function params(values: Record<string, string | number | boolean | null | undefined>): HttpParams {
  let p = new HttpParams();
  for (const [key, value] of Object.entries(values)) {
    if (value !== null && value !== undefined && value !== '') {
      p = p.set(key, String(value));
    }
  }
  return p;
}

export interface PageQuery {
  page: number;
  size: number;
  sort?: string;
}
