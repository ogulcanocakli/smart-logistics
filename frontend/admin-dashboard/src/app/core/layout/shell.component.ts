import { BreakpointObserver } from '@angular/cdk/layout';
import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { MatBadge } from '@angular/material/badge';
import { MatButton, MatIconButton } from '@angular/material/button';
import { MatDialog } from '@angular/material/dialog';
import { MatIcon } from '@angular/material/icon';
import { MatMenu, MatMenuItem, MatMenuTrigger } from '@angular/material/menu';
import { MatSidenav, MatSidenavContainer, MatSidenavContent } from '@angular/material/sidenav';
import { MatToolbar } from '@angular/material/toolbar';
import { Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { interval, map, startWith } from 'rxjs';
import { NotificationsApi } from '../../shared/api/operations.api';
import { InboxNotification } from '../../shared/models/api';
import { humanize } from '../../shared/utils/labels';
import { AuthService } from '../auth/auth.service';
import { P } from '../auth/permissions';
import { ChangePasswordDialogComponent } from './change-password-dialog.component';

interface NavItem {
  label: string;
  icon: string;
  link: string;
  permissions: readonly string[];
}

const NAV: NavItem[] = [
  { label: 'Dashboard', icon: 'dashboard', link: '/dashboard', permissions: [] },
  { label: 'Products', icon: 'inventory_2', link: '/products', permissions: [P.PRODUCT_READ] },
  { label: 'Warehouses', icon: 'warehouse', link: '/warehouses', permissions: [P.WAREHOUSE_READ] },
  { label: 'Inventory', icon: 'stacks', link: '/inventory', permissions: [P.INVENTORY_READ] },
  { label: 'Orders', icon: 'receipt_long', link: '/orders', permissions: [P.ORDER_READ] },
  { label: 'Shipments', icon: 'local_shipping', link: '/shipments', permissions: [P.SHIPMENT_READ] },
  { label: 'Stores', icon: 'storefront', link: '/stores', permissions: [P.STORE_READ] },
  { label: 'Users', icon: 'group', link: '/users', permissions: [P.USER_MANAGE] },
];

@Component({
  selector: 'app-shell',
  imports: [
    RouterOutlet, RouterLink, RouterLinkActive, MatSidenavContainer, MatSidenav, MatSidenavContent, MatToolbar, DatePipe,
    MatIcon, MatIconButton, MatButton, MatMenu, MatMenuItem, MatMenuTrigger, MatBadge,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './shell.component.html',
  styleUrl: './shell.component.scss',
})
export class ShellComponent {
  protected readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly dialog = inject(MatDialog);
  private readonly notificationsApi = inject(NotificationsApi);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly handset = toSignal(
    inject(BreakpointObserver)
      .observe('(max-width: 900px)')
      .pipe(map((state) => state.matches)),
    { initialValue: false },
  );
  protected readonly navOpen = signal(false);
  protected readonly items = computed(() => NAV.filter((item) => this.auth.canAny(item.permissions)));
  protected readonly environment = location.hostname === 'localhost' || location.hostname === '127.0.0.1' ? 'LOCAL' : location.hostname;
  protected readonly inbox = signal<InboxNotification[]>([]);
  protected readonly unread = computed(() => this.inbox().filter((n) => !n.readAt).length);
  protected readonly canSeeInbox = computed(() => this.auth.can(P.NOTIFICATION_INBOX));
  protected readonly humanize = humanize;

  constructor() {
    if (this.canSeeInbox()) {
      // Gelen kutusunu acilista ve her dakika yenile
      interval(60_000)
        .pipe(startWith(0), takeUntilDestroyed(this.destroyRef))
        .subscribe(() => this.loadInbox());
    }
  }

  protected loadInbox(): void {
    this.notificationsApi.inbox().subscribe({ next: (page) => this.inbox.set(page.content), error: () => undefined });
  }

  protected markRead(notification: InboxNotification): void {
    if (notification.readAt) {
      return;
    }
    this.notificationsApi.markRead(notification.id).subscribe({ next: () => this.loadInbox(), error: () => undefined });
  }

  protected changePassword(): void {
    this.dialog.open(ChangePasswordDialogComponent, { autoFocus: 'first-tabbable' });
  }

  protected signOut(): void {
    this.auth.logout().subscribe(() => void this.router.navigate(['/login']));
  }
}
