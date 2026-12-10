import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButton } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogActions, MatDialogContent, MatDialogRef, MatDialogTitle } from '@angular/material/dialog';
import { MatError, MatFormField, MatLabel } from '@angular/material/form-field';
import { MatInput } from '@angular/material/input';
import { Observable } from 'rxjs';
import { ShipmentsApi } from '../../shared/api/operations.api';
import { toApiError } from '../../shared/utils/api-error';
import { applyServerErrors, errorText } from '../../shared/utils/form-utils';
import { UiService } from '../../shared/utils/ui.service';

export type ShipmentAction = 'dispatch' | 'deliver' | 'track';

const TITLES: Record<ShipmentAction, string> = { dispatch: 'Dispatch shipment', deliver: 'Confirm delivery', track: 'Add tracking point' };

/** Sevk, teslim ve takip noktasi formlari tek diyalogda (eyleme gore alanlar). */
@Component({
  selector: 'app-shipment-action-dialog',
  imports: [ReactiveFormsModule, MatDialogTitle, MatDialogContent, MatDialogActions, MatFormField, MatLabel, MatError, MatInput, MatButton],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h2 mat-dialog-title>{{ title }}</h2>
    <form [formGroup]="form" (ngSubmit)="submit()" novalidate>
      <mat-dialog-content class="grid-form">
        @switch (data.action) {
          @case ('dispatch') {
            <mat-form-field appearance="outline"><mat-label>Carrier</mat-label><input matInput formControlName="carrier" maxlength="100" /><mat-error>{{ text('carrier', 'Carrier') }}</mat-error></mat-form-field>
            <mat-form-field appearance="outline"><mat-label>Vehicle plate</mat-label><input matInput formControlName="vehiclePlate" maxlength="32" /><mat-error>{{ text('vehiclePlate', 'Vehicle plate') }}</mat-error></mat-form-field>
            <mat-form-field appearance="outline"><mat-label>Driver (optional)</mat-label><input matInput formControlName="driverName" maxlength="100" /></mat-form-field>
            <mat-form-field appearance="outline"><mat-label>Packages (optional)</mat-label><input matInput type="number" min="1" formControlName="packageCount" /><mat-error>{{ text('packageCount', 'Packages') }}</mat-error></mat-form-field>
          }
          @case ('deliver') {
            <mat-form-field appearance="outline" class="span-all"><mat-label>Received by</mat-label><input matInput formControlName="receivedBy" maxlength="200" /><mat-error>{{ text('receivedBy', 'Receiver') }}</mat-error></mat-form-field>
            <mat-form-field appearance="outline" class="span-all"><mat-label>Notes (optional)</mat-label><textarea matInput rows="2" formControlName="notes" maxlength="500"></textarea></mat-form-field>
          }
          @case ('track') {
            <mat-form-field appearance="outline"><mat-label>Type</mat-label><input matInput formControlName="type" maxlength="64" placeholder="CHECKPOINT" /><mat-error>{{ text('type', 'Type') }}</mat-error></mat-form-field>
            <mat-form-field appearance="outline"><mat-label>Location (optional)</mat-label><input matInput formControlName="location" maxlength="200" /></mat-form-field>
            <mat-form-field appearance="outline" class="span-all"><mat-label>Description (optional)</mat-label><input matInput formControlName="description" maxlength="500" /></mat-form-field>
          }
        }
      </mat-dialog-content>
      <mat-dialog-actions align="end">
        <button mat-button type="button" (click)="ref.close()">Cancel</button>
        <button mat-flat-button type="submit" [disabled]="busy()">{{ title }}</button>
      </mat-dialog-actions>
    </form>
  `,
})
export class ShipmentActionDialogComponent {
  protected readonly data = inject<{ action: ShipmentAction; shipmentId: string }>(MAT_DIALOG_DATA);
  protected readonly ref = inject(MatDialogRef<ShipmentActionDialogComponent, boolean>);
  private readonly api = inject(ShipmentsApi);
  private readonly ui = inject(UiService);

  protected readonly title = TITLES[this.data.action];
  protected readonly busy = signal(false);
  protected readonly form = inject(FormBuilder).group({
    carrier: ['', this.data.action === 'dispatch' ? [Validators.required, Validators.maxLength(100)] : []],
    vehiclePlate: ['', this.data.action === 'dispatch' ? [Validators.required, Validators.maxLength(32)] : []],
    driverName: [''],
    packageCount: [null as number | null, [Validators.min(1)]],
    receivedBy: ['', this.data.action === 'deliver' ? [Validators.required, Validators.maxLength(200)] : []],
    notes: [''],
    type: ['CHECKPOINT', this.data.action === 'track' ? [Validators.required, Validators.pattern(/^[A-Z][A-Z0-9_]{1,63}$/)] : []],
    location: [''],
    description: [''],
  });

  protected text(field: 'carrier' | 'vehiclePlate' | 'packageCount' | 'receivedBy' | 'type', label: string): string {
    if (field === 'type' && this.form.controls.type.hasError('pattern')) {
      return 'Use upper case letters, digits and underscores (e.g. CHECKPOINT)';
    }
    return errorText(this.form.controls[field], label);
  }

  protected submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    this.busy.set(true);
    const v = this.form.getRawValue();
    const id = this.data.shipmentId;
    let call$: Observable<unknown>;
    switch (this.data.action) {
      case 'dispatch':
        call$ = this.api.dispatch(id, { carrier: (v.carrier ?? '').trim(), vehiclePlate: (v.vehiclePlate ?? '').trim(), driverName: (v.driverName ?? '').trim() || null, packageCount: v.packageCount ?? null });
        break;
      case 'deliver':
        call$ = this.api.deliver(id, { receivedBy: (v.receivedBy ?? '').trim(), notes: (v.notes ?? '').trim() || null });
        break;
      default:
        call$ = this.api.addTracking(id, { type: (v.type ?? '').trim(), location: (v.location ?? '').trim() || null, description: (v.description ?? '').trim() || null });
    }
    call$.subscribe({
      next: () => this.ref.close(true),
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
