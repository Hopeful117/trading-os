import { HttpInterceptorFn } from '@angular/common/http';
import { TokenService } from '../services/token';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, throwError } from 'rxjs';
import { environment } from '../../../environments/environment';
import { WRONG_PASSWORD_CODE } from '../utils/service-refusal';

export const authInterceptor: HttpInterceptorFn = (req, next) => {
  const tokenService = inject(TokenService);
  const router = inject(Router);

  if (
    req.url.includes('/login') ||
    req.url.includes('/register') ||
    req.url.startsWith(environment.mcpBridgeUrl)
  ) {
    return next(req);
  }

  const token = tokenService.getToken();

  let request = req;

  if (token) {
    request = req.clone({
      setHeaders: {
        Authorization: `Bearer ${token}`,
      },
    });
  }

  return next(request).pipe(
    catchError((error) => {
      // A wrong password asked again for one action does not end the session.
      const sessionEnded = error.status === 401 && error.error?.code !== WRONG_PASSWORD_CODE;
      // A refused action stays on its page, which gives the reason.
      const pageForbidden = error.status === 403 && req.method === 'GET';

      if (sessionEnded || pageForbidden) {
        if (sessionEnded) {
          tokenService.removeToken();
        }
        // Several requests can fail together: the first one keeps the page to come back to.
        const returnUrl = sessionEnded && !router.url.startsWith('/error') ? router.url : null;
        if (sessionEnded && !returnUrl) return throwError(() => error);
        router.navigate(['/error'], {
          queryParams: {
            status: error.status,
            ...(returnUrl ? { returnUrl } : {}),
          },
        });
      }

      return throwError(() => error);
    }),
  );
};
