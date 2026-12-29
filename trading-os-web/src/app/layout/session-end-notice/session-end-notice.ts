import { AsyncPipe, DatePipe } from '@angular/common';
import { Component, inject } from '@angular/core';
import { NavigationEnd, Router } from '@angular/router';
import { filter, map, merge, timer } from 'rxjs';

import { AuthService } from '../../core/services/auth.service';
import { TokenService } from '../../core/services/token';

const NOTICE_MS = 30 * 60_000;
const CHECK_MS = 30_000;

/** Warns before the session ends, so that it does not end between a risk check and an order. */
@Component({
  selector: 'app-session-end-notice',
  imports: [AsyncPipe, DatePipe],
  templateUrl: './session-end-notice.html',
  styleUrl: './session-end-notice.scss',
})
export class SessionEndNotice {
  private readonly authService = inject(AuthService);
  private readonly tokenService = inject(TokenService);
  private readonly router = inject(Router);

  /** Null when no session is close to its end. */
  readonly endsAt$ = merge(
    timer(0, CHECK_MS),
    this.router.events.pipe(filter((event) => event instanceof NavigationEnd)),
  ).pipe(
    map(() => {
      const endsAt = this.tokenService.getExpiresAt();
      return endsAt !== null && endsAt - Date.now() <= NOTICE_MS ? endsAt : null;
    }),
  );

  hasEnded(endsAt: number): boolean {
    return endsAt <= Date.now();
  }

  signInAgain(): void {
    const returnUrl = this.router.url;
    this.authService.logout();
    void this.router.navigate(['/login'], { queryParams: { returnUrl } });
  }
}
