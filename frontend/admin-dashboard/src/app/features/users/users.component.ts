import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { MatButton, MatIconButton } from '@angular/material/button';
import { MatDialog } from '@angular/material/dialog';
import { MatFormField, MatLabel } from '@angular/material/form-field';
import { MatIcon } from '@angular/material/icon';
import { MatPaginator, PageEvent } from '@angular/material/paginator';
import { MatSelect, MatOption } from '@angular/material/select';
import { MatTableModule } from '@angular/material/table';
import { MatTooltip } from '@angular/material/tooltip';
import { AuthService } from '../../core/auth/auth.service';
import { LookupService } from '../../shared/api/lookup.service';
import { UsersApi } from '../../shared/api/operations.api';
import { PageHeaderComponent } from '../../shared/components/page-header.component';
import { StateComponent } from '../../shared/components/state.component';
import { StatusChipComponent } from '../../shared/components/status-chip.component';
import { Role, UserAccount } from '../../shared/models/api';
import { ApiError, toApiError } from '../../shared/utils/api-error';
import { humanize } from '../../shared/utils/labels';
import { UiService } from '../../shared/utils/ui.service';
import { ResetPasswordDialogComponent } from './reset-password-dialog.component';
import { UserFormDialogComponent } from './user-form-dialog.component';

@Component({
  selector: 'app-users',
  imports: [DatePipe, ReactiveFormsModule, MatButton, MatIconButton, MatFormField, MatLabel, MatIcon, MatSelect, MatOption, MatTableModule, MatPaginator, MatTooltip, PageHeaderComponent, StateComponent, StatusChipComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-page-header title="Users" subtitle="Accounts, roles and access">
      <button mat-flat-button type="button" (click)="edit()"><mat-icon aria-hidden="true">person_add</mat-icon>New user</button>
    </app-page-header>
    <form class="toolbar-row" (submit)="$event.preventDefault()">
      <mat-form-field appearance="outline" subscriptSizing="dynamic"><mat-label>Role</mat-label>
        <mat-select [formControl]="role"><mat-option value="">All roles</mat-option>
          @for (r of roles(); track r.name) { <mat-option [value]="r.name">{{ humanize(r.name) }}</mat-option> }</mat-select></mat-form-field>
      <mat-form-field appearance="outline" subscriptSizing="dynamic"><mat-label>Status</mat-label>
        <mat-select [formControl]="active"><mat-option value="">All</mat-option><mat-option value="true">Active</mat-option><mat-option value="false">Inactive</mat-option></mat-select></mat-form-field>
    </form>
    <app-state [loading]="loading()" [error]="error()" [empty]="rows().length === 0" emptyText="No users match your filters." (retry)="load()">
      <div class="table-wrap">
        <table mat-table [dataSource]="rows()">
          <ng-container matColumnDef="user"><th mat-header-cell *matHeaderCellDef>User</th>
            <td mat-cell *matCellDef="let u"><strong>{{ u.displayName }}</strong><br /><small class="muted">{{ u.email }}</small></td></ng-container>
          <ng-container matColumnDef="roles"><th mat-header-cell *matHeaderCellDef>Roles</th>
            <td mat-cell *matCellDef="let u">{{ rolesText(u) }}@if (u.storeId) { <br /><small class="muted">Store: {{ lookup.storeName(u.storeId) }}</small> }</td></ng-container>
          <ng-container matColumnDef="status"><th mat-header-cell *matHeaderCellDef>Status</th>
            <td mat-cell *matCellDef="let u"><app-status-chip [status]="u.active ? (u.locked ? 'COMPENSATING' : 'ACTIVE') : 'INACTIVE'" />@if (u.locked) { <small class="muted"> locked</small> }</td></ng-container>
          <ng-container matColumnDef="lastLogin"><th mat-header-cell *matHeaderCellDef>Last sign-in</th><td mat-cell *matCellDef="let u">{{ u.lastLoginAt ? (u.lastLoginAt | date: 'short') : 'Never' }}</td></ng-container>
          <ng-container matColumnDef="actions"><th mat-header-cell *matHeaderCellDef><span class="sr-only">Actions</span></th>
            <td mat-cell *matCellDef="let u">
              <button mat-icon-button type="button" (click)="edit(u)" [attr.aria-label]="'Edit roles of ' + u.displayName" matTooltip="Edit roles"><mat-icon>manage_accounts</mat-icon></button>
              <button mat-icon-button type="button" (click)="resetPassword(u)" [attr.aria-label]="'Reset password of ' + u.displayName" matTooltip="Reset password"><mat-icon>lock_reset</mat-icon></button>
              @if (u.id !== auth.profile()?.id) {
                <button mat-icon-button type="button" (click)="toggle(u)" [attr.aria-label]="(u.active ? 'Deactivate ' : 'Activate ') + u.displayName" [matTooltip]="u.active ? 'Deactivate' : 'Activate'">
                  <mat-icon>{{ u.active ? 'person_off' : 'how_to_reg' }}</mat-icon></button>
              }
            </td></ng-container>
          <tr mat-header-row *matHeaderRowDef="columns"></tr>
          <tr mat-row *matRowDef="let row; columns: columns"></tr>
        </table>
      </div>
      <mat-paginator [length]="total()" [pageIndex]="page()" [pageSize]="size()" [pageSizeOptions]="[10, 20, 50]" (page)="onPage($event)" aria-label="Select page of users" />
    </app-state>
  `,
})
export class UsersComponent implements OnInit {
  private readonly api = inject(UsersApi);
  private readonly dialog = inject(MatDialog);
  private readonly ui = inject(UiService);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly auth = inject(AuthService);
  protected readonly lookup = inject(LookupService);
  protected readonly humanize = humanize;
  protected readonly columns = ['user', 'roles', 'status', 'lastLogin', 'actions'];

  protected readonly loading = signal(true);
  protected readonly error = signal<ApiError | null>(null);
  protected readonly rows = signal<UserAccount[]>([]);
  protected readonly roles = signal<Role[]>([]);
  protected readonly total = signal(0);
  protected readonly page = signal(0);
  protected readonly size = signal(20);
  protected readonly role = new FormControl('', { nonNullable: true });
  protected readonly active = new FormControl('', { nonNullable: true });

  ngOnInit(): void {
    this.lookup.load().subscribe();
    this.api.roles().subscribe({ next: (r) => this.roles.set(r), error: () => undefined });
    this.role.valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(() => this.reset());
    this.active.valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(() => this.reset());
    this.load();
  }

  protected load(): void {
    this.loading.set(true);
    this.api.list({ page: this.page(), size: this.size(), sort: 'createdAt,desc', role: this.role.value, active: this.active.value === '' ? null : this.active.value === 'true' }).subscribe({
      next: (r) => {
        this.rows.set(r.content);
        this.total.set(r.totalElements);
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

  protected onPage(e: PageEvent): void {
    this.page.set(e.pageIndex);
    this.size.set(e.pageSize);
    this.load();
  }

  protected rolesText(user: UserAccount): string {
    return user.roles.map(humanize).join(', ');
  }

  protected edit(user?: UserAccount): void {
    this.dialog.open(UserFormDialogComponent, { data: { user, roles: this.roles() }, autoFocus: 'first-tabbable' }).afterClosed().subscribe((saved?: UserAccount) => {
      if (saved) {
        this.ui.success(user ? 'User updated. Their sessions were closed.' : 'User created');
        this.load();
      }
    });
  }

  protected resetPassword(user: UserAccount): void {
    this.dialog.open(ResetPasswordDialogComponent, { data: { user }, autoFocus: 'first-tabbable' }).afterClosed().subscribe((done?: boolean) => {
      if (done) {
        this.ui.success('Password reset. All sessions of this user were closed.');
        this.load();
      }
    });
  }

  protected toggle(user: UserAccount): void {
    const activate = !user.active;
    this.ui
      .confirm({
        title: activate ? 'Activate user' : 'Deactivate user',
        message: activate ? `${user.displayName} will be able to sign in again.` : `${user.displayName} is signed out everywhere and cannot sign in until reactivated.`,
        confirmText: activate ? 'Activate' : 'Deactivate',
        danger: !activate,
      })
      .subscribe(() =>
        this.api.setActive(user.id, activate).subscribe({
          next: () => {
            this.ui.success(activate ? 'User activated' : 'User deactivated');
            this.load();
          },
          error: (e: unknown) => this.ui.error(toApiError(e)),
        }),
      );
  }
}
