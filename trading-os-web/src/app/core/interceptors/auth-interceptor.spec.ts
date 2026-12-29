// @vitest-environment jsdom
import { TestBed } from '@angular/core/testing';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { Router } from '@angular/router';
import { vi } from 'vitest';

import { authInterceptor } from './auth-interceptor';
import { TokenService } from '../services/token';

describe('authInterceptor', () => {
  let httpClient: HttpClient;
  let httpMock: HttpTestingController;
  let tokenService: {
    getToken: ReturnType<typeof vi.fn>;
    removeToken: ReturnType<typeof vi.fn>;
  };
  let router: { url: string; navigate: ReturnType<typeof vi.fn> };

  beforeEach(() => {
    tokenService = { getToken: vi.fn(), removeToken: vi.fn() };
    router = { url: '/accounts?tab=risk', navigate: vi.fn() };

    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        { provide: TokenService, useValue: tokenService },
        { provide: Router, useValue: router },
      ],
    });

    httpClient = TestBed.inject(HttpClient);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  it('should be created', () => {
    expect(authInterceptor).toBeTruthy();
  });

  it('attaches Bearer token when token is present', () => {
    tokenService.getToken.mockReturnValue('test-jwt-token');

    httpClient.get('/api/v1/test').subscribe();

    const req = httpMock.expectOne('/api/v1/test');
    expect(req.request.headers.get('Authorization')).toBe('Bearer test-jwt-token');
    req.flush({});
  });

  it('does not attach auth header when token is absent', () => {
    tokenService.getToken.mockReturnValue(null);

    httpClient.get('/api/v1/test').subscribe();

    const req = httpMock.expectOne('/api/v1/test');
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush({});
  });

  it('skips auth header for login URL', () => {
    tokenService.getToken.mockReturnValue('test-jwt-token');

    httpClient.post('/api/v1/users/login', {}).subscribe();

    const req = httpMock.expectOne('/api/v1/users/login');
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush({ token: 'new-token' });
  });

  it('skips auth header for register URL', () => {
    tokenService.getToken.mockReturnValue('test-jwt-token');

    httpClient.post('/api/v1/users/register', {}).subscribe();

    const req = httpMock.expectOne('/api/v1/users/register');
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush({});
  });

  it('skips auth header for loopback MCP bridge URL', () => {
    tokenService.getToken.mockReturnValue('test-jwt-token');

    httpClient.get('http://127.0.0.1:17891/v1/challenge').subscribe();

    const req = httpMock.expectOne('http://127.0.0.1:17891/v1/challenge');
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush({ challenge: 'test-challenge' });
  });

  it('navigates to /error?status=401 on 401 response', () => {
    tokenService.getToken.mockReturnValue('test-jwt-token');

    httpClient.get('/api/v1/test').subscribe({
      error: (err: HttpErrorResponse) => expect(err.status).toBe(401),
    });

    const req = httpMock.expectOne('/api/v1/test');
    req.flush('Unauthorized', { status: 401, statusText: 'Unauthorized' });

    expect(router.navigate).toHaveBeenCalledWith(['/error'], {
      queryParams: { status: 401, returnUrl: '/accounts?tab=risk' },
    });
    expect(tokenService.removeToken).toHaveBeenCalledOnce();
  });

  it('keeps the first page to come back to when several requests fail', () => {
    router.url = '/error?status=401&returnUrl=%2Faccounts';
    httpClient.get('/api/v1/test').subscribe({ error: () => undefined });

    httpMock
      .expectOne('/api/v1/test')
      .flush('Unauthorized', { status: 401, statusText: 'Unauthorized' });

    expect(router.navigate).not.toHaveBeenCalled();
  });

  it('navigates to /error?status=403 on 403 response', () => {
    tokenService.getToken.mockReturnValue('test-jwt-token');

    httpClient.get('/api/v1/test').subscribe({
      error: (err: HttpErrorResponse) => expect(err.status).toBe(403),
    });

    const req = httpMock.expectOne('/api/v1/test');
    req.flush('Forbidden', { status: 403, statusText: 'Forbidden' });

    expect(router.navigate).toHaveBeenCalledWith(['/error'], {
      queryParams: { status: 403 },
    });
    expect(tokenService.removeToken).not.toHaveBeenCalled();
  });

  it('keeps the session when a password asked again for one action is wrong', () => {
    tokenService.getToken.mockReturnValue('test-jwt-token');
    httpClient.post('/api/v1/test', {}).subscribe({ error: () => undefined });

    httpMock
      .expectOne('/api/v1/test')
      .flush(
        { code: 'STEP_UP_AUTHENTICATION_FAILED' },
        { status: 401, statusText: 'Unauthorized' },
      );

    expect(tokenService.removeToken).not.toHaveBeenCalled();
    expect(router.navigate).not.toHaveBeenCalled();
  });

  it('stays on the page when an action is refused', () => {
    httpClient.post('/api/v1/test', {}).subscribe({
      error: (err: HttpErrorResponse) => expect(err.status).toBe(403),
    });

    httpMock.expectOne('/api/v1/test').flush({}, { status: 403, statusText: 'Forbidden' });

    expect(router.navigate).not.toHaveBeenCalled();
  });

  it('re-throws 500 error without redirect', () => {
    tokenService.getToken.mockReturnValue('test-jwt-token');

    httpClient.get('/api/v1/test').subscribe({
      error: (err: HttpErrorResponse) => expect(err.status).toBe(500),
    });

    const req = httpMock.expectOne('/api/v1/test');
    req.flush('Server Error', { status: 500, statusText: 'Internal Server Error' });

    expect(router.navigate).not.toHaveBeenCalled();
  });
});
