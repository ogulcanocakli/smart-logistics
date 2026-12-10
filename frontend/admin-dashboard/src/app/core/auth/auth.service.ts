import { HttpClient } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { Observable, catchError, finalize, map, of, shareReplay, switchMap, tap, throwError } from 'rxjs';
import { Profile, TokenResponse } from '../../shared/models/api';

const REFRESH_KEY = 'sl.refresh';

/**
 * Oturum yonetimi.
 *
 * Guvenlik tercihleri (ADR-017):
 * - Access token YALNIZCA bellekte tutulur (sayfa yenilenince kaybolur; XSS ile kalici calinamaz).
 * - Refresh token sessionStorage'da tutulur (sekme kapaninca silinir) ve her kullanimda doner (rotasyon).
 *   Sayfa yenilemesinde oturum onunla yeniden kurulur.
 * - Yetki kontrolu backend'dedir; buradaki izin denetimi yalnizca arayuz davranisidir.
 */
@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);

  private readonly profileState = signal<Profile | null>(null);
  readonly profile = this.profileState.asReadonly();
  readonly isAuthenticated = computed(() => this.profileState() !== null);

  private token: string | null = null;
  private refreshInFlight: Observable<string> | null = null;

  accessToken(): string | null {
    return this.token;
  }

  /** Yenilenebilir bir oturum var mi (refresh token mevcut mu)? */
  hasSession(): boolean {
    return this.readRefreshToken() !== null;
  }

  can(permission: string): boolean {
    return this.profileState()?.permissions.includes(permission) ?? false;
  }

  canAny(permissions: readonly string[]): boolean {
    return permissions.length === 0 || permissions.some((p) => this.can(p));
  }

  login(email: string, password: string): Observable<Profile> {
    return this.http.post<TokenResponse>('/api/v1/auth/login', { email, password }).pipe(
      tap((response) => this.establish(response)),
      map((response) => response.user),
    );
  }

  /** Uygulama acilisinda: sessionStorage'daki refresh token ile oturumu sessizce yeniden kurar. */
  restore(): Observable<boolean> {
    if (!this.readRefreshToken()) {
      return of(false);
    }
    return this.refresh().pipe(
      map(() => true),
      catchError(() => of(false)),
    );
  }

  /**
   * Access token'i yeniler. Eszamanli birden cok istek 401 alirsa TEK bir yenileme yapilir (refresh token tek kullanimlik
   * oldugundan ikinci bir yenileme "yeniden kullanim" sayilir ve tum oturum iptal edilirdi).
   */
  refresh(): Observable<string> {
    if (this.refreshInFlight) {
      return this.refreshInFlight;
    }
    const refreshToken = this.readRefreshToken();
    if (!refreshToken) {
      return throwError(() => new Error('No session'));
    }
    this.refreshInFlight = this.http.post<TokenResponse>('/api/v1/auth/refresh', { refreshToken }).pipe(
      tap((response) => this.establish(response)),
      map((response) => response.accessToken),
      finalize(() => (this.refreshInFlight = null)),
      shareReplay({ bufferSize: 1, refCount: false }),
    );
    return this.refreshInFlight;
  }

  /** Cikis: sunucuda refresh token'i iptal etmeyi dener (hata cikisi engellemez), yerel durumu temizler. */
  logout(): Observable<void> {
    const refreshToken = this.readRefreshToken();
    const revoke$ = refreshToken
      ? this.http.post<void>('/api/v1/auth/logout', { refreshToken }).pipe(catchError(() => of(undefined)))
      : of(undefined);
    return revoke$.pipe(
      tap(() => this.clear()),
      switchMap(() => of(undefined)),
    );
  }

  /** Oturum sunucuda gecersiz (yenileme basarisiz): yerel durumu temizler ve giris sayfasina yonlendirir. */
  expire(): void {
    this.clear();
    void this.router.navigate(['/login'], { queryParams: { reason: 'expired' } });
  }

  private establish(response: TokenResponse): void {
    this.token = response.accessToken;
    this.writeRefreshToken(response.refreshToken);
    this.profileState.set(response.user);
  }

  private clear(): void {
    this.token = null;
    this.refreshInFlight = null;
    this.profileState.set(null);
    try {
      sessionStorage.removeItem(REFRESH_KEY);
    } catch {
      /* depolama yok/engelli: yok say */
    }
  }

  private readRefreshToken(): string | null {
    try {
      return sessionStorage.getItem(REFRESH_KEY);
    } catch {
      return null;
    }
  }

  private writeRefreshToken(value: string): void {
    try {
      sessionStorage.setItem(REFRESH_KEY, value);
    } catch {
      /* depolama yok/engelli: oturum yalnizca bellekte surer */
    }
  }
}
