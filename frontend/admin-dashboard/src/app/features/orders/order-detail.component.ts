import { DatePipe, DecimalPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { MatButton } from '@angular/material/button';
import { MatIcon } from '@angular/material/icon';
import { MatTableModule } from '@angular/material/table';
import { RouterLink } from '@angular/router';
import { forkJoin, interval } from 'rxjs';
import { AuthService } from '../../core/auth/auth.service';
import { P } from '../../core/auth/permissions';
import { LookupService } from '../../shared/api/lookup.service';
import { OrdersApi } from '../../shared/api/operations.api';
import { PageHeaderComponent } from '../../shared/components/page-header.component';
import { StateComponent } from '../../shared/components/state.component';
import { StatusChipComponent } from '../../shared/components/status-chip.component';
import { Order, OrderProcess } from '../../shared/models/api';
import { ApiError, toApiError } from '../../shared/utils/api-error';
import { humanize } from '../../shared/utils/labels';
import { UiService } from '../../shared/utils/ui.service';

/** Gosterilen mutlu yol adimlari (iptal/basarisizlik ayrica gosterilir). */
const HAPPY_PATH = ['RESERVING_STOCK', 'CONFIRMED', 'PREPARING', 'READY_FOR_SHIPMENT', 'SHIPPED', 'DELIVERED'] as const;

@Component({
  selector: 'app-order-detail',
  imports: [DatePipe, DecimalPipe, RouterLink, MatButton, MatIcon, MatTableModule, PageHeaderComponent, StateComponent, StatusChipComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './order-detail.component.html',
  styleUrl: './order-detail.component.scss',
})
export class OrderDetailComponent implements OnInit {
  readonly id = input.required<string>();
  private readonly api = inject(OrdersApi);
  private readonly ui = inject(UiService);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly lookup = inject(LookupService);
  protected readonly auth = inject(AuthService);
  protected readonly P = P;
  protected readonly humanize = humanize;
  protected readonly itemColumns = ['product', 'quantity', 'unit'];

  protected readonly loading = signal(true);
  protected readonly busy = signal(false);
  protected readonly error = signal<ApiError | null>(null);
  protected readonly order = signal<Order | null>(null);
  protected readonly process = signal<OrderProcess | null>(null);

  protected readonly steps = computed(() => {
    const status = this.process()?.status;
    const idx = status ? HAPPY_PATH.indexOf(status as (typeof HAPPY_PATH)[number]) : -1;
    return HAPPY_PATH.map((s, i) => ({ status: s, state: idx < 0 ? 'todo' : i < idx ? 'done' : i === idx ? 'current' : 'todo' }));
  });
  protected readonly off = computed(() => {
    const s = this.process()?.status;
    return s === 'CANCELLED' || s === 'FAILED' || s === 'CANCELLATION_PENDING' ? s : null;
  });
  protected readonly canCancel = computed(() => {
    const next = this.process()?.allowedNext ?? [];
    return this.auth.can(P.ORDER_CANCEL) && (next.includes('CANCELLATION_PENDING') || next.includes('CANCELLED'));
  });
  protected readonly canPrepare = computed(() => this.auth.can(P.ORDER_PREPARE) && (this.process()?.allowedNext ?? []).includes('PREPARING'));
  protected readonly canReady = computed(() => this.auth.can(P.ORDER_PREPARE) && (this.process()?.allowedNext ?? []).includes('READY_FOR_SHIPMENT'));

  ngOnInit(): void {
    this.lookup.load().subscribe();
    this.load();
    // Saga asenkrondur: surec bitene kadar 3 sn'de bir sessizce yenile
    interval(3000)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(() => {
        if (this.process() && !this.process()!.terminal) {
          this.load(true);
        }
      });
  }

  protected load(silent = false): void {
    if (!silent) {
      this.loading.set(true);
    }
    forkJoin({ order: this.api.get(this.id()), process: this.api.process(this.id()) }).subscribe({
      next: ({ order, process }) => {
        this.order.set(order);
        this.process.set(process);
        this.error.set(null);
        this.loading.set(false);
      },
      error: (e: unknown) => {
        if (!silent || !this.order()) {
          this.error.set(toApiError(e));
        }
        this.loading.set(false);
      },
    });
  }

  protected cancel(): void {
    this.ui
      .confirm({
        title: 'Cancel order',
        message: 'The reserved stock is released and the order is cancelled. This cannot be undone.',
        confirmText: 'Cancel order',
        danger: true,
        reasonLabel: 'Reason (optional)',
      })
      .subscribe((reason) => this.act(this.api.cancel(this.id(), reason), 'Cancellation requested'));
  }

  protected prepare(): void {
    this.act(this.api.prepare(this.id()), 'Preparation started');
  }

  protected ready(): void {
    this.ui
      .confirm({ title: 'Mark ready for shipment', message: 'The order is packed and handed over for dispatch. It can no longer be cancelled.', confirmText: 'Mark ready' })
      .subscribe(() => this.act(this.api.ready(this.id()), 'Order is ready for shipment'));
  }

  private act(call: ReturnType<OrdersApi['cancel']>, message: string): void {
    this.busy.set(true);
    call.subscribe({
      next: () => {
        this.busy.set(false);
        this.ui.success(message);
        this.load(true);
      },
      error: (e: unknown) => {
        this.busy.set(false);
        this.ui.error(toApiError(e));
        this.load(true);
      },
    });
  }
}
