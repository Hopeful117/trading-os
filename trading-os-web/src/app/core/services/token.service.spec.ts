// @vitest-environment jsdom
import { TestBed } from '@angular/core/testing';

import { TokenService } from './token';

describe('TokenService', () => {
  let service: TokenService;

  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({});
    service = TestBed.inject(TokenService);
  });

  afterEach(() => localStorage.clear());

  it('should be created', () => {
    expect(service).toBeTruthy();
  });

  it('saveToken stores token in localStorage', () => {
    service.saveToken('my-jwt-token');
    expect(localStorage.getItem('jwt')).toBe('my-jwt-token');
  });

  it('getToken reads token from localStorage', () => {
    localStorage.setItem('jwt', 'stored-token');
    expect(service.getToken()).toBe('stored-token');
  });

  it('getToken returns null when no token exists', () => {
    expect(service.getToken()).toBeNull();
  });

  it('removeToken clears token from localStorage', () => {
    localStorage.setItem('jwt', 'token-to-remove');
    service.removeToken();
    expect(localStorage.getItem('jwt')).toBeNull();
  });

  it('getUsername reads the username claim from a JWT', () => {
    const payload = btoa(JSON.stringify({ username: 'alice' }))
      .replace(/\+/g, '-')
      .replace(/\//g, '_')
      .replace(/=+$/, '');
    localStorage.setItem('jwt', `header.${payload}.signature`);

    expect(service.getUsername()).toBe('alice');
  });

  it('getExpiresAt reads the end of the session, or null when it is unknown', () => {
    localStorage.setItem('jwt', `header.${btoa(JSON.stringify({ exp: 1798575899 }))}.signature`);
    expect(service.getExpiresAt()).toBe(1798575899000);

    localStorage.setItem('jwt', 'not-a-jwt');
    expect(service.getExpiresAt()).toBeNull();
  });

  it('isLoggedIn returns true when token exists', () => {
    localStorage.setItem('jwt', 'existing-token');
    expect(service.isLoggedIn()).toBe(true);
  });

  it('isLoggedIn returns false once the session has ended', () => {
    const session = (exp: number) => `header.${btoa(JSON.stringify({ exp }))}.signature`;
    const now = Math.floor(Date.now() / 1000);

    localStorage.setItem('jwt', session(now - 1));
    expect(service.isLoggedIn()).toBe(false);

    localStorage.setItem('jwt', session(now + 60));
    expect(service.isLoggedIn()).toBe(true);
  });

  it('isLoggedIn returns false when no token exists', () => {
    expect(service.isLoggedIn()).toBe(false);
  });
});
