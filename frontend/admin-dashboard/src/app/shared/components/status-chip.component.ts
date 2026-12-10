import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { MatIcon } from '@angular/material/icon';
import { humanize, statusStyle } from '../utils/labels';

/** Durum rozeti: renk + ikon + METIN (renk tek basina anlam tasimaz). */
@Component({
  selector: 'app-status-chip',
  imports: [MatIcon],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<span class="chip" [class]="'tone-' + style().tone"
    ><mat-icon aria-hidden="true">{{ style().icon }}</mat-icon
    >{{ label() }}</span
  >`,
  styles: `
    .chip { display: inline-flex; align-items: center; gap: 4px; padding: 2px 10px 2px 6px; border-radius: 999px;
      font: var(--mat-sys-label-medium); white-space: nowrap; border: 1px solid transparent; }
    .chip mat-icon { font-size: 16px; width: 16px; height: 16px; }
    .tone-neutral { background: var(--mat-sys-surface-container-high); color: var(--mat-sys-on-surface); }
    .tone-info { background: var(--mat-sys-primary-container); color: var(--mat-sys-on-primary-container); }
    .tone-success { background: #d7f0dc; color: #0b3d1a; }
    .tone-warn { background: #ffe9b8; color: #4a3200; }
    .tone-danger { background: var(--mat-sys-error-container); color: var(--mat-sys-on-error-container); }
    @media (prefers-color-scheme: dark) {
      .tone-success { background: #1f4d2c; color: #d7f0dc; }
      .tone-warn { background: #5a4100; color: #ffe9b8; }
    }
  `,
})
export class StatusChipComponent {
  readonly status = input.required<string>();
  protected readonly style = computed(() => statusStyle(this.status()));
  protected readonly label = computed(() => humanize(this.status()));
}
