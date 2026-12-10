import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButton } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogActions, MatDialogContent, MatDialogRef, MatDialogTitle } from '@angular/material/dialog';
import { MatError, MatFormField, MatLabel } from '@angular/material/form-field';
import { MatInput } from '@angular/material/input';
import { MatSelect, MatOption } from '@angular/material/select';
import { WarehousesApi } from '../../shared/api/catalog.api';
import { WAREHOUSE_STATUSES, Warehouse } from '../../shared/models/api';
import { toApiError } from '../../shared/utils/api-error';
import { applyServerErrors, errorText } from '../../shared/utils/form-utils';
import { UiService } from '../../shared/utils/ui.service';

@Component({
  selector: 'app-warehouse-form-dialog',
  imports: [ReactiveFormsModule, MatDialogTitle, MatDialogContent, MatDialogActions, MatFormField, MatLabel, MatError, MatInput, MatSelect, MatOption, MatButton],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h2 mat-dialog-title>{{ data.warehouse ? 'Edit warehouse' : 'New warehouse' }}</h2>
    <form [formGroup]="form" (ngSubmit)="submit()" novalidate>
      <mat-dialog-content class="grid-form">
        <mat-form-field appearance="outline"><mat-label>Code</mat-label>
          <input matInput formControlName="code" maxlength="32" autocomplete="off" /><mat-error>{{ text('code', 'Code') }}</mat-error></mat-form-field>
        <mat-form-field appearance="outline"><mat-label>Name</mat-label>
          <input matInput formControlName="name" maxlength="200" /><mat-error>{{ text('name', 'Name') }}</mat-error></mat-form-field>
        <mat-form-field appearance="outline" class="span-all"><mat-label>Address</mat-label>
          <input matInput formControlName="addressLine" maxlength="300" /><mat-error>{{ text('addressLine', 'Address') }}</mat-error></mat-form-field>
        <mat-form-field appearance="outline"><mat-label>City</mat-label>
          <input matInput formControlName="city" maxlength="100" /><mat-error>{{ text('city', 'City') }}</mat-error></mat-form-field>
        <mat-form-field appearance="outline"><mat-label>Country</mat-label>
          <input matInput formControlName="country" maxlength="100" /><mat-error>{{ text('country', 'Country') }}</mat-error></mat-form-field>
        <mat-form-field appearance="outline"><mat-label>Status</mat-label>
          <mat-select formControlName="status">@for (s of statuses; track s) { <mat-option [value]="s">{{ s }}</mat-option> }</mat-select></mat-form-field>
        <mat-form-field appearance="outline"><mat-label>Capacity (m³)</mat-label>
          <input matInput type="number" min="0" step="any" formControlName="capacityM3" /><mat-error>{{ text('capacityM3', 'Capacity') }}</mat-error></mat-form-field>
      </mat-dialog-content>
      <mat-dialog-actions align="end">
        <button mat-button type="button" (click)="ref.close()">Cancel</button>
        <button mat-flat-button type="submit" [disabled]="busy()">{{ data.warehouse ? 'Save changes' : 'Create warehouse' }}</button>
      </mat-dialog-actions>
    </form>
  `,
})
export class WarehouseFormDialogComponent {
  protected readonly data = inject<{ warehouse?: Warehouse }>(MAT_DIALOG_DATA);
  protected readonly ref = inject(MatDialogRef<WarehouseFormDialogComponent, Warehouse>);
  private readonly api = inject(WarehousesApi);
  private readonly ui = inject(UiService);

  protected readonly statuses = WAREHOUSE_STATUSES;
  protected readonly busy = signal(false);
  protected readonly form = inject(FormBuilder).group({
    code: [this.data.warehouse?.code ?? '', [Validators.required, Validators.maxLength(32)]],
    name: [this.data.warehouse?.name ?? '', [Validators.required, Validators.maxLength(200)]],
    addressLine: [this.data.warehouse?.addressLine ?? '', [Validators.maxLength(300)]],
    city: [this.data.warehouse?.city ?? '', [Validators.required, Validators.maxLength(100)]],
    country: [this.data.warehouse?.country ?? '', [Validators.required, Validators.maxLength(100)]],
    status: [this.data.warehouse?.status ?? 'ACTIVE', [Validators.required]],
    capacityM3: [this.data.warehouse?.capacityM3 ?? (null as number | null), [Validators.min(0)]],
  });

  protected text(field: keyof typeof this.form.controls, label: string): string {
    return errorText(this.form.controls[field], label);
  }

  protected submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    this.busy.set(true);
    const v = this.form.getRawValue();
    const request = {
      code: (v.code ?? '').trim(), name: (v.name ?? '').trim(), addressLine: (v.addressLine ?? '').trim() || null,
      city: (v.city ?? '').trim(), country: (v.country ?? '').trim(), status: v.status ?? 'ACTIVE', capacityM3: v.capacityM3 ?? null,
    };
    const call$ = this.data.warehouse ? this.api.update(this.data.warehouse.id, request) : this.api.create(request);
    call$.subscribe({
      next: (saved) => this.ref.close(saved),
      error: (e: unknown) => {
        const error = toApiError(e);
        this.busy.set(false);
        applyServerErrors(this.form, error);
        if (Object.keys(error.fieldErrors).length === 0) {
          this.ui.error(error);
        }
      },
    });
  }
}
