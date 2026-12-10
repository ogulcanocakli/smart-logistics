import { TokenResponse } from '../../shared/models/api';

/** Test verisi: gecerli bir giris/yenileme yaniti. */
export function tokenResponse(overrides: Partial<TokenResponse> = {}, permissions: string[] = ['product:read']): TokenResponse {
  return {
    tokenType: 'Bearer',
    accessToken: 'access-1',
    expiresIn: 900,
    refreshToken: 'refresh-1',
    refreshTokenExpiresAt: '2030-01-01T00:00:00Z',
    user: { id: 'u-1', email: 'admin@test.local', displayName: 'Admin', roles: ['ADMIN'], permissions },
    ...overrides,
  };
}
