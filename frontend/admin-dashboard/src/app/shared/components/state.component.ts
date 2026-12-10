import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { MatButton } from '@angular/material/button';
import { MatIcon } from '@angular/material/icon';
import { MatProgressBar } from '@angular/material/progress-bar';
import { ApiError } from '../utils/api-error';

/**
 * Yukleme / hata / bos durum sarmalayicisi. Icerik (ng-content) yalnizca yukleme bittiginde, hata yokken ve bos degilken gosterilir.
 * Durum degisiklikleri ekran okuyuculara (aria-live) bildirilir.
 */
@Component({
  selector: 'app-state',
  imports: [MatProgressBar, MatButton, MatIcon],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div aria-live="polite">
      @if (loading()) {
        <mat-progress-bar mode="indeterminate" aria-label="Loading" />
      } @else if (error(); as err) {
        <div class="panel error" role="alert">
          <mat-icon aria-hidden="true">error</mat-icon>
          <div>
            <strong>{{ err.title }}</strong>
            <p>{{ err.message }}</p>
          </div>
          <button mat-stroked-button type="button" (click)="retry.emit()">Try again</button>
        </div>
      } @else if (empty()) {
        <div class="panel empty">
          <mat-icon aria-hidden="true">inbox</mat-icon>
          <p>{{ emptyText() }}</p>
          <ng-content select="[empty-action]" />
        </div>
      }
    </div>
    @if (!loading() && !error() && !empty()) {
      <ng-content />
    }
  `,
  styles: `
    .panel { display: flex; align-items: center; gap: 12px; padding: 20px; border-radius: 12px; }
    .error { background: var(--mat-sys-error-container); color: var(--mat-sys-on-error-container); }
    .error p, .empty p { margin: 2px 0 0; }
    .empty { flex-direction: column; justify-content: center; color: var(--mat-sys-on-surface-variant);
      border: 1px dashed var(--mat-sys-outline-variant); padding: 40px 20px; }
    .empty mat-icon { font-size: 40px; width: 40px; height: 40px; }
  `,
})
export class StateComponent {
  readonly loading = input(false);
  readonly error = input<ApiError | null>(null);
  readonly empty = input(false);
  readonly emptyText = input('Nothing to show yet.');
  readonly retry = output<void>();
}
