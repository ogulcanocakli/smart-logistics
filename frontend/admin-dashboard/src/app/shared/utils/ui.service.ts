import { Injectable, inject } from '@angular/core';
import { MatDialog } from '@angular/material/dialog';
import { MatSnackBar } from '@angular/material/snack-bar';
import { Observable, filter, map } from 'rxjs';
import { ConfirmData, ConfirmDialogComponent } from '../components/confirm-dialog.component';
import { ApiError } from './api-error';

/** Onay diyalogu ve gecici bildirimler (basari/hata). */
@Injectable({ providedIn: 'root' })
export class UiService {
  private readonly dialog = inject(MatDialog);
  private readonly snackBar = inject(MatSnackBar);

  /** Onaylanirsa gerekce metnini ('' olabilir) yayar; iptalde hicbir sey yaymaz. */
  confirm(data: ConfirmData): Observable<string> {
    return this.dialog
      .open<ConfirmDialogComponent, ConfirmData, string>(ConfirmDialogComponent, { data, autoFocus: 'dialog' })
      .afterClosed()
      .pipe(
        filter((result): result is string => result !== undefined),
        map((result) => result),
      );
  }

  success(message: string): void {
    this.snackBar.open(message, 'Dismiss', { duration: 4000, politeness: 'polite' });
  }

  error(error: ApiError): void {
    this.snackBar.open(error.message, 'Dismiss', { duration: 8000, politeness: 'assertive', panelClass: 'snack-error' });
  }
}
