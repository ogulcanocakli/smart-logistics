import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButton } from '@angular/material/button';
import { MatDialogActions, MatDialogContent, MatDialogRef, MatDialogTitle } from '@angular/material/dialog';
import { MatError, MatFormField, MatLabel } from '@angular/material/form-field';
import { MatInput } from '@angular/material/input';
import { Router } from '@angular/router';
import { UsersApi } from '../../shared/api/operations.api';
import { toApiError } from '../../shared/utils/api-error';
import { applyServerErrors, errorText } from '../../shared/utils/form-utils';
import { UiService } from '../../shared/utils/ui.service';
import { AuthService } from '../auth/auth.service';

/** Kendi parolasini degistirme. Basarida sunucu TUM oturumlari kapatir: kullanici yeniden giris yapar. */
@Component({
  selector: 'app-change-password-dialog',
  imports: [ReactiveFormsModule, MatDialogTitle, MatDialogContent, MatDialogActions, MatFormField, MatLabel, MatError, MatInput, MatButton],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h2 mat-dialog-title>Change password</h2>
    <form [formGroup]="form" (ngSubmit)="submit()">
      <mat-dialog-content class="col">
        <mat-form-field appearance="outline">
          <mat-label>Current password</mat-label>
          <input matInput type="password" formControlName="currentPassword" autocomplete="current-password" />
          <mat-error>{{ text('currentPassword', 'Current password') }}</mat-error>
        </mat-form-field>
        <mat-form-field appearance="outline">
          <mat-label>New password</mat-label>
          <input matInput type="password" formControlName="newPassword" autocomplete="new-password" />
          <mat-error>{{ text('newPassword', 'New password') }}</mat-error>
        </mat-form-field>
        @for (v of violations(); track v) {
          <p class="violation" role="alert">{{ v }}</p>
        }
        <p class="hint">At least 12 characters with letters and digits. All your sessions will be closed.</p>
      </mat-dialog-content>
      <mat-dialog-actions align="end">
        <button mat-button type="button" (click)="ref.close()">Cancel</button>
        <button mat-flat-button type="submit" [disabled]="busy()">Change password</button>
      </mat-dialog-actions>
    </form>
  `,
  styles: `
    .col { display: flex; flex-direction: column; gap: 4px; min-width: 320px; }
    .violation { color: var(--mat-sys-error); margin: 0; }
    .hint { color: var(--mat-sys-on-surface-variant); margin: 0; font: var(--mat-sys-body-small); }
  `,
})
export class ChangePasswordDialogComponent {
  protected readonly ref = inject(MatDialogRef<ChangePasswordDialogComponent>);
  private readonly api = inject(UsersApi);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly ui = inject(UiService);

  protected readonly busy = signal(false);
  protected readonly violations = signal<string[]>([]);
  protected readonly form = inject(FormBuilder).nonNullable.group({
    currentPassword: ['', [Validators.required, Validators.maxLength(256)]],
    newPassword: ['', [Validators.required, Validators.maxLength(256)]],
  });

  protected text(field: 'currentPassword' | 'newPassword', label: string): string {
    return errorText(this.form.controls[field], label);
  }

  protected submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    this.busy.set(true);
    const { currentPassword, newPassword } = this.form.getRawValue();
    this.api.changeOwnPassword(currentPassword, newPassword).subscribe({
      next: () => {
        this.ref.close();
        this.auth.expire();
        void this.router.navigate(['/login'], { queryParams: { reason: 'password' } });
      },
      error: (e: unknown) => {
        const error = toApiError(e);
        this.busy.set(false);
        this.violations.set(error.violations.length ? error.violations : error.fieldErrors['newPassword'] ? [] : [error.message]);
        applyServerErrors(this.form, error);
        if (error.status !== 400) {
          this.ui.error(error);
        }
      },
    });
  }
}
