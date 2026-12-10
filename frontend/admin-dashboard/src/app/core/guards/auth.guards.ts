import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { AuthService } from '../auth/auth.service';

/**
 * Route guard'lari YALNIZCA arayuz davranisini duzenler (yetkisiz sayfayi gostermemek); guvenlik sinirini backend cizer:
 * her API istegi sunucuda yeniden yetkilendirilir.
 */
export const authGuard: CanActivateFn = (_route, state) => {
  const auth = inject(AuthService);
  const router = inject(Router);
  return auth.isAuthenticated() ? true : router.createUrlTree(['/login'], { queryParams: { returnUrl: state.url } });
};

export const permissionGuard =
  (...permissions: string[]): CanActivateFn =>
  () => {
    const auth = inject(AuthService);
    const router = inject(Router);
    return auth.canAny(permissions) ? true : router.createUrlTree(['/forbidden']);
  };
