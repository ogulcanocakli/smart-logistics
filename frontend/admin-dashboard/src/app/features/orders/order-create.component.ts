import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { FormArray, FormBuilder, FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButton, MatIconButton } from '@angular/material/button';
import { MatError, MatFormField, MatLabel } from '@angular/material/form-field';
import { MatIcon } from '@angular/material/icon';
import { MatInput } from '@angular/material/input';
import { MatSelect, MatOption } from '@angular/material/select';
import { Router, RouterLink } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { LookupService } from '../../shared/api/lookup.service';
import { OrdersApi } from '../../shared/api/operations.api';
import { PageHeaderComponent } from '../../shared/components/page-header.component';
import { toApiError } from '../../shared/utils/api-error';
import { applyServerErrors, errorText } from '../../shared/utils/form-utils';
import { UiService } from '../../shared/utils/ui.service';

@Component({
  selector: 'app-order-create',
  imports: [ReactiveFormsModule, RouterLink, MatButton, MatIconButton, MatFormField, MatLabel, MatError, MatIcon, MatInput, MatSelect, MatOption, PageHeaderComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-page-header title="New order" subtitle="Stock is reserved asynchronously after the order is placed" />
    <form [formGroup]="form" (ngSubmit)="submit()" novalidate class="form">
      <div class="grid-form">
        <mat-form-field appearance="outline">
          <mat-label>Store</mat-label>
          <mat-select formControlName="storeId">
            @for (s of lookup.stores(); track s.id) { <mat-option [value]="s.id">{{ s.name }} ({{ s.code }})</mat-option> }
          </mat-select>
          <mat-error>{{ text(form.controls.storeId, 'Store') }}</mat-error>
        </mat-form-field>
        <mat-form-field appearance="outline">
          <mat-label>Fulfilling warehouse</mat-label>
          <mat-select formControlName="warehouseId">
            @for (w of lookup.warehouses(); track w.id) { <mat-option [value]="w.id">{{ w.name }} ({{ w.code }})</mat-option> }
          </mat-select>
          <mat-error>{{ text(form.controls.warehouseId, 'Warehouse') }}</mat-error>
        </mat-form-field>
      </div>

      <h2>Items</h2>
      <div formArrayName="items" class="items">
        @for (item of items.controls; track item; let i = $index) {
          <div class="item" [formGroupName]="i">
            <mat-form-field appearance="outline" subscriptSizing="dynamic" class="grow">
              <mat-label>Product</mat-label>
              <mat-select formControlName="productId" (selectionChange)="onProduct(i)">
                @for (p of lookup.products(); track p.id) { <mat-option [value]="p.id" [disabled]="!p.active">{{ p.name }} ({{ p.sku }}){{ p.active ? '' : ' — inactive' }}</mat-option> }
              </mat-select>
              <mat-error>{{ text(item.get('productId'), 'Product') }}</mat-error>
            </mat-form-field>
            <mat-form-field appearance="outline" subscriptSizing="dynamic" class="qty">
              <mat-label>Quantity</mat-label>
              <input matInput type="number" min="0" step="any" formControlName="quantity" />
              <mat-error>{{ text(item.get('quantity'), 'Quantity') }}</mat-error>
            </mat-form-field>
            <mat-form-field appearance="outline" subscriptSizing="dynamic" class="unit">
              <mat-label>Unit</mat-label>
              <input matInput formControlName="unit" maxlength="16" />
              <mat-error>{{ text(item.get('unit'), 'Unit') }}</mat-error>
            </mat-form-field>
            <button mat-icon-button type="button" (click)="removeItem(i)" [disabled]="items.length === 1" [attr.aria-label]="'Remove item ' + (i + 1)"><mat-icon>delete</mat-icon></button>
          </div>
        }
      </div>
      @if (itemsError()) { <p class="violation" role="alert">{{ itemsError() }}</p> }
      <button mat-stroked-button type="button" (click)="addItem()"><mat-icon aria-hidden="true">add</mat-icon>Add item</button>

      <div class="actions">
        <a mat-button routerLink="/orders">Cancel</a>
        <button mat-flat-button type="submit" [disabled]="busy()">Place order</button>
      </div>
    </form>
  `,
  styles: `
    .form { max-width: 820px; } h2 { font: var(--mat-sys-title-medium); margin: 16px 0 8px; }
    .items { display: grid; gap: 12px; margin-bottom: 12px; }
    .item { display: flex; gap: 12px; align-items: flex-start; flex-wrap: wrap; }
    .grow { flex: 1 1 280px; } .qty { width: 140px; } .unit { width: 120px; }
    .actions { display: flex; gap: 8px; justify-content: flex-end; margin-top: 24px; }
    .violation { color: var(--mat-sys-error); }
  `,
})
export class OrderCreateComponent implements OnInit {
  private readonly api = inject(OrdersApi);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly ui = inject(UiService);
  private readonly fb = inject(FormBuilder);
  protected readonly lookup = inject(LookupService);

  /** Cift tiklama / ag hatasi sonrasi yeniden deneme ikinci siparis uretmesin diye form basina tek anahtar. */
  private idempotencyKey: string = crypto.randomUUID();
  protected readonly busy = signal(false);
  protected readonly itemsError = signal('');

  protected readonly form = this.fb.nonNullable.group({
    storeId: [this.auth.profile()?.storeId ?? '', [Validators.required]],
    warehouseId: ['', [Validators.required]],
    items: this.fb.array<FormGroup>([]),
  });

  protected get items(): FormArray<FormGroup> {
    return this.form.controls.items;
  }

  ngOnInit(): void {
    this.lookup.load().subscribe(() => {
      // Magazaya bagli kullanici yalnizca kendi magazasi icin siparis verir (sunucu da zorlar)
      if (this.auth.profile()?.storeId) {
        this.form.controls.storeId.disable();
      }
    });
    this.addItem();
  }

  protected addItem(): void {
    this.items.push(
      this.fb.nonNullable.group({
        productId: ['', [Validators.required]],
        quantity: [null as number | null, [Validators.required, Validators.min(0.001)]],
        unit: ['PIECE', [Validators.required, Validators.maxLength(16)]],
      }),
    );
  }

  protected removeItem(index: number): void {
    if (this.items.length > 1) {
      this.items.removeAt(index);
    }
  }

  protected onProduct(index: number): void {
    const productId = this.items.at(index).get('productId')?.value as string;
    const product = this.lookup.products().find((p) => p.id === productId);
    if (product) {
      this.items.at(index).get('unit')?.setValue(product.unit);
    }
  }

  protected text(control: import('@angular/forms').AbstractControl | null, label: string): string {
    return errorText(control, label);
  }

  protected submit(): void {
    this.itemsError.set('');
    const productIds = this.items.controls.map((c) => c.get('productId')?.value as string).filter(Boolean);
    if (new Set(productIds).size !== productIds.length) {
      this.itemsError.set('The same product appears more than once. Combine the quantities into one line.');
      return;
    }
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    this.busy.set(true);
    const v = this.form.getRawValue();
    this.api
      .create(
        {
          storeId: this.auth.profile()?.storeId ?? v.storeId,
          warehouseId: v.warehouseId,
          items: v.items.map((i) => ({ productId: String(i['productId']), quantity: Number(i['quantity']), unit: String(i['unit']).trim() })),
        },
        this.idempotencyKey,
      )
      .subscribe({
        next: (order) => {
          this.ui.success(`Order ${order.orderNumber} placed`);
          void this.router.navigate(['/orders', order.id]);
        },
        error: (e: unknown) => {
          const error = toApiError(e);
          this.busy.set(false);
          applyServerErrors(this.form, error);
          // Sunucu icerigi reddettiyse (400/409) yeni anahtar: ayni anahtarla farkli icerik 409 uretirdi
          if (error.status === 400 || error.status === 409) {
            this.idempotencyKey = crypto.randomUUID();
          }
          this.ui.error(error);
        },
      });
  }
}
