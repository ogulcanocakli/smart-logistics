import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButton } from '@angular/material/button';
import { MatFormField, MatLabel, MatError } from '@angular/material/form-field';
import { MatIcon } from '@angular/material/icon';
import { MatInput } from '@angular/material/input';
import { MatTableModule } from '@angular/material/table';
import { AuthService } from '../../core/auth/auth.service';
import { P } from '../../core/auth/permissions';
import { LookupService } from '../../shared/api/lookup.service';
import { OrdersApi } from '../../shared/api/operations.api';
import { PageHeaderComponent } from '../../shared/components/page-header.component';
import { StateComponent } from '../../shared/components/state.component';
import { StatusChipComponent } from '../../shared/components/status-chip.component';
import { Store } from '../../shared/models/api';
import { ApiError, toApiError } from '../../shared/utils/api-error';
import { applyServerErrors, errorText } from '../../shared/utils/form-utils';
import { UiService } from '../../shared/utils/ui.service';

@Component({
  selector: 'app-stores',
  imports: [DatePipe, ReactiveFormsModule, MatButton, MatFormField, MatLabel, MatError, MatInput, MatIcon, MatTableModule, PageHeaderComponent, StateComponent, StatusChipComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-page-header title="Stores" subtitle="Delivery destinations that place orders" />
    @if (auth.can(P.STORE_WRITE)) {
      <form [formGroup]="form" (ngSubmit)="add()" class="toolbar-row add" novalidate>
        <mat-form-field appearance="outline" subscriptSizing="dynamic"><mat-label>Code</mat-label>
          <input matInput formControlName="code" maxlength="32" autocomplete="off" /><mat-error>{{ errorText(form.controls.code, 'Code') }}</mat-error></mat-form-field>
        <mat-form-field appearance="outline" subscriptSizing="dynamic"><mat-label>Name</mat-label>
          <input matInput formControlName="name" maxlength="200" /><mat-error>{{ errorText(form.controls.name, 'Name') }}</mat-error></mat-form-field>
        <mat-form-field appearance="outline" subscriptSizing="dynamic"><mat-label>City</mat-label>
          <input matInput formControlName="city" maxlength="100" /><mat-error>{{ errorText(form.controls.city, 'City') }}</mat-error></mat-form-field>
        <button mat-flat-button type="submit" [disabled]="busy()"><mat-icon aria-hidden="true">add</mat-icon>Add store</button>
      </form>
    }
    <app-state [loading]="loading()" [error]="error()" [empty]="rows().length === 0" emptyText="No stores yet." (retry)="load()">
      <div class="table-wrap">
        <table mat-table [dataSource]="rows()">
          <ng-container matColumnDef="code"><th mat-header-cell *matHeaderCellDef>Code</th><td mat-cell *matCellDef="let s" class="mono">{{ s.code }}</td></ng-container>
          <ng-container matColumnDef="name"><th mat-header-cell *matHeaderCellDef>Name</th><td mat-cell *matCellDef="let s">{{ s.name }}</td></ng-container>
          <ng-container matColumnDef="city"><th mat-header-cell *matHeaderCellDef>City</th><td mat-cell *matCellDef="let s">{{ s.city }}</td></ng-container>
          <ng-container matColumnDef="status"><th mat-header-cell *matHeaderCellDef>Status</th><td mat-cell *matCellDef="let s"><app-status-chip [status]="s.active ? 'ACTIVE' : 'INACTIVE'" /></td></ng-container>
          <ng-container matColumnDef="createdAt"><th mat-header-cell *matHeaderCellDef>Created</th><td mat-cell *matCellDef="let s">{{ s.createdAt | date: 'short' }}</td></ng-container>
          <tr mat-header-row *matHeaderRowDef="columns"></tr>
          <tr mat-row *matRowDef="let row; columns: columns"></tr>
        </table>
      </div>
    </app-state>
  `,
  styles: `.add { margin-bottom: 16px; }`,
})
export class StoresComponent implements OnInit {
  private readonly api = inject(OrdersApi);
  private readonly ui = inject(UiService);
  private readonly lookup = inject(LookupService);
  protected readonly auth = inject(AuthService);
  protected readonly P = P;
  protected readonly errorText = errorText;
  protected readonly columns = ['code', 'name', 'city', 'status', 'createdAt'];

  protected readonly loading = signal(true);
  protected readonly busy = signal(false);
  protected readonly error = signal<ApiError | null>(null);
  protected readonly rows = signal<Store[]>([]);
  protected readonly form = inject(FormBuilder).nonNullable.group({
    code: ['', [Validators.required, Validators.maxLength(32)]],
    name: ['', [Validators.required, Validators.maxLength(200)]],
    city: ['', [Validators.required, Validators.maxLength(100)]],
  });

  ngOnInit(): void {
    this.load();
  }

  protected load(): void {
    this.loading.set(true);
    this.api.stores().subscribe({
      next: (stores) => {
        this.rows.set(stores);
        this.error.set(null);
        this.loading.set(false);
      },
      error: (e: unknown) => {
        this.error.set(toApiError(e));
        this.loading.set(false);
      },
    });
  }

  protected add(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    this.busy.set(true);
    const v = this.form.getRawValue();
    this.api.createStore({ code: v.code.trim(), name: v.name.trim(), city: v.city.trim() }).subscribe({
      next: () => {
        this.form.reset();
        this.busy.set(false);
        this.lookup.invalidate();
        this.ui.success('Store added');
        this.load();
      },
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
