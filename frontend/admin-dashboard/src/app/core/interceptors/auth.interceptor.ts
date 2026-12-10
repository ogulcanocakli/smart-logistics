import { HttpErrorResponse, HttpEvent, HttpHandlerFn, HttpInterceptorFn, HttpRequest } from '@angular/common/http';
import { inject } from '@angular/core';
import { Observable, catchError, switchMap, throwError } from 'rxjs';
import { AuthService } from '../auth/auth.service';

const AUTH_ENDPOINTS = /^\/api\/v1\/auth\/(login|refresh|logout)$/;

function withToken(request: HttpRequest<unknown>, token: string | null): HttpRequest<unknown> {
  return token ? request.clone({ setHeaders: { Authorization: `Bearer ${token}` } }) : request;
}

/**
 * Yalnizca ayni kaynaga (/api/...) giden isteklere Bearer ekler: token baska bir origin'e SIZMAZ. 401 alinirsa tek bir
 * yenileme dener ve istegi bir kez tekrarlar; yenileme de basarisizsa oturumu kapatir.
 */
export const authInterceptor: HttpInterceptorFn = (
  request: HttpRequest<unknown>,
  next: HttpHandlerFn,
): Observable<HttpEvent<unknown>> => {
  if (!request.url.startsWith('/api/') || AUTH_ENDPOINTS.test(request.url)) {
    return next(request);
  }
  const auth = inject(AuthService);
  return next(withToken(request, auth.accessToken())).pipe(
    catchError((error: unknown) => {
      if (error instanceof HttpErrorResponse && error.status === 401 && auth.hasSession()) {
        return auth.refresh().pipe(
          switchMap((token) => next(withToken(request, token))),
          catchError(() => {
            auth.expire();
            return throwError(() => error);
          }),
        );
      }
      return throwError(() => error);
    }),
  );
};
