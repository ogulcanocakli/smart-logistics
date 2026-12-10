import { DatePipe, DecimalPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButton, MatIconButton } from '@angular/material/button';
import { MatDialog } from '@angular/material/dialog';
import { MatFormField, MatLabel, MatError } from '@angular/material/form-field';
import { MatIcon } from '@angular/material/icon';
import { MatInput } from '@angular/material/input';
import { MatPaginator, PageEvent } from '@angular/material/paginator';
import { MatSelect, MatOption } from '@angular/material/select';
import { MatTableModule } from '@angular/material/table';
import { MatTab, MatTabGroup } from '@angular/material/tabs';
import { MatTooltip } from '@angular/material/tooltip';
import { RouterLink } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { P } from '../../core/auth/permissions';
import { InventoryApi } from '../../shared/api/catalog.api';
import { LookupService } from '../../shared/api/lookup.service';
import { PageHeaderComponent } from '../../shared/components/page-header.component';
import { StateComponent } from '../../shared/components/state.component';
import { StatusChipComponent } from '../../shared/components/status-chip.component';
import { Movement, Reservation, StockItem } from '../../shared/models/api';
import { ApiError, toApiError } from '../../shared/utils/api-error';
import { humanize } from '../../shared/utils/labels';
import { UiService } from '../../shared/utils/ui.service';
import { AdjustDialogComponent } from './adjust-dialog.component';

const UUID = /^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$/;

@Component({
  selector: 'app-inventory',
  imports: [
    DatePipe, DecimalPipe, ReactiveFormsModule, RouterLink, MatButton, MatIconButton, MatFormField, MatLabel, MatError, MatIcon, MatInput,
    MatSelect, MatOption, MatTableModule, MatTabGroup, MatTab, MatPaginator, MatTooltip, PageHeaderComponent, StateComponent, StatusChipComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './inventory.component.html',
})
export class InventoryComponent implements OnInit {
  private readonly api = inject(InventoryApi);
  private readonly dialog = inject(MatDialog);
  private readonly ui = inject(UiService);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly lookup = inject(LookupService);
  protected readonly auth = inject(AuthService);
  protected readonly P = P;
  protected readonly humanize = humanize;

  // ---- stok
  protected readonly stockColumns = ['product', 'warehouse', 'onHand', 'reserved', 'available', 'updatedAt', 'actions'];
  protected readonly stockLoading = signal(true);
  protected readonly stockError = signal<ApiError | null>(null);
  protected readonly stock = signal<StockItem[]>([]);
  protected readonly stockTotal = signal(0);
  protected readonly stockPage = signal(0);
  protected readonly stockSize = signal(20);
  protected readonly stockWarehouse = new FormControl('', { nonNullable: true });
  protected readonly stockProduct = new FormControl('', { nonNullable: true });

  // ---- hareketler
  protected readonly moveColumns = ['createdAt', 'type', 'product', 'warehouse', 'quantity', 'onHandDelta', 'reservedDelta', 'reason'];
  protected readonly moveLoading = signal(false);
  protected readonly moveError = signal<ApiError | null>(null);
  protected readonly movements = signal<Movement[]>([]);
  protected readonly moveTotal = signal(0);
  protected readonly movePage = signal(0);
  protected readonly moveSize = signal(20);
  protected readonly moveWarehouse = new FormControl('', { nonNullable: true });
  protected readonly moveProduct = new FormControl('', { nonNullable: true });
  private movementsLoaded = false;

  // ---- rezervasyonlar
  protected readonly resColumns = ['product', 'warehouse', 'quantity', 'status', 'updatedAt', 'actions'];
  protected readonly orderId = new FormControl('', { nonNullable: true, validators: [Validators.required, Validators.pattern(UUID)] });
  protected readonly reservations = signal<Reservation[] | null>(null);
  protected readonly resLoading = signal(false);
  protected readonly resError = signal<ApiError | null>(null);

  ngOnInit(): void {
    this.lookup.load().subscribe();
    this.stockWarehouse.valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(() => this.resetStock());
    this.stockProduct.valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(() => this.resetStock());
    this.moveWarehouse.valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(() => this.resetMovements());
    this.moveProduct.valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(() => this.resetMovements());
    this.loadStock();
  }

  protected onTab(index: number): void {
    if (index === 1 && !this.movementsLoaded) {
      this.movementsLoaded = true;
      this.loadMovements();
    }
  }

  protected loadStock(): void {
    this.stockLoading.set(true);
    this.api.stock({ page: this.stockPage(), size: this.stockSize(), sort: 'updatedAt,desc', warehouseId: this.stockWarehouse.value, productId: this.stockProduct.value }).subscribe({
      next: (r) => {
        this.stock.set(r.content);
        this.stockTotal.set(r.totalElements);
        this.stockError.set(null);
        this.stockLoading.set(false);
      },
      error: (e: unknown) => {
        this.stockError.set(toApiError(e));
        this.stockLoading.set(false);
      },
    });
  }

  private resetStock(): void {
    this.stockPage.set(0);
    this.loadStock();
  }

  protected onStockPage(e: PageEvent): void {
    this.stockPage.set(e.pageIndex);
    this.stockSize.set(e.pageSize);
    this.loadStock();
  }

  protected loadMovements(): void {
    this.moveLoading.set(true);
    this.api.movements({ page: this.movePage(), size: this.moveSize(), sort: 'createdAt,desc', warehouseId: this.moveWarehouse.value, productId: this.moveProduct.value }).subscribe({
      next: (r) => {
        this.movements.set(r.content);
        this.moveTotal.set(r.totalElements);
        this.moveError.set(null);
        this.moveLoading.set(false);
      },
      error: (e: unknown) => {
        this.moveError.set(toApiError(e));
        this.moveLoading.set(false);
      },
    });
  }

  private resetMovements(): void {
    this.movePage.set(0);
    if (this.movementsLoaded) {
      this.loadMovements();
    }
  }

  protected onMovePage(e: PageEvent): void {
    this.movePage.set(e.pageIndex);
    this.moveSize.set(e.pageSize);
    this.loadMovements();
  }

  protected adjust(item?: StockItem): void {
    this.dialog.open(AdjustDialogComponent, { data: { item }, autoFocus: 'first-tabbable' }).afterClosed().subscribe((done?: boolean) => {
      if (done) {
        this.ui.success('Stock updated');
        this.loadStock();
        if (this.movementsLoaded) {
          this.loadMovements();
        }
      }
    });
  }

  protected findReservations(): void {
    if (this.orderId.invalid) {
      this.orderId.markAsTouched();
      return;
    }
    this.resLoading.set(true);
    this.api.reservationsByOrder(this.orderId.value.trim()).subscribe({
      next: (list) => {
        this.reservations.set(list);
        this.resError.set(null);
        this.resLoading.set(false);
      },
      error: (e: unknown) => {
        this.resError.set(toApiError(e));
        this.resLoading.set(false);
      },
    });
  }

  protected release(reservation: Reservation): void {
    this.ui
      .confirm({
        title: 'Release reservation',
        message: 'The reserved quantity returns to available stock. Releasing a reservation of an active order can cause that order to fail later.',
        confirmText: 'Release',
        danger: true,
      })
      .subscribe(() =>
        this.api.releaseReservation(reservation.id).subscribe({
          next: () => {
            this.ui.success('Reservation released');
            this.findReservations();
            this.loadStock();
          },
          error: (e: unknown) => this.ui.error(toApiError(e)),
        }),
      );
  }
}
