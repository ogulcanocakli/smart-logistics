import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButton } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogActions, MatDialogContent, MatDialogTitle, MatDialogClose } from '@angular/material/dialog';
import { MatError, MatFormField, MatLabel } from '@angular/material/form-field';
import { MatInput } from '@angular/material/input';
import { MatListModule } from '@angular/material/list';
import { ProductsApi } from '../../shared/api/catalog.api';
import { Category } from '../../shared/models/api';
import { toApiError } from '../../shared/utils/api-error';
import { applyServerErrors, errorText } from '../../shared/utils/form-utils';
import { UiService } from '../../shared/utils/ui.service';

@Component({
  selector: 'app-categories-dialog',
  imports: [ReactiveFormsModule, MatDialogTitle, MatDialogContent, MatDialogActions, MatDialogClose, MatFormField, MatLabel, MatError, MatInput, MatButton, MatListModule],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h2 mat-dialog-title>Categories</h2>
    <mat-dialog-content>
      @if (categories().length === 0) {
        <p class="muted">No categories yet.</p>
      } @else {
        <mat-list>
          @for (c of categories(); track c.id) {
            <mat-list-item><span matListItemTitle>{{ c.name }}</span>@if (c.description) { <span matListItemLine>{{ c.description }}</span> }</mat-list-item>
          }
        </mat-list>
      }
      <form [formGroup]="form" (ngSubmit)="add()" class="add" novalidate>
        <mat-form-field appearance="outline" subscriptSizing="dynamic">
          <mat-label>New category</mat-label>
          <input matInput formControlName="name" maxlength="120" />
          <mat-error>{{ errorText(form.controls.name, 'Name') }}</mat-error>
        </mat-form-field>
        <button mat-flat-button type="submit" [disabled]="busy()">Add</button>
      </form>
    </mat-dialog-content>
    <mat-dialog-actions align="end"><button mat-button type="button" mat-dialog-close>Close</button></mat-dialog-actions>
  `,
  styles: `.add { display: flex; gap: 12px; align-items: baseline; margin-top: 16px; min-width: 360px; }`,
})
export class CategoriesDialogComponent {
  private readonly data = inject<{ categories: Category[] }>(MAT_DIALOG_DATA);
  private readonly api = inject(ProductsApi);
  private readonly ui = inject(UiService);

  protected readonly errorText = errorText;
  protected readonly categories = signal<Category[]>(this.data.categories);
  protected readonly busy = signal(false);
  protected readonly form = inject(FormBuilder).nonNullable.group({ name: ['', [Validators.required, Validators.maxLength(120)]] });

  protected add(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    this.busy.set(true);
    this.api.createCategory(this.form.getRawValue().name.trim()).subscribe({
      next: (created) => {
        this.categories.update((list) => [...list, created].sort((a, b) => a.name.localeCompare(b.name)));
        this.form.reset({ name: '' });
        this.busy.set(false);
        this.ui.success('Category added');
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
