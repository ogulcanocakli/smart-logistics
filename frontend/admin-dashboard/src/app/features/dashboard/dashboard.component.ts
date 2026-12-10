import { DatePipe, DecimalPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { MatButton } from '@angular/material/button';
import { MatCard, MatCardContent } from '@angular/material/card';
import { MatIcon } from '@angular/material/icon';
import { RouterLink } from '@angular/router';
import { forkJoin, interval } from 'rxjs';
import { AuthService } from '../../core/auth/auth.service';
import { P } from '../../core/auth/permissions';
import { ReportsApi } from '../../shared/api/operations.api';
import { LookupService } from '../../shared/api/lookup.service';
import { PageHeaderComponent } from '../../shared/components/page-header.component';
import { StateComponent } from '../../shared/components/state.component';
import { StatusChipComponent } from '../../shared/components/status-chip.component';
import { DailyOrders, Dashboard, WarehouseStock } from '../../shared/models/api';
import { ApiError, toApiError } from '../../shared/utils/api-error';
import { humanize } from '../../shared/utils/labels';

interface Tile { label: string; icon: string; link: string; permission: string; }

const TILES: Tile[] = [
  { label: 'Products', icon: 'inventory_2', link: '/products', permission: P.PRODUCT_READ },
  { label: 'Inventory', icon: 'stacks', link: '/inventory', permission: P.INVENTORY_READ },
  { label: 'Orders', icon: 'receipt_long', link: '/orders', permission: P.ORDER_READ },
  { label: 'Shipments', icon: 'local_shipping', link: '/shipments', permission: P.SHIPMENT_READ },
];

@Component({
  selector: 'app-dashboard',
  imports: [DatePipe, DecimalPipe, MatCard, MatCardContent, MatIcon, MatButton, RouterLink, PageHeaderComponent, StateComponent, StatusChipComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './dashboard.component.html',
  styleUrl: './dashboard.component.scss',
})
export class DashboardComponent implements OnInit {
  private readonly reports = inject(ReportsApi);
  private readonly auth = inject(AuthService);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly lookup = inject(LookupService);

  protected readonly canReport = this.auth.can(P.REPORT_READ);
  protected readonly tiles = TILES.filter((t) => this.auth.can(t.permission));
  protected readonly name = this.auth.profile()?.displayName ?? '';

  protected readonly loading = signal(true);
  protected readonly error = signal<ApiError | null>(null);
  protected readonly data = signal<Dashboard | null>(null);
  protected readonly daily = signal<DailyOrders[]>([]);
  protected readonly stock = signal<WarehouseStock[]>([]);
  protected readonly humanize = humanize;

  protected readonly statusRows = computed(() => {
    const byStatus = this.data()?.orders.byStatus ?? {};
    const total = Math.max(1, ...Object.values(byStatus));
    return Object.entries(byStatus).map(([status, count]) => ({ status, count, width: Math.round((count / total) * 100) }));
  });
  protected readonly maxDaily = computed(() => Math.max(1, ...this.daily().map((d) => Math.max(d.created, d.delivered))));
  protected readonly inTransit = computed(() => this.data()?.shipments.byStatus['DISPATCHED'] ?? 0);

  ngOnInit(): void {
    if (!this.canReport) {
      this.loading.set(false);
      return;
    }
    this.load();
    // Rapor verisi olaylardan beslenir (nihayetinde tutarli): 30 sn'de bir yenile
    interval(30_000).pipe(takeUntilDestroyed(this.destroyRef)).subscribe(() => this.load(true));
  }

  protected load(silent = false): void {
    if (!silent) {
      this.loading.set(true);
    }
    forkJoin({
      dashboard: this.reports.dashboard(),
      daily: this.reports.dailyOrders(this.daysAgo(13), this.daysAgo(0)),
      stock: this.reports.warehouseStock(),
    }).subscribe({
      next: ({ dashboard, daily, stock }) => {
        this.data.set(dashboard);
        this.daily.set(daily);
        this.stock.set(stock);
        this.error.set(null);
        this.loading.set(false);
      },
      error: (e: unknown) => {
        if (!silent || !this.data()) {
          this.error.set(toApiError(e));
        }
        this.loading.set(false);
      },
    });
  }

  private daysAgo(days: number): string {
    const d = new Date();
    d.setUTCDate(d.getUTCDate() - days);
    return d.toISOString().substring(0, 10);
  }

  protected warehouseLabel(row: WarehouseStock): string {
    return row.name ? `${row.name}${row.code ? ' (' + row.code + ')' : ''}` : row.warehouseId.substring(0, 8);
  }
}
