import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { AuthService } from '../auth/auth.service';
import { tokenResponse } from '../auth/testing';
import { authInterceptor } from './auth.interceptor';

describe('authInterceptor', () => {
  let http: HttpClient;
  let backend: HttpTestingController;
  let auth: AuthService;

  beforeEach(() => {
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpClient);
    backend = TestBed.inject(HttpTestingController);
    auth = TestBed.inject(AuthService);
    auth.login('a', 'b').subscribe();
    backend.expectOne('/api/v1/auth/login').flush(tokenResponse());
  });

  afterEach(() => backend.verify());

  it('adds the bearer token to API requests', () => {
    http.get('/api/v1/products').subscribe();
    expect(backend.expectOne('/api/v1/products').request.headers.get('Authorization')).toBe('Bearer access-1');
  });

  it('never sends the token to another origin', () => {
    http.get('https://evil.example/steal').subscribe();
    expect(backend.expectOne('https://evil.example/steal').request.headers.has('Authorization')).toBe(false);
  });

  it('does not attach the token to the authentication endpoints', () => {
    http.post('/api/v1/auth/login', {}).subscribe();
    expect(backend.expectOne('/api/v1/auth/login').request.headers.has('Authorization')).toBe(false);
  });

  it('refreshes once on 401 and replays the request with the new token', () => {
    let result: unknown;
    http.get('/api/v1/orders').subscribe((r) => (result = r));

    backend.expectOne('/api/v1/orders').flush({}, { status: 401, statusText: 'Unauthorized' });
    backend.expectOne('/api/v1/auth/refresh').flush(tokenResponse({ accessToken: 'access-2', refreshToken: 'refresh-2' }));
    const retry = backend.expectOne('/api/v1/orders');
    expect(retry.request.headers.get('Authorization')).toBe('Bearer access-2');
    retry.flush({ ok: true });

    expect(result).toEqual({ ok: true });
  });

  it('shares a single refresh between parallel requests that all got 401', () => {
    http.get('/api/v1/a').subscribe();
    http.get('/api/v1/b').subscribe();
    backend.expectOne('/api/v1/a').flush({}, { status: 401, statusText: 'Unauthorized' });
    backend.expectOne('/api/v1/b').flush({}, { status: 401, statusText: 'Unauthorized' });

    backend.expectOne('/api/v1/auth/refresh').flush(tokenResponse({ accessToken: 'access-2' }));

    backend.expectOne('/api/v1/a').flush({});
    backend.expectOne('/api/v1/b').flush({});
  });

  it('signs out and goes to the login page when the refresh fails', async () => {
    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    let error: { status?: number } | undefined;
    http.get('/api/v1/orders').subscribe({ error: (e) => (error = e) });

    backend.expectOne('/api/v1/orders').flush({}, { status: 401, statusText: 'Unauthorized' });
    backend.expectOne('/api/v1/auth/refresh').flush({}, { status: 401, statusText: 'Unauthorized' });

    expect(error?.status).toBe(401);
    expect(auth.isAuthenticated()).toBe(false);
    expect(navigate).toHaveBeenCalledWith(['/login'], { queryParams: { reason: 'expired' } });
  });

  it('passes other errors through without refreshing', () => {
    let status = 0;
    http.get('/api/v1/orders').subscribe({ error: (e) => (status = e.status) });
    backend.expectOne('/api/v1/orders').flush({}, { status: 403, statusText: 'Forbidden' });
    backend.expectNone('/api/v1/auth/refresh');
    expect(status).toBe(403);
    expect(auth.isAuthenticated()).toBe(true);
  });
});
