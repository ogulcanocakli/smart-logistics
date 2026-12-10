import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { tokenResponse } from '../auth/testing';
import { LoginComponent, safeReturnUrl } from './login.component';

describe('safeReturnUrl (open-redirect protection)', () => {
  it('keeps in-app paths', () => {
    expect(safeReturnUrl('/orders/42?tab=history')).toBe('/orders/42?tab=history');
  });

  it.each([
    ['absolute URL', 'https://evil.example'],
    ['protocol-relative URL', '//evil.example'],
    ['backslash trick', '/\\evil.example'],
    ['javascript scheme', 'javascript:alert(1)'],
    ['relative path', 'orders'],
    ['login loop', '/login'],
  ])('falls back to the dashboard for %s', (_name, url) => {
    expect(safeReturnUrl(url)).toBe('/dashboard');
  });

  it('falls back when there is no return URL', () => {
    expect(safeReturnUrl(undefined)).toBe('/dashboard');
    expect(safeReturnUrl(null)).toBe('/dashboard');
  });
});

describe('LoginComponent', () => {
  let fixture: ComponentFixture<LoginComponent>;
  let http: HttpTestingController;
  let navigateByUrl: ReturnType<typeof vi.spyOn>;
  const el = (): HTMLElement => fixture.nativeElement;
  const type = (selector: string, value: string): void => {
    const input = el().querySelector<HTMLInputElement>(selector)!;
    input.value = value;
    input.dispatchEvent(new Event('input'));
  };

  beforeEach(async () => {
    sessionStorage.clear();
    await TestBed.configureTestingModule({
      imports: [LoginComponent],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
    navigateByUrl = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    fixture = TestBed.createComponent(LoginComponent);
    fixture.detectChanges();
  });

  afterEach(() => http.verify());

  it('does not call the server while the form is invalid and shows messages', () => {
    el().querySelector<HTMLButtonElement>('button[type=submit]')!.click();
    fixture.detectChanges();

    http.expectNone('/api/v1/auth/login');
    expect(el().textContent).toContain('Email is required');
    expect(el().textContent).toContain('Password is required');
  });

  it('signs in and returns to the requested page', () => {
    fixture.componentRef.setInput('returnUrl', '/orders');
    type('input[type=email]', 'admin@test.local');
    type('input[type=password]', 'Secret-Pass-1');
    el().querySelector<HTMLButtonElement>('button[type=submit]')!.click();

    const req = http.expectOne('/api/v1/auth/login');
    expect(req.request.body).toEqual({ email: 'admin@test.local', password: 'Secret-Pass-1' });
    req.flush(tokenResponse());

    expect(navigateByUrl).toHaveBeenCalledWith('/orders');
  });

  it('shows one generic message for wrong credentials and clears the password', () => {
    type('input[type=email]', 'admin@test.local');
    type('input[type=password]', 'wrong-password');
    el().querySelector<HTMLButtonElement>('button[type=submit]')!.click();
    http.expectOne('/api/v1/auth/login').flush({ status: 401 }, { status: 401, statusText: 'Unauthorized' });
    fixture.detectChanges();

    expect(el().querySelector('[role=alert]')?.textContent).toContain('Invalid email or password.');
    expect(el().querySelector<HTMLInputElement>('input[type=password]')!.value).toBe('');
    expect(navigateByUrl).not.toHaveBeenCalled();
  });

  it('explains rate limiting', () => {
    type('input[type=email]', 'admin@test.local');
    type('input[type=password]', 'x');
    el().querySelector<HTMLButtonElement>('button[type=submit]')!.click();
    http.expectOne('/api/v1/auth/login').flush({}, { status: 429, statusText: 'Too Many Requests' });
    fixture.detectChanges();

    expect(el().querySelector('[role=alert]')?.textContent).toContain('Too many requests');
  });

  it('tells the user why they were signed out', () => {
    fixture.componentRef.setInput('reason', 'expired');
    fixture.detectChanges();
    expect(el().querySelector('[role=status]')?.textContent).toContain('session expired');
  });
});
