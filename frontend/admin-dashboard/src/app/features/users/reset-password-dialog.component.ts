import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButton } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogActions, MatDialogContent, MatDialogRef, MatDialogTitle } from '@angular/material/dialog';
import { MatError, MatFormField, MatHint, MatLabel } from '@angular/material/form-field';
import { MatInput } from '@angular/material/input';
import { UsersApi } from '../../shared/api/operations.api';
import { UserAccount } from '../../shared/models/api';
import { toApiError } from '../../shared/utils/api-error';
import { errorText } from '../../shared/utils/form-utils';
import { UiService } from '../../shared/utils/ui.service';

@Component({
  selector: 'app-reset-password-dialog',
  imports: [ReactiveFormsModule, MatDialogTitle, MatDialogContent, MatDialogActions, MatFormField, MatLabel, MatError, MatHint, MatInput, MatButton],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h2 mat-dialog-title>Reset password</h2>
    <form [formGroup]="form" (ngSubmit)="submit()" novalidate>
      <mat-dialog-content class="col">
        <p>Set a new password for <strong>{{ data.user.displayName }}</strong>. The account is unlocked and all of its sessions are closed.</p>
        <mat-form-field appearance="outline"><mat-label>New password</mat-label>
          <input matInput type="password" formControlName="newPassword" autocomplete="new-password" />
          <mat-hint>At least 12 characters with letters and digits</mat-hint><mat-error>{{ errorText(form.controls.newPassword, 'Password') }}</mat-error></mat-form-field>
        @for (v of violations(); track v) { <p class="violation" role="alert">{{ v }}</p> }
      </mat-dialog-content>
      <mat-dialog-actions align="end">
        <button mat-button type="button" (click)="ref.close()">Cancel</button>
        <button mat-flat-button type="submit" [disabled]="busy()">Reset password</button>
      </mat-dialog-actions>
    </form>
  `,
  styles: `.col { display: flex; flex-direction: column; gap: 8px; min-width: 340px; } .violation { color: var(--mat-sys-error); margin: 0; }`,
})
export class ResetPasswordDialogComponent {
  protected readonly data = inject<{ user: UserAccount }>(MAT_DIALOG_DATA);
  protected readonly ref = inject(MatDialogRef<ResetPasswordDialogComponent, boolean>);
  private readonly api = inject(UsersApi);
  private readonly ui = inject(UiService);
  protected readonly errorText = errorText;
  protected readonly busy = signal(false);
  protected readonly violations = signal<string[]>([]);
  protected readonly form = inject(FormBuilder).nonNullable.group({ newPassword: ['', [Validators.required, Validators.maxLength(256)]] });

  protected submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    this.busy.set(true);
    this.api.resetPassword(this.data.user.id, this.form.getRawValue().newPassword).subscribe({
      next: () => this.ref.close(true),
      error: (e: unknown) => {
        const error = toApiError(e);
        this.busy.set(false);
        this.violations.set(error.violations.length ? error.violations : [error.message]);
        if (error.status !== 400) {
          this.ui.error(error);
        }
      },
    });
  }
}
