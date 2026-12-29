import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Observable, of, Subject, throwError } from 'rxjs';

import {
  FollowedPosition,
  FollowedProtection,
  PositionFollowUp,
} from '../../../core/models/position-follow-up.model';
import { PositionService } from '../../../core/services/position.service';
import { PositionFollowUpPanel } from './position-follow-up';

const level = (type: 'HIGH' | 'LOW', price: number, distance: number, distanceInAtr: number) => ({
  type,
  price,
  distance,
  distanceInAtr,
  at: '2026-12-28T10:00:00Z',
  protectedLevel: false,
});

const buy: FollowedPosition = {
  positionId: '900',
  symbol: 'EUR/USD',
  direction: 'LONG',
  reason: null,
  closePrice: { price: 1.175, source: 'BID', observedAt: '2026-12-29T17:29:50Z', ageSeconds: 10 },
  moveSinceEntry: 0.002,
  stopLoss: { status: 'SET', price: 1.17, distance: 0.005, atOrBeyondEntry: false },
  target: { status: 'SET', price: 1.185, distance: 0.01, atOrBeyondEntry: true },
  remainingRewardRisk: 2,
  timeframes: [
    {
      interval: 'ONE_HOUR',
      status: 'AVAILABLE',
      trend: 'WITH_POSITION',
      atr: 0.002,
      moveSinceEntryInAtr: 1,
      stopDistanceInAtr: 2.5,
      targetDistanceInAtr: 5,
      levelsBeforeStop: [level('LOW', 1.172, 0.003, 1.5)],
      levelsBeforeTarget: [],
    },
  ],
  dayAndWeek: {
    status: 'AVAILABLE',
    beforeStop: [],
    beforeTarget: [{ type: 'PREVIOUS_DAY_HIGH', price: 1.18, distance: 0.005 }],
  },
};

const followUp = (position: FollowedPosition): PositionFollowUp => ({
  positionsObservedAt: '2026-12-29T17:20:00Z',
  positions: [position],
  announcements: {
    problem: 'ECONOMIC_CALENDAR_UNAVAILABLE',
    until: '2026-12-30T17:30:00Z',
    list: [],
    sources: [],
    uncoveredCurrencies: [],
  },
});

const without = (status: FollowedProtection['status']): FollowedProtection => ({
  status,
  price: status === 'PASSED' ? 1.17 : null,
  distance: null,
  atOrBeyondEntry: null,
});

describe('PositionFollowUpPanel', () => {
  let fixture: ComponentFixture<PositionFollowUpPanel>;
  const getPositionFollowUp =
    vi.fn<(accountId: string, positionId: string) => Observable<PositionFollowUp>>();

  async function show(answer: Observable<PositionFollowUp>) {
    getPositionFollowUp.mockReset().mockReturnValue(answer);
    TestBed.configureTestingModule({
      imports: [PositionFollowUpPanel],
      providers: [{ provide: PositionService, useValue: { getPositionFollowUp } }],
    });
    fixture = TestBed.createComponent(PositionFollowUpPanel);
    fixture.componentRef.setInput('accountId', 'a1');
    fixture.componentRef.setInput('positionId', '900');
    fixture.detectChanges();
    await fixture.whenStable();
  }

  const texts = (testId: string): string[] =>
    [...fixture.nativeElement.querySelectorAll(`[data-testid="${testId}"]`)].map((element) =>
      element.innerHTML
        .replace(/<[^>]*>/g, ' ')
        .replace(/\s+/g, ' ')
        .trim(),
    );

  it('shows the distances, the ratio and the levels on the way of a buy', async () => {
    await show(of(followUp(buy)));

    expect(getPositionFollowUp).toHaveBeenCalledExactlyOnceWith('a1', '900');
    expect(texts('stop')[0]).toContain('1.17 À 0.005 du prix');
    expect(texts('stop')[0]).not.toContain('Au prix d’entrée ou mieux');
    expect(texts('target')[0]).toContain('1.185 À 0.01 du prix');
    expect(texts('ratio')[0]).toContain('2 Sans commission');
    const timeframe = texts('follow-up-timeframe')[0];
    expect(timeframe).toContain('Tendance dans le sens de la position');
    expect(timeframe).toContain('Stop à 2.5 ATR');
    expect(timeframe).toContain('Objectif à 5 ATR');
    const [stop, target] = texts('way');
    expect(stop).toContain('vers le stop 1.172 creux en 1 heure');
    expect(stop).toContain('0.003 1.5 ATR');
    expect(target).toContain('1.18 plus haut du jour précédent');
    expect(target).toContain('Aucun niveau connu en 1 heure');
    expect(texts('position-follow-up')[0]).toContain('0.002 en gain');
    expect(texts('coming-announcements')[0]).toContain('ne peut pas être lu');
    expect(texts('coming-announcements')[0]).not.toContain('Aucune annonce');
  });

  it('puts the nearest obstacle first, and names a timeframe without candles', async () => {
    const [hour] = buy.timeframes;
    await show(
      of(
        followUp({
          ...buy,
          timeframes: [
            { ...hour, levelsBeforeTarget: [level('HIGH', 1.183, 0.008, 4)] },
            {
              ...hour,
              interval: 'FIFTEEN_MINUTES',
              levelsBeforeTarget: [level('HIGH', 1.176, 0.001, 0.5)],
            },
            { ...hour, interval: 'FOUR_HOURS', status: 'UNAVAILABLE', levelsBeforeStop: [] },
          ],
        }),
      ),
    );

    const [stop, target] = texts('way');
    expect(target).toMatch(/1\.176 .*15 minutes .*1\.18 .*jour précédent .*1\.183 .*1 heure/);
    expect(stop).toContain('Niveaux non lus en 4 heures');
    expect(stop).not.toContain('Aucun niveau');
  });

  it('shows a sell in loss against the trend, with a protected stop', async () => {
    await show(
      of(
        followUp({
          ...buy,
          direction: 'SHORT',
          closePrice: { ...buy.closePrice!, source: 'ASK' },
          moveSinceEntry: -0.002,
          stopLoss: { ...buy.stopLoss, atOrBeyondEntry: true },
          timeframes: [{ ...buy.timeframes[0], trend: 'AGAINST_POSITION' }],
        }),
      ),
    );

    expect(texts('position-follow-up')[0]).toContain('prix d’achat (ask)');
    expect(texts('position-follow-up')[0]).toContain('0.002 en perte');
    expect(texts('stop')[0]).toContain('Au prix d’entrée ou mieux, sans les frais');
    expect(texts('follow-up-timeframe')[0]).toContain('Tendance contre la position');
  });

  it('has a different message for a missing, an unknown and a passed stop', async () => {
    const messages: string[] = [];
    for (const status of ['MISSING', 'UNKNOWN', 'PASSED'] as const) {
      TestBed.resetTestingModule();
      await show(of(followUp({ ...buy, stopLoss: without(status), remainingRewardRisk: null })));
      messages.push(texts('stop')[0]);
      expect(texts('way')).toHaveLength(1);
      expect(texts('ratio')[0]).toContain('inconnu');
      expect(texts('follow-up-timeframe')[0]).not.toContain('Stop à');
    }

    expect(messages[0]).toContain('n’a pas de stop loss');
    expect(messages[1]).toContain('ne dit pas s’il y a un stop loss');
    expect(messages[2]).toContain('peut-être déjà fermée');
  });

  it('gives the reason of a market that was not read, without an internal code', async () => {
    await show(
      of(
        followUp({
          ...buy,
          reason: 'CANDLES_UNAVAILABLE',
          closePrice: null,
          moveSinceEntry: null,
          stopLoss: { ...buy.stopLoss, distance: null },
          target: { ...buy.target, distance: null },
          remainingRewardRisk: null,
          timeframes: [],
          dayAndWeek: null,
        }),
      ),
    );

    const page = texts('position-follow-up')[0];
    expect(page).toContain('n’a pas pu être lu');
    expect(page).not.toContain('CANDLES_UNAVAILABLE');
    expect(texts('stop')[0]).toBe('Stop loss 1.17');
  });

  it('shows a failure, then reads again with the button', async () => {
    await show(throwError(() => new Error('offline')));
    expect(texts('follow-up-error')[0]).toBe('Le suivi de la position a échoué.');

    const running = new Subject<PositionFollowUp>();
    getPositionFollowUp.mockReturnValue(running);
    const button = fixture.nativeElement.querySelector('[data-testid="read-again"]');
    button.click();
    fixture.componentInstance.requests$.next();
    fixture.detectChanges();
    expect(button.disabled).toBe(true);
    expect(getPositionFollowUp).toHaveBeenCalledTimes(2);

    running.next(followUp(buy));
    running.complete();
    fixture.detectChanges();
    expect(texts('follow-up-error')).toEqual([]);
    expect(texts('stop')).toHaveLength(1);
  });
});
