import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from './auth.service';
import { tokenResponse } from './testing';

describe('AuthService', () => {
  let auth: AuthService;
  let http: HttpTestingController;

  beforeEach(() => {
    sessionStorage.clear();
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])] });
    auth = TestBed.inject(AuthService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('logs in, keeps the access token in memory only and the refresh token in sessionStorage', () => {
    auth.login('admin@test.local', 'secret').subscribe();
    const req = http.expectOne('/api/v1/auth/login');
    expect(req.request.body).toEqual({ email: 'admin@test.local', password: 'secret' });
    req.flush(tokenResponse());

    expect(auth.isAuthenticated()).toBe(true);
    expect(auth.accessToken()).toBe('access-1');
    expect(sessionStorage.getItem('sl.refresh')).toBe('refresh-1');
    // access token hicbir kalici depoda bulunmaz
    expect(JSON.stringify({ ...localStorage })).not.toContain('access-1');
    expect(JSON.stringify({ ...sessionStorage })).not.toContain('access-1');
  });

  it('answers permission questions from the signed-in profile', () => {
    expect(auth.can('product:read')).toBe(false);
    auth.login('a', 'b').subscribe();
    http.expectOne('/api/v1/auth/login').flush(tokenResponse({}, ['product:read', 'order:read']));

    expect(auth.can('product:read')).toBe(true);
    expect(auth.can('user:manage')).toBe(false);
    expect(auth.canAny(['user:manage', 'order:read'])).toBe(true);
    expect(auth.canAny(['user:manage'])).toBe(false);
    expect(auth.canAny([])).toBe(true);
  });

  it('restores the session from the stored refresh token on startup', () => {
    sessionStorage.setItem('sl.refresh', 'stored');
    let restored: boolean | undefined;
    auth.restore().subscribe((ok) => (restored = ok));

    const req = http.expectOne('/api/v1/auth/refresh');
    expect(req.request.body).toEqual({ refreshToken: 'stored' });
    req.flush(tokenResponse({ accessToken: 'access-2', refreshToken: 'rotated' }));

    expect(restored).toBe(true);
    expect(auth.accessToken()).toBe('access-2');
    expect(sessionStorage.getItem('sl.refresh')).toBe('rotated');
  });

  it('does nothing when there is no stored session', () => {
    let restored: boolean | undefined;
    auth.restore().subscribe((ok) => (restored = ok));
    expect(restored).toBe(false);
    http.expectNone('/api/v1/auth/refresh');
  });

  it('reports a failed restore as "no session" instead of throwing', () => {
    sessionStorage.setItem('sl.refresh', 'revoked');
    let restored: boolean | undefined;
    auth.restore().subscribe((ok) => (restored = ok));
    http.expectOne('/api/v1/auth/refresh').flush({ status: 401 }, { status: 401, statusText: 'Unauthorized' });
    expect(restored).toBe(false);
  });

  it('shares ONE refresh request between concurrent callers (refresh tokens are single-use)', () => {
    sessionStorage.setItem('sl.refresh', 'r1');
    const tokens: string[] = [];
    auth.refresh().subscribe((t) => tokens.push(t));
    auth.refresh().subscribe((t) => tokens.push(t));
    auth.refresh().subscribe((t) => tokens.push(t));

    const req = http.expectOne('/api/v1/auth/refresh');
    req.flush(tokenResponse({ accessToken: 'shared' }));

    expect(tokens).toEqual(['shared', 'shared', 'shared']);
  });

  it('allows a new refresh after the previous one finished', () => {
    sessionStorage.setItem('sl.refresh', 'r1');
    auth.refresh().subscribe();
    http.expectOne('/api/v1/auth/refresh').flush(tokenResponse({ refreshToken: 'r2' }));
    auth.refresh().subscribe();
    const second = http.expectOne('/api/v1/auth/refresh');
    expect(second.request.body).toEqual({ refreshToken: 'r2' });
    second.flush(tokenResponse({ refreshToken: 'r3' }));
  });

  it('revokes the session on the server and clears local state on logout', () => {
    auth.login('a', 'b').subscribe();
    http.expectOne('/api/v1/auth/login').flush(tokenResponse());

    auth.logout().subscribe();
    const req = http.expectOne('/api/v1/auth/logout');
    expect(req.request.body).toEqual({ refreshToken: 'refresh-1' });
    req.flush(null, { status: 204, statusText: 'No Content' });

    expect(auth.isAuthenticated()).toBe(false);
    expect(auth.accessToken()).toBeNull();
    expect(sessionStorage.getItem('sl.refresh')).toBeNull();
  });

  it('still signs out locally when the server cannot be reached', () => {
    auth.login('a', 'b').subscribe();
    http.expectOne('/api/v1/auth/login').flush(tokenResponse());

    auth.logout().subscribe();
    http.expectOne('/api/v1/auth/logout').error(new ProgressEvent('error'));

    expect(auth.isAuthenticated()).toBe(false);
    expect(sessionStorage.getItem('sl.refresh')).toBeNull();
  });
});
