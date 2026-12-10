import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { MatButton, MatIconButton } from '@angular/material/button';
import { MatDialog } from '@angular/material/dialog';
import { MatFormField, MatLabel, MatSuffix } from '@angular/material/form-field';
import { MatIcon } from '@angular/material/icon';
import { MatInput } from '@angular/material/input';
import { MatPaginator, PageEvent } from '@angular/material/paginator';
import { MatSelect, MatOption } from '@angular/material/select';
import { MatSort, MatSortHeader, Sort } from '@angular/material/sort';
import { MatTableModule } from '@angular/material/table';
import { MatTooltip } from '@angular/material/tooltip';
import { debounceTime, distinctUntilChanged } from 'rxjs';
import { AuthService } from '../../core/auth/auth.service';
import { P } from '../../core/auth/permissions';
import { LookupService } from '../../shared/api/lookup.service';
import { ProductsApi } from '../../shared/api/catalog.api';
import { PageHeaderComponent } from '../../shared/components/page-header.component';
import { StateComponent } from '../../shared/components/state.component';
import { StatusChipComponent } from '../../shared/components/status-chip.component';
import { Category, Product } from '../../shared/models/api';
import { ApiError, toApiError } from '../../shared/utils/api-error';
import { UiService } from '../../shared/utils/ui.service';
import { CategoriesDialogComponent } from './categories-dialog.component';
import { ProductFormDialogComponent } from './product-form-dialog.component';

@Component({
  selector: 'app-products',
  imports: [
    DatePipe, ReactiveFormsModule, MatButton, MatIconButton, MatFormField, MatLabel, MatSuffix, MatIcon, MatInput, MatSelect, MatOption,
    MatTableModule, MatSort, MatSortHeader, MatPaginator, MatTooltip, PageHeaderComponent, StateComponent, StatusChipComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './products.component.html',
})
export class ProductsComponent implements OnInit {
  private readonly api = inject(ProductsApi);
  private readonly dialog = inject(MatDialog);
  private readonly ui = inject(UiService);
  private readonly lookup = inject(LookupService);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly auth = inject(AuthService);
  protected readonly P = P;

  protected readonly columns = ['sku', 'name', 'category', 'unit', 'status', 'updatedAt', 'actions'];
  protected readonly loading = signal(true);
  protected readonly error = signal<ApiError | null>(null);
  protected readonly rows = signal<Product[]>([]);
  protected readonly total = signal(0);
  protected readonly categories = signal<Category[]>([]);
  protected readonly page = signal(0);
  protected readonly size = signal(20);
  protected readonly sort = signal('createdAt,desc');
  protected readonly categoryName = computed(() => new Map(this.categories().map((c) => [c.id, c.name])));

  protected readonly q = new FormControl('', { nonNullable: true });
  protected readonly category = new FormControl('', { nonNullable: true });
  protected readonly active = new FormControl('', { nonNullable: true });

  ngOnInit(): void {
    this.api.categories().subscribe({ next: (list) => this.categories.set(list), error: () => undefined });
    this.q.valueChanges.pipe(debounceTime(300), distinctUntilChanged(), takeUntilDestroyed(this.destroyRef)).subscribe(() => this.reset());
    this.category.valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(() => this.reset());
    this.active.valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(() => this.reset());
    this.load();
  }

  protected load(): void {
    this.loading.set(true);
    this.api
      .list({
        page: this.page(), size: this.size(), sort: this.sort(), q: this.q.value.trim(),
        categoryId: this.category.value, active: this.active.value === '' ? null : this.active.value === 'true',
      })
      .subscribe({
        next: (result) => {
          this.rows.set(result.content);
          this.total.set(result.totalElements);
          this.error.set(null);
          this.loading.set(false);
        },
        error: (e: unknown) => {
          this.error.set(toApiError(e));
          this.loading.set(false);
        },
      });
  }

  private reset(): void {
    this.page.set(0);
    this.load();
  }

  protected onPage(event: PageEvent): void {
    this.page.set(event.pageIndex);
    this.size.set(event.pageSize);
    this.load();
  }

  protected onSort(sort: Sort): void {
    this.sort.set(sort.direction ? `${sort.active},${sort.direction}` : 'createdAt,desc');
    this.reset();
  }

  protected edit(product?: Product): void {
    this.dialog
      .open(ProductFormDialogComponent, { data: { product, categories: this.categories() }, autoFocus: 'first-tabbable' })
      .afterClosed()
      .subscribe((saved?: Product) => {
        if (saved) {
          this.lookup.invalidate();
          this.ui.success(product ? 'Product updated' : 'Product created');
          this.load();
        }
      });
  }

  protected manageCategories(): void {
    this.dialog
      .open(CategoriesDialogComponent, { data: { categories: this.categories() } })
      .afterClosed()
      .subscribe(() => this.api.categories().subscribe((list) => this.categories.set(list)));
  }

  protected deactivate(product: Product): void {
    this.ui
      .confirm({
        title: 'Deactivate product',
        message: `"${product.name}" (${product.sku}) will no longer be available for new orders. Existing orders are not affected.`,
        confirmText: 'Deactivate',
        danger: true,
      })
      .subscribe(() =>
        this.api.deactivate(product.id).subscribe({
          next: () => {
            this.lookup.invalidate();
            this.ui.success('Product deactivated');
            this.load();
          },
          error: (e: unknown) => this.ui.error(toApiError(e)),
        }),
      );
  }
}
