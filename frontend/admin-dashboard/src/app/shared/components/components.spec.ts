import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { ApiError } from '../utils/api-error';
import { StateComponent } from './state.component';
import { StatusChipComponent } from './status-chip.component';

@Component({
  imports: [StateComponent],
  template: `<app-state [loading]="loading" [error]="error" [empty]="empty" emptyText="Nothing here" (retry)="retries = retries + 1"><p id="content">Loaded</p></app-state>`,
})
class HostComponent {
  loading = false;
  error: ApiError | null = null;
  empty = false;
  retries = 0;
}

describe('app-state', () => {
  const setup = (patch: Partial<HostComponent>) => {
    const fixture = TestBed.createComponent(HostComponent);
    Object.assign(fixture.componentInstance, patch);
    fixture.detectChanges();
    return fixture;
  };
  const err: ApiError = { status: 503, title: 'Unavailable', message: 'Try again later', fieldErrors: {}, violations: [] };

  it('shows the content once loaded', () => {
    expect(setup({}).nativeElement.querySelector('#content')).toBeTruthy();
  });

  it('shows a progress bar and hides content while loading', () => {
    const el = setup({ loading: true }).nativeElement as HTMLElement;
    expect(el.querySelector('mat-progress-bar')).toBeTruthy();
    expect(el.querySelector('#content')).toBeNull();
  });

  it('shows an accessible error with a retry action', () => {
    const fixture = setup({ error: err });
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('[role=alert]')?.textContent).toContain('Try again later');
    el.querySelector<HTMLButtonElement>('button')!.click();
    expect(fixture.componentInstance.retries).toBe(1);
    expect(el.querySelector('#content')).toBeNull();
  });

  it('shows the empty message instead of the content', () => {
    const el = setup({ empty: true }).nativeElement as HTMLElement;
    expect(el.textContent).toContain('Nothing here');
    expect(el.querySelector('#content')).toBeNull();
  });
});

describe('app-status-chip', () => {
  it('shows a text label and an icon (never colour alone)', () => {
    const fixture = TestBed.createComponent(StatusChipComponent);
    fixture.componentRef.setInput('status', 'READY_FOR_SHIPMENT');
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Ready for shipment');
    expect(el.querySelector('mat-icon')?.getAttribute('aria-hidden')).toBe('true');
  });

  it.each([
    ['DELIVERED', 'tone-success'],
    ['FAILED', 'tone-danger'],
    ['CANCELLATION_PENDING', 'tone-warn'],
    ['SHIPPED', 'tone-info'],
  ])('styles %s as %s', (status, tone) => {
    const fixture = TestBed.createComponent(StatusChipComponent);
    fixture.componentRef.setInput('status', status);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.chip').classList).toContain(tone);
  });
});
