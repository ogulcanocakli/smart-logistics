import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { AbstractControl, FormBuilder, ReactiveFormsModule, ValidationErrors, Validators } from '@angular/forms';
import { MatButton } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogActions, MatDialogContent, MatDialogRef, MatDialogTitle } from '@angular/material/dialog';
import { MatError, MatFormField, MatHint, MatLabel } from '@angular/material/form-field';
import { MatInput } from '@angular/material/input';
import { MatSelect, MatOption } from '@angular/material/select';
import { map, startWith } from 'rxjs';
import { LookupService } from '../../shared/api/lookup.service';
import { UsersApi } from '../../shared/api/operations.api';
import { Role, UserAccount } from '../../shared/models/api';
import { toApiError } from '../../shared/utils/api-error';
import { applyServerErrors, errorText } from '../../shared/utils/form-utils';
import { humanize } from '../../shared/utils/labels';
import { UiService } from '../../shared/utils/ui.service';

const STORE_ROLE = 'STORE_OPERATOR';

/** Backend kurallariyla ayni: magaza operatoru TEK rol ve bir magaza; diger rollerde magaza olmaz. */
function roleRules(group: AbstractControl): ValidationErrors | null {
  const roles = (group.get('roles')?.value ?? []) as string[];
  const storeId = group.get('storeId')?.value as string;
  if (roles.includes(STORE_ROLE) && roles.length > 1) {
    return { roles: 'Store operators cannot have other roles' };
  }
  if (roles.includes(STORE_ROLE) && !storeId) {
    return { storeId: 'Select the store this operator belongs to' };
  }
  return null;
}

@Component({
  selector: 'app-user-form-dialog',
  imports: [ReactiveFormsModule, MatDialogTitle, MatDialogContent, MatDialogActions, MatFormField, MatLabel, MatError, MatHint, MatInput, MatSelect, MatOption, MatButton],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h2 mat-dialog-title>{{ data.user ? 'Edit roles' : 'New user' }}</h2>
    <form [formGroup]="form" (ngSubmit)="submit()" novalidate>
      <mat-dialog-content class="grid-form">
        @if (data.user) {
          <p class="span-all muted">{{ data.user.displayName }} · {{ data.user.email }}. Changing roles signs the user out everywhere.</p>
        } @else {
          <mat-form-field appearance="outline"><mat-label>Email</mat-label>
            <input matInput type="email" formControlName="email" maxlength="254" autocomplete="off" /><mat-error>{{ text('email', 'Email') }}</mat-error></mat-form-field>
          <mat-form-field appearance="outline"><mat-label>Display name</mat-label>
            <input matInput formControlName="displayName" maxlength="200" /><mat-error>{{ text('displayName', 'Name') }}</mat-error></mat-form-field>
          <mat-form-field appearance="outline" class="span-all"><mat-label>Initial password</mat-label>
            <input matInput type="password" formControlName="password" autocomplete="new-password" />
            <mat-hint>At least 12 characters with letters and digits</mat-hint><mat-error>{{ text('password', 'Password') }}</mat-error></mat-form-field>
          @for (v of violations(); track v) { <p class="span-all violation" role="alert">{{ v }}</p> }
        }
        <mat-form-field appearance="outline" class="span-all"><mat-label>Roles</mat-label>
          <mat-select formControlName="roles" multiple>
            @for (r of data.roles; track r.name) { <mat-option [value]="r.name">{{ humanize(r.name) }} — {{ r.description }}</mat-option> }
          </mat-select><mat-error>{{ text('roles', 'Roles') }}</mat-error></mat-form-field>
        @if (isStoreOperator()) {
          <mat-form-field appearance="outline" class="span-all"><mat-label>Store</mat-label>
            <mat-select formControlName="storeId">
              @for (s of lookup.stores(); track s.id) { <mat-option [value]="s.id">{{ s.name }} ({{ s.code }})</mat-option> }
            </mat-select><mat-error>{{ text('storeId', 'Store') }}</mat-error></mat-form-field>
        }
        @if (roleDetail(); as detail) {
          <p class="span-all muted perms"><strong>Permissions:</strong> {{ detail }}</p>
        }
      </mat-dialog-content>
      <mat-dialog-actions align="end">
        <button mat-button type="button" (click)="ref.close()">Cancel</button>
        <button mat-flat-button type="submit" [disabled]="busy()">{{ data.user ? 'Save roles' : 'Create user' }}</button>
      </mat-dialog-actions>
    </form>
  `,
  styles: `.violation { color: var(--mat-sys-error); margin: 0; } .perms { font: var(--mat-sys-body-small); margin: 0; }`,
})
export class UserFormDialogComponent {
  protected readonly data = inject<{ user?: UserAccount; roles: Role[] }>(MAT_DIALOG_DATA);
  protected readonly ref = inject(MatDialogRef<UserFormDialogComponent, UserAccount>);
  protected readonly lookup = inject(LookupService);
  private readonly api = inject(UsersApi);
  private readonly ui = inject(UiService);
  protected readonly humanize = humanize;

  protected readonly busy = signal(false);
  protected readonly violations = signal<string[]>([]);
  protected readonly form = inject(FormBuilder).nonNullable.group(
    {
      email: [this.data.user?.email ?? '', this.data.user ? [] : [Validators.required, Validators.email, Validators.maxLength(254)]],
      displayName: [this.data.user?.displayName ?? '', this.data.user ? [] : [Validators.required, Validators.maxLength(200)]],
      password: ['', this.data.user ? [] : [Validators.required, Validators.maxLength(256)]],
      roles: [this.data.user?.roles ?? ([] as string[]), [Validators.required]],
      storeId: [this.data.user?.storeId ?? ''],
    },
    { validators: roleRules },
  );

  private readonly selected = toSignal(this.form.controls.roles.valueChanges.pipe(startWith(this.form.controls.roles.value), map((r) => r as string[])), { initialValue: this.form.controls.roles.value });
  protected readonly isStoreOperator = computed(() => this.selected().includes(STORE_ROLE));
  protected readonly roleDetail = computed(() => {
    const perms = new Set(this.data.roles.filter((r) => this.selected().includes(r.name)).flatMap((r) => r.permissions));
    return perms.size ? [...perms].sort().join(', ') : '';
  });

  protected text(field: 'email' | 'displayName' | 'password' | 'roles' | 'storeId', label: string): string {
    const group = this.form.errors?.[field];
    return group ? String(group) : errorText(this.form.controls[field], label);
  }

  protected submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      const errors = this.form.errors;
      for (const field of ['roles', 'storeId'] as const) {
        if (errors?.[field]) {
          this.form.controls[field].setErrors({ server: String(errors[field]) });
        }
      }
      return;
    }
    this.busy.set(true);
    const v = this.form.getRawValue();
    const storeId = this.isStoreOperator() ? v.storeId : null;
    const call$ = this.data.user
      ? this.api.updateRoles(this.data.user.id, v.roles, storeId)
      : this.api.create({ email: v.email.trim(), displayName: v.displayName.trim(), password: v.password, roles: v.roles, storeId });
    call$.subscribe({
      next: (saved) => this.ref.close(saved),
      error: (e: unknown) => {
        const error = toApiError(e);
        this.busy.set(false);
        this.violations.set(error.violations);
        applyServerErrors(this.form, error);
        if (Object.keys(error.fieldErrors).length === 0 && error.violations.length === 0) {
          this.ui.error(error);
        }
      },
    });
  }
}
