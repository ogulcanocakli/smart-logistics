import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButton } from '@angular/material/button';
import { MatCard, MatCardContent } from '@angular/material/card';
import { MatError, MatFormField, MatLabel } from '@angular/material/form-field';
import { MatIcon } from '@angular/material/icon';
import { MatInput } from '@angular/material/input';
import { MatProgressSpinner } from '@angular/material/progress-spinner';
import { Router } from '@angular/router';
import { toApiError } from '../../shared/utils/api-error';
import { errorText } from '../../shared/utils/form-utils';
import { AuthService } from '../auth/auth.service';

/** returnUrl yalnizca ayni uygulama icindeki yollara izin verir (acik yonlendirme/open redirect engeli). */
export function safeReturnUrl(url: string | null | undefined): string {
  return url && url.startsWith('/') && !url.startsWith('//') && !url.includes('\\') && !url.startsWith('/login') ? url : '/dashboard';
}

@Component({
  selector: 'app-login',
  imports: [ReactiveFormsModule, MatCard, MatCardContent, MatFormField, MatLabel, MatError, MatInput, MatButton, MatIcon, MatProgressSpinner],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="wrap">
      <mat-card class="card" appearance="outlined">
        <mat-card-content>
          <div class="brand"><mat-icon aria-hidden="true">hub</mat-icon><h1>SmartLogistics</h1></div>
          <p class="sub">Sign in to the operations dashboard</p>

          @if (notice()) {
            <p class="notice" role="status">{{ notice() }}</p>
          }
          @if (error()) {
            <p class="error" role="alert"><mat-icon aria-hidden="true">error</mat-icon>{{ error() }}</p>
          }

          <form [formGroup]="form" (ngSubmit)="submit()" novalidate>
            <mat-form-field appearance="outline">
              <mat-label>Email</mat-label>
              <input matInput type="email" formControlName="email" autocomplete="username" autofocus />
              <mat-error>{{ text('email', 'Email') }}</mat-error>
            </mat-form-field>
            <mat-form-field appearance="outline">
              <mat-label>Password</mat-label>
              <input matInput type="password" formControlName="password" autocomplete="current-password" />
              <mat-error>{{ text('password', 'Password') }}</mat-error>
            </mat-form-field>
            <button mat-flat-button type="submit" [disabled]="busy()">
              @if (busy()) {
                <mat-progress-spinner diameter="18" mode="indeterminate" />
              }
              Sign in
            </button>
          </form>
        </mat-card-content>
      </mat-card>
    </div>
  `,
  styles: `
    .wrap { min-height: 100vh; display: grid; place-items: center; padding: 16px; }
    .card { width: 100%; max-width: 400px; }
    .brand { display: flex; align-items: center; gap: 8px; }
    h1 { font: var(--mat-sys-headline-small); margin: 0; }
    .sub { color: var(--mat-sys-on-surface-variant); margin: 4px 0 16px; }
    form { display: flex; flex-direction: column; gap: 4px; }
    .error { display: flex; gap: 8px; align-items: center; color: var(--mat-sys-on-error-container);
      background: var(--mat-sys-error-container); padding: 10px 12px; border-radius: 8px; }
    .notice { background: var(--mat-sys-secondary-container); padding: 10px 12px; border-radius: 8px; }
    button mat-progress-spinner { display: inline-block; margin-right: 8px; }
  `,
})
export class LoginComponent {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);

  readonly returnUrl = input<string>();
  readonly reason = input<string>();

  protected readonly busy = signal(false);
  protected readonly error = signal('');
  protected readonly notice = computed(() => {
    switch (this.reason()) {
      case 'expired':
        return 'Your session expired. Please sign in again.';
      case 'password':
        return 'Password changed. Please sign in with your new password.';
      default:
        return '';
    }
  });
  protected readonly form = inject(FormBuilder).nonNullable.group({
    email: ['', [Validators.required, Validators.email, Validators.maxLength(254)]],
    password: ['', [Validators.required, Validators.maxLength(256)]],
  });

  protected text(field: 'email' | 'password', label: string): string {
    return errorText(this.form.controls[field], label);
  }

  protected submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    this.busy.set(true);
    this.error.set('');
    const { email, password } = this.form.getRawValue();
    this.auth.login(email.trim(), password).subscribe({
      next: () => void this.router.navigateByUrl(safeReturnUrl(this.returnUrl())),
      error: (e: unknown) => {
        const apiError = toApiError(e);
        this.busy.set(false);
        // Sunucu bilerek tek bir genel 401 doner (hesap var/yok ayrimi yapilmaz); burada da ayni.
        this.error.set(apiError.status === 401 ? 'Invalid email or password.' : apiError.message);
        this.form.controls.password.reset('');
      },
    });
  }
}
