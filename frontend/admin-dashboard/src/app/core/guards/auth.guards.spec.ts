import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, Router, RouterStateSnapshot, UrlTree, provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AuthService } from '../auth/auth.service';
import { tokenResponse } from '../auth/testing';
import { authGuard, permissionGuard } from './auth.guards';

describe('route guards', () => {
  let auth: AuthService;
  let http: HttpTestingController;
  const state = (url: string) => ({ url }) as RouterStateSnapshot;
  const route = {} as ActivatedRouteSnapshot;

  beforeEach(() => {
    sessionStorage.clear();
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    auth = TestBed.inject(AuthService);
    http = TestBed.inject(HttpTestingController);
  });

  function signIn(permissions: string[]): void {
    auth.login('a', 'b').subscribe();
    http.expectOne('/api/v1/auth/login').flush(tokenResponse({}, permissions));
  }

  it('redirects anonymous users to login and remembers where they wanted to go', () => {
    const result = TestBed.runInInjectionContext(() => authGuard(route, state('/orders/42'))) as UrlTree;
    expect(TestBed.inject(Router).serializeUrl(result)).toBe('/login?returnUrl=%2Forders%2F42');
  });

  it('lets signed-in users through', () => {
    signIn([]);
    expect(TestBed.runInInjectionContext(() => authGuard(route, state('/orders')))).toBe(true);
  });

  it('shows the access-denied page when a permission is missing (UX only; the server enforces it)', () => {
    signIn(['order:read']);
    const denied = TestBed.runInInjectionContext(() => permissionGuard('user:manage')(route, state('/users'))) as UrlTree;
    expect(TestBed.inject(Router).serializeUrl(denied)).toBe('/forbidden');
    expect(TestBed.runInInjectionContext(() => permissionGuard('order:read')(route, state('/orders')))).toBe(true);
  });
});
