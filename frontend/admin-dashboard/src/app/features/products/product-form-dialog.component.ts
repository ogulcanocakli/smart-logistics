import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButton } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogActions, MatDialogContent, MatDialogRef, MatDialogTitle } from '@angular/material/dialog';
import { MatError, MatFormField, MatLabel } from '@angular/material/form-field';
import { MatInput } from '@angular/material/input';
import { MatSelect, MatOption } from '@angular/material/select';
import { MatSlideToggle } from '@angular/material/slide-toggle';
import { ProductsApi } from '../../shared/api/catalog.api';
import { Category, Product, UNITS } from '../../shared/models/api';
import { toApiError } from '../../shared/utils/api-error';
import { applyServerErrors, errorText } from '../../shared/utils/form-utils';
import { UiService } from '../../shared/utils/ui.service';

@Component({
  selector: 'app-product-form-dialog',
  imports: [ReactiveFormsModule, MatDialogTitle, MatDialogContent, MatDialogActions, MatFormField, MatLabel, MatError, MatInput, MatSelect, MatOption, MatSlideToggle, MatButton],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h2 mat-dialog-title>{{ data.product ? 'Edit product' : 'New product' }}</h2>
    <form [formGroup]="form" (ngSubmit)="submit()" novalidate>
      <mat-dialog-content class="grid-form">
        <mat-form-field appearance="outline">
          <mat-label>SKU</mat-label>
          <input matInput formControlName="sku" maxlength="64" autocomplete="off" />
          <mat-error>{{ text('sku', 'SKU') }}</mat-error>
        </mat-form-field>
        <mat-form-field appearance="outline">
          <mat-label>Barcode</mat-label>
          <input matInput formControlName="barcode" maxlength="64" autocomplete="off" />
          <mat-error>{{ text('barcode', 'Barcode') }}</mat-error>
        </mat-form-field>
        <mat-form-field appearance="outline" class="span-all">
          <mat-label>Name</mat-label>
          <input matInput formControlName="name" maxlength="200" />
          <mat-error>{{ text('name', 'Name') }}</mat-error>
        </mat-form-field>
        <mat-form-field appearance="outline" class="span-all">
          <mat-label>Description</mat-label>
          <textarea matInput rows="2" formControlName="description" maxlength="2000"></textarea>
          <mat-error>{{ text('description', 'Description') }}</mat-error>
        </mat-form-field>
        <mat-form-field appearance="outline">
          <mat-label>Category</mat-label>
          <mat-select formControlName="categoryId">
            <mat-option value="">No category</mat-option>
            @for (c of data.categories; track c.id) {
              <mat-option [value]="c.id">{{ c.name }}</mat-option>
            }
          </mat-select>
        </mat-form-field>
        <mat-form-field appearance="outline">
          <mat-label>Unit</mat-label>
          <mat-select formControlName="unit">
            @for (u of units; track u) {
              <mat-option [value]="u">{{ u }}</mat-option>
            }
          </mat-select>
          <mat-error>{{ text('unit', 'Unit') }}</mat-error>
        </mat-form-field>
        <mat-slide-toggle formControlName="active" class="span-all">Active</mat-slide-toggle>
      </mat-dialog-content>
      <mat-dialog-actions align="end">
        <button mat-button type="button" (click)="ref.close()">Cancel</button>
        <button mat-flat-button type="submit" [disabled]="busy()">{{ data.product ? 'Save changes' : 'Create product' }}</button>
      </mat-dialog-actions>
    </form>
  `,
})
export class ProductFormDialogComponent {
  protected readonly data = inject<{ product?: Product; categories: Category[] }>(MAT_DIALOG_DATA);
  protected readonly ref = inject(MatDialogRef<ProductFormDialogComponent, Product>);
  private readonly api = inject(ProductsApi);
  private readonly ui = inject(UiService);

  protected readonly units = UNITS;
  protected readonly busy = signal(false);
  protected readonly form = inject(FormBuilder).nonNullable.group({
    sku: [this.data.product?.sku ?? '', [Validators.required, Validators.maxLength(64)]],
    barcode: [this.data.product?.barcode ?? '', [Validators.maxLength(64)]],
    name: [this.data.product?.name ?? '', [Validators.required, Validators.maxLength(200)]],
    description: [this.data.product?.description ?? '', [Validators.maxLength(2000)]],
    categoryId: [this.data.product?.categoryId ?? ''],
    unit: [this.data.product?.unit ?? 'PIECE', [Validators.required]],
    active: [this.data.product?.active ?? true],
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
      sku: v.sku.trim(), barcode: v.barcode.trim() || null, name: v.name.trim(), description: v.description.trim() || null,
      categoryId: v.categoryId || null, unit: v.unit, active: v.active,
    };
    const call$ = this.data.product ? this.api.update(this.data.product.id, request) : this.api.create(request);
    call$.subscribe({
      next: (saved) => this.ref.close(saved),
      error: (e: unknown) => {
        const error = toApiError(e);
        this.busy.set(false);
        applyServerErrors(this.form, error);
        // 400 alan hatalari forma yazildi; baska hatalar (409 yinelenen SKU vb.) bildirim olarak gosterilir
        if (Object.keys(error.fieldErrors).length === 0) {
          this.ui.error(error);
        }
      },
    });
  }
}
