import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { AbstractControl, FormBuilder, ReactiveFormsModule, ValidationErrors, Validators } from '@angular/forms';
import { MatButton } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogActions, MatDialogContent, MatDialogRef, MatDialogTitle } from '@angular/material/dialog';
import { MatError, MatFormField, MatHint, MatLabel } from '@angular/material/form-field';
import { MatInput } from '@angular/material/input';
import { MatSelect, MatOption } from '@angular/material/select';
import { InventoryApi } from '../../shared/api/catalog.api';
import { LookupService } from '../../shared/api/lookup.service';
import { StockItem } from '../../shared/models/api';
import { toApiError } from '../../shared/utils/api-error';
import { applyServerErrors, errorText } from '../../shared/utils/form-utils';
import { UiService } from '../../shared/utils/ui.service';

/** IN/OUT: pozitif miktar. ADJUSTMENT: isaretli (0 olmayan) miktar + gerekce (backend kurallariyla ayni). */
function quantityRules(group: AbstractControl): ValidationErrors | null {
  const type = group.get('type')?.value;
  const quantity = Number(group.get('quantity')?.value);
  const reason = String(group.get('reason')?.value ?? '').trim();
  if (!Number.isFinite(quantity) || quantity === 0) {
    return { quantity: 'Enter a quantity other than zero' };
  }
  if ((type === 'IN' || type === 'OUT') && quantity < 0) {
    return { quantity: 'Quantity must be positive for receipts and issues' };
  }
  if (type === 'ADJUSTMENT' && !reason) {
    return { reason: 'A reason is required for adjustments' };
  }
  return null;
}

@Component({
  selector: 'app-adjust-dialog',
  imports: [ReactiveFormsModule, MatDialogTitle, MatDialogContent, MatDialogActions, MatFormField, MatLabel, MatError, MatHint, MatInput, MatSelect, MatOption, MatButton],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h2 mat-dialog-title>Adjust stock</h2>
    <form [formGroup]="form" (ngSubmit)="submit()" novalidate>
      <mat-dialog-content class="grid-form">
        <mat-form-field appearance="outline" class="span-all"><mat-label>Warehouse</mat-label>
          <mat-select formControlName="warehouseId">@for (w of lookup.warehouses(); track w.id) { <mat-option [value]="w.id">{{ w.name }} ({{ w.code }})</mat-option> }</mat-select>
          <mat-error>{{ text('warehouseId', 'Warehouse') }}</mat-error></mat-form-field>
        <mat-form-field appearance="outline" class="span-all"><mat-label>Product</mat-label>
          <mat-select formControlName="productId">@for (p of lookup.products(); track p.id) { <mat-option [value]="p.id">{{ p.name }} ({{ p.sku }})</mat-option> }</mat-select>
          <mat-error>{{ text('productId', 'Product') }}</mat-error></mat-form-field>
        <mat-form-field appearance="outline"><mat-label>Type</mat-label>
          <mat-select formControlName="type">
            <mat-option value="IN">Receipt (IN)</mat-option><mat-option value="OUT">Issue (OUT)</mat-option><mat-option value="ADJUSTMENT">Correction (ADJUSTMENT)</mat-option>
          </mat-select></mat-form-field>
        <mat-form-field appearance="outline"><mat-label>Quantity</mat-label>
          <input matInput type="number" step="any" formControlName="quantity" />
          <mat-hint>{{ form.controls.type.value === 'ADJUSTMENT' ? 'Signed: negative reduces stock' : 'Positive amount' }}</mat-hint>
          <mat-error>{{ text('quantity', 'Quantity') }}</mat-error></mat-form-field>
        <mat-form-field appearance="outline" class="span-all"><mat-label>Reason {{ form.controls.type.value === 'ADJUSTMENT' ? '' : '(optional)' }}</mat-label>
          <input matInput formControlName="reason" maxlength="255" />
          <mat-error>{{ text('reason', 'Reason') }}</mat-error></mat-form-field>
      </mat-dialog-content>
      <mat-dialog-actions align="end">
        <button mat-button type="button" (click)="ref.close()">Cancel</button>
        <button mat-flat-button type="submit" [disabled]="busy()">Apply</button>
      </mat-dialog-actions>
    </form>
  `,
})
export class AdjustDialogComponent {
  private readonly data = inject<{ item?: StockItem }>(MAT_DIALOG_DATA);
  protected readonly ref = inject(MatDialogRef<AdjustDialogComponent, boolean>);
  protected readonly lookup = inject(LookupService);
  private readonly api = inject(InventoryApi);
  private readonly ui = inject(UiService);
  /** Ayni basilan istegin tekrarinda (cift tiklama/ag hatasi) stok iki kez degismesin. */
  private readonly idempotencyKey = crypto.randomUUID();

  protected readonly busy = signal(false);
  protected readonly submitted = signal(false);
  protected readonly form = inject(FormBuilder).group(
    {
      warehouseId: [this.data.item?.warehouseId ?? '', [Validators.required]],
      productId: [this.data.item?.productId ?? '', [Validators.required]],
      type: ['IN' as 'IN' | 'OUT' | 'ADJUSTMENT', [Validators.required]],
      quantity: [null as number | null, [Validators.required]],
      reason: ['', [Validators.maxLength(255)]],
    },
    { validators: quantityRules },
  );

  protected text(field: 'warehouseId' | 'productId' | 'quantity' | 'reason', label: string): string {
    if (field === 'reason' && this.form.errors?.['reason'] && this.submitted()) {
      return String(this.form.errors['reason']);
    }
    if (field === 'quantity' && this.form.errors?.['quantity'] && this.submitted()) {
      return String(this.form.errors['quantity']);
    }
    return errorText(this.form.controls[field], label);
  }

  protected submit(): void {
    this.submitted.set(true);
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      // Grup duzeyi hatalari ilgili alana yazilir
      const errors = this.form.errors;
      if (errors?.['quantity']) {
        this.form.controls.quantity.setErrors({ server: String(errors['quantity']) });
      }
      if (errors?.['reason']) {
        this.form.controls.reason.setErrors({ server: String(errors['reason']) });
      }
      return;
    }
    this.busy.set(true);
    const v = this.form.getRawValue();
    this.api
      .adjust({ warehouseId: v.warehouseId!, productId: v.productId!, type: v.type!, quantity: Number(v.quantity), reason: (v.reason ?? '').trim() || null }, this.idempotencyKey)
      .subscribe({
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
