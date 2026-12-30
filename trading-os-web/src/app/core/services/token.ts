import { Injectable } from '@angular/core';

@Injectable({
  providedIn: 'root',
})
export class TokenService {
  private readonly TOKEN_KEY = 'jwt';

  saveToken(token: string): void {
    localStorage.setItem(this.TOKEN_KEY, token);
  }

  getToken(): string | null {
    return localStorage.getItem(this.TOKEN_KEY);
  }

  removeToken(): void {
    localStorage.removeItem(this.TOKEN_KEY);
  }

  getUsername(): string | null {
    const username = this.getClaims()?.['username'];
    return typeof username === 'string' ? username : null;
  }

  /** When the session ends, in milliseconds. Null when it is not known. */
  getExpiresAt(): number | null {
    const seconds = this.getClaims()?.['exp'];
    return typeof seconds === 'number' ? seconds * 1000 : null;
  }

  private getClaims(): Record<string, unknown> | null {
    const token = this.getToken();
    if (!token) return null;

    try {
      const payload = token.split('.')[1];
      if (!payload) return null;
      const normalized = payload.replace(/-/g, '+').replace(/_/g, '/');
      return JSON.parse(atob(normalized.padEnd(Math.ceil(normalized.length / 4) * 4, '=')));
    } catch {
      return null;
    }
  }

  /** The service refuses a token after its end, so an ended session asks to sign in at once. */
  isLoggedIn(): boolean {
    const endsAt = this.getExpiresAt();
    return this.getToken() !== null && (endsAt === null || endsAt > Date.now());
  }
}
