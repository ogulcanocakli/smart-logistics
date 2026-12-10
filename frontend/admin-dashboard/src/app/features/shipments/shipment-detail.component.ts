import { DatePipe, DecimalPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { MatButton } from '@angular/material/button';
import { MatDialog } from '@angular/material/dialog';
import { MatIcon } from '@angular/material/icon';
import { MatTableModule } from '@angular/material/table';
import { RouterLink } from '@angular/router';
import { forkJoin, interval } from 'rxjs';
import { AuthService } from '../../core/auth/auth.service';
import { P } from '../../core/auth/permissions';
import { LookupService } from '../../shared/api/lookup.service';
import { ShipmentsApi } from '../../shared/api/operations.api';
import { PageHeaderComponent } from '../../shared/components/page-header.component';
import { StateComponent } from '../../shared/components/state.component';
import { StatusChipComponent } from '../../shared/components/status-chip.component';
import { Shipment, Tracking } from '../../shared/models/api';
import { ApiError, toApiError } from '../../shared/utils/api-error';
import { humanize } from '../../shared/utils/labels';
import { UiService } from '../../shared/utils/ui.service';
import { ShipmentAction, ShipmentActionDialogComponent } from './shipment-action-dialog.component';

@Component({
  selector: 'app-shipment-detail',
  imports: [DatePipe, DecimalPipe, RouterLink, MatButton, MatIcon, MatTableModule, PageHeaderComponent, StateComponent, StatusChipComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <a class="link back" routerLink="/shipments"><mat-icon aria-hidden="true">arrow_back</mat-icon>Shipments</a>
    <app-state [loading]="loading()" [error]="error()" (retry)="load()">
      @if (shipment(); as s) {
        <app-page-header [title]="'Shipment ' + s.shipmentNumber" [subtitle]="'Order ' + s.orderNumber">
          <app-status-chip [status]="s.status" />
          @if (canDispatch()) { <button mat-flat-button type="button" (click)="open('dispatch')">Dispatch</button> }
          @if (canDeliver()) { <button mat-flat-button type="button" (click)="open('deliver')">Confirm delivery</button> }
          @if (canTrack()) { <button mat-stroked-button type="button" (click)="open('track')"><mat-icon aria-hidden="true">add_location</mat-icon>Add tracking point</button> }
        </app-page-header>

        @if (s.status === 'CREATED') {
          <p class="banner" role="status"><mat-icon aria-hidden="true">info</mat-icon>This shipment becomes ready once the warehouse has prepared the order.</p>
        }

        <div class="cols">
          <section>
            <h2>Details</h2>
            <dl>
              <dt>Order</dt><dd><a class="link mono" [routerLink]="['/orders', s.orderId]">{{ s.orderNumber }}</a></dd>
              <dt>Destination</dt><dd>{{ s.destinationName || '—' }}{{ s.destinationCity ? ', ' + s.destinationCity : '' }}</dd>
              <dt>Warehouse</dt><dd>{{ lookup.warehouseName(s.warehouseId) }}</dd>
              <dt>Carrier</dt><dd>{{ s.carrier || '—' }}{{ s.vehiclePlate ? ' · ' + s.vehiclePlate : '' }}{{ s.driverName ? ' · ' + s.driverName : '' }}</dd>
              <dt>Packages</dt><dd>{{ s.packageCount ?? '—' }}</dd>
              <dt>Dispatched</dt><dd>{{ s.dispatchedAt ? (s.dispatchedAt | date: 'medium') : '—' }}</dd>
              <dt>Delivered</dt><dd>{{ s.deliveredAt ? (s.deliveredAt | date: 'medium') + ' · received by ' + s.receivedBy : '—' }}</dd>
            </dl>
            <h2>Items</h2>
            <div class="table-wrap">
              <table mat-table [dataSource]="s.items">
                <ng-container matColumnDef="product"><th mat-header-cell *matHeaderCellDef>Product</th><td mat-cell *matCellDef="let i">{{ lookup.productName(i.productId) }}</td></ng-container>
                <ng-container matColumnDef="quantity"><th mat-header-cell *matHeaderCellDef class="num">Quantity</th><td mat-cell *matCellDef="let i" class="num">{{ i.quantity | number: '1.0-3' }} {{ i.unit }}</td></ng-container>
                <tr mat-header-row *matHeaderRowDef="itemColumns"></tr>
                <tr mat-row *matRowDef="let row; columns: itemColumns"></tr>
              </table>
            </div>
          </section>

          <section>
            <h2>Tracking</h2>
            @if (tracking(); as t) {
              @if (t.degraded) {
                <p class="banner" role="status"><mat-icon aria-hidden="true">warning</mat-icon>Tracking points are temporarily unavailable; only the shipment lifecycle is shown.</p>
              }
              <ol class="timeline">
                @for (e of t.timeline; track $index) {
                  <li>
                    <span class="when">{{ e.occurredAt | date: 'short' }}</span>
                    <span><strong>{{ humanize(e.type) }}</strong>{{ e.location ? ' · ' + e.location : '' }}</span>
                    @if (e.description) { <small class="muted">{{ e.description }}</small> }
                    <small class="muted">{{ e.source === 'LIFECYCLE' ? 'Status change' + (e.actor ? ' by ' + e.actor : '') : 'Tracking point' }}</small>
                  </li>
                }
              </ol>
              @if (t.delivery; as d) {
                <p class="muted">Delivery document: received by {{ d.receivedBy }}{{ d.notes ? ' — ' + d.notes : '' }}</p>
              }
            }
          </section>
        </div>
      }
    </app-state>
  `,
  styles: `
    .back { display: inline-flex; align-items: center; gap: 4px; margin-bottom: 8px; }
    .banner { display: flex; gap: 8px; align-items: center; padding: 10px 14px; border-radius: 10px; background: #ffe9b8; color: #4a3200; }
    .cols { display: grid; grid-template-columns: repeat(auto-fit, minmax(360px, 1fr)); gap: 24px; }
    h2 { font: var(--mat-sys-title-medium); margin: 0 0 8px; }
    dl { display: grid; grid-template-columns: 120px 1fr; gap: 6px 12px; margin: 0 0 24px; } dt { color: var(--mat-sys-on-surface-variant); } dd { margin: 0; }
    .timeline { list-style: none; padding: 0 0 0 16px; margin: 0; display: grid; gap: 12px; border-left: 2px solid var(--mat-sys-outline-variant); }
    .timeline li { display: grid; gap: 2px; } .when { font: var(--mat-sys-label-small); color: var(--mat-sys-on-surface-variant); }
  `,
})
export class ShipmentDetailComponent implements OnInit {
  readonly id = input.required<string>();
  private readonly api = inject(ShipmentsApi);
  private readonly dialog = inject(MatDialog);
  private readonly destroyRef = inject(DestroyRef);
  private readonly ui = inject(UiService);
  protected readonly lookup = inject(LookupService);
  protected readonly auth = inject(AuthService);
  protected readonly humanize = humanize;
  protected readonly itemColumns = ['product', 'quantity'];

  protected readonly loading = signal(true);
  protected readonly error = signal<ApiError | null>(null);
  protected readonly shipment = signal<Shipment | null>(null);
  protected readonly tracking = signal<Tracking | null>(null);

  protected readonly canDispatch = computed(() => this.auth.can(P.SHIPMENT_DISPATCH) && this.shipment()?.status === 'READY');
  protected readonly canDeliver = computed(() => this.auth.can(P.SHIPMENT_DELIVER) && this.shipment()?.status === 'DISPATCHED');
  protected readonly canTrack = computed(() => this.auth.can(P.SHIPMENT_TRACK) && this.shipment()?.status === 'DISPATCHED');

  ngOnInit(): void {
    this.lookup.load().subscribe();
    this.load();
    // CREATED -> READY gecisi siparis hazirlandiktan sonra olayla (asenkron) gelir: o zamana dek sessizce yenile
    interval(3000)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(() => {
        if (this.shipment()?.status === 'CREATED') {
          this.load(true);
        }
      });
  }

  protected load(silent = false): void {
    if (!silent) {
      this.loading.set(true);
    }
    forkJoin({ shipment: this.api.get(this.id()), tracking: this.api.tracking(this.id()) }).subscribe({
      next: ({ shipment, tracking }) => {
        this.shipment.set(shipment);
        this.tracking.set(tracking);
        this.error.set(null);
        this.loading.set(false);
      },
      error: (e: unknown) => {
        if (!silent || !this.shipment()) {
          this.error.set(toApiError(e));
        }
        this.loading.set(false);
      },
    });
  }

  protected open(action: ShipmentAction): void {
    this.dialog.open(ShipmentActionDialogComponent, { data: { action, shipmentId: this.id() }, autoFocus: 'first-tabbable' }).afterClosed().subscribe((done?: boolean) => {
      if (done) {
        this.ui.success(action === 'dispatch' ? 'Shipment dispatched' : action === 'deliver' ? 'Delivery confirmed' : 'Tracking point added');
        this.load();
      }
    });
  }
}
