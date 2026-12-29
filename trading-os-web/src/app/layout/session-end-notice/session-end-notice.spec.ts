import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { EMPTY } from 'rxjs';

import { AuthService } from '../../core/services/auth.service';
import { TokenService } from '../../core/services/token';
import { SessionEndNotice } from './session-end-notice';

describe('SessionEndNotice', () => {
  const page = '/trade-planning/plans/tp-1/versions/2?marketId=m-1';
  const logout = vi.fn();
  const navigate = vi.fn(() => Promise.resolve(true));

  function open(minutesLeft: number | null): HTMLElement {
    TestBed.configureTestingModule({
      imports: [SessionEndNotice],
      providers: [
        { provide: AuthService, useValue: { logout } },
        {
          provide: TokenService,
          useValue: {
            getExpiresAt: () => (minutesLeft === null ? null : Date.now() + minutesLeft * 60_000),
          },
        },
        { provide: Router, useValue: { url: page, events: EMPTY, navigate } },
      ],
    });
    const fixture = TestBed.createComponent(SessionEndNotice);
    fixture.detectChanges();
    vi.advanceTimersByTime(0);
    fixture.detectChanges();
    return fixture.nativeElement;
  }

  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  it.each([null, 31])('says nothing when the end is unknown or far away (%s)', (minutes) => {
    expect(open(minutes).textContent!.trim()).toBe('');
  });

  it('gives the end time in the last thirty minutes', () => {
    expect(open(29).textContent).toContain('Votre session se termine à');
  });

  it('says when the session has ended', () => {
    expect(open(-1).textContent).toContain('Votre session est terminée');
  });

  it('comes back to the open page after signing in again', () => {
    open(5).querySelector('button')!.click();

    expect(logout).toHaveBeenCalledOnce();
    expect(navigate).toHaveBeenCalledWith(['/login'], { queryParams: { returnUrl: page } });
  });
});
