import { ChangeDetectionStrategy, Component } from '@angular/core';
import { MatButton } from '@angular/material/button';
import { MatIcon } from '@angular/material/icon';
import { RouterLink } from '@angular/router';

@Component({
  selector: 'app-forbidden',
  imports: [MatIcon, MatButton, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<section class="box" role="alert"><mat-icon aria-hidden="true">lock</mat-icon>
    <h1>Access denied</h1><p>You do not have permission to view this page.</p>
    <a mat-flat-button routerLink="/dashboard">Back to dashboard</a></section>`,
  styles: `.box { display: grid; justify-items: center; gap: 8px; padding: 64px 16px; text-align: center; } mat-icon { font-size: 48px; width: 48px; height: 48px; }`,
})
export class ForbiddenComponent {}

@Component({
  selector: 'app-not-found',
  imports: [MatIcon, MatButton, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<section class="box"><mat-icon aria-hidden="true">search_off</mat-icon>
    <h1>Page not found</h1><p>The page you are looking for does not exist.</p>
    <a mat-flat-button routerLink="/dashboard">Back to dashboard</a></section>`,
  styles: `.box { display: grid; justify-items: center; gap: 8px; padding: 64px 16px; text-align: center; } mat-icon { font-size: 48px; width: 48px; height: 48px; }`,
})
export class NotFoundComponent {}
