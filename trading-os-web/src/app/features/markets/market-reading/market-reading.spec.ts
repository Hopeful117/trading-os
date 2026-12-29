import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { EconomicCalendar } from '../../../core/models/economic-calendar.model';
import { MarketReading, ReadingTimeframe } from '../../../core/models/market-reading.model';
import { MarketReadingPanel } from './market-reading';

const READING_URL = '/api/v1/intelligence/market-readings/m1';
const CALENDAR_URL = '/api/v1/intelligence/economic-calendar?marketIds=m1&days=1';

const hour: ReadingTimeframe = {
  interval: 'ONE_HOUR',
  status: 'AVAILABLE',
  lastCandleClose: '2026-12-29T17:00:00Z',
  direction: 'UP',
  phase: 'PULLBACK',
  atr: { value: 0.0012, ratioToUsual: 1.8, abnormal: true },
  levelsAbove: [level('HIGH', 1.176, 0.001, 0.83), level('HIGH', 1.18, 0.005, 4.17)],
  levelsBelow: [{ ...level('LOW', 1.17, -0.005, -4.17), protectedLevel: true }],
  fartherLevelsNotShown: 3,
};

const reading: MarketReading = {
  marketId: 'm1',
  symbol: 'EUR/USD',
  readAt: '2026-12-29T17:30:00Z',
  referencePrice: {
    price: 1.175,
    source: 'MIDDLE_OF_BID_AND_ASK',
    observedAt: '2026-12-29T17:29:50Z',
    ageSeconds: 10,
  },
  timeframes: [hour],
  dayAndWeek: {
    status: 'AVAILABLE',
    previousDay: { high: 1.177, low: 1.171, highDistance: 0.002, lowDistance: -0.004 },
    previousWeek: null,
    usualDailyRange: 0.006,
    usualRangeUsedPercent: 72,
  },
};

const calendar: EconomicCalendar = {
  calculatedAt: '2026-12-29T17:30:00Z',
  to: '2026-12-30T17:30:00Z',
  sources: [
    {
      name: 'biquote',
      status: 'AVAILABLE',
      readAt: '2026-12-29T17:00:00Z',
      readUntil: '2027-01-05T00:00:00Z',
      coveredCurrencies: ['EUR', 'USD'],
      attribution: 'biquote.io',
    },
  ],
  markets: [{ marketId: 'm1', symbol: 'EUR/USD', uncoveredCurrencies: [] }],
  announcements: [],
  withoutKnownCurrency: [],
  unknownMarkets: [],
};

function level(type: 'HIGH' | 'LOW', price: number, distance: number, distanceInAtr: number) {
  return {
    type,
    price,
    distance,
    distanceInAtr,
    at: '2026-12-28T10:00:00Z',
    protectedLevel: false,
  };
}

function announcement(title: string, scheduledAt: string | null, day = '2026-12-29') {
  return {
    title,
    country: 'US',
    day,
    scheduledAt,
    minutesFromNow: null,
    importance: 'HIGH',
    currencies: ['USD'],
    previousValue: null,
    forecastValue: null,
    actualValue: null,
    unit: null,
  };
}

describe('MarketReadingPanel', () => {
  let fixture: ComponentFixture<MarketReadingPanel>;
  let http: HttpTestingController;

  beforeEach(async () => {
    TestBed.configureTestingModule({
      imports: [MarketReadingPanel],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(MarketReadingPanel);
    fixture.componentRef.setInput('marketId', 'm1');
    fixture.detectChanges();
    await fixture.whenStable();
  });

  afterEach(() => http.verify());

  const text = (testId: string) =>
    fixture.nativeElement
      .querySelector(`[data-testid="${testId}"]`)
      ?.textContent.replace(/\s+/g, ' ')
      .trim() ?? '';

  const button = (): HTMLButtonElement =>
    fixture.nativeElement.querySelector('[data-testid="read-again"]');

  async function answer(value: MarketReading = reading, announcements = calendar) {
    http.expectOne(READING_URL).flush(value);
    http.expectOne(CALENDAR_URL).flush(announcements);
    fixture.detectChanges();
    await fixture.whenStable();
  }

  it('shows the trend, the levels from the top, the day and the week as given', async () => {
    await answer();

    const timeframe = text('reading-timeframe');
    expect(timeframe).toContain('1 heure');
    expect(timeframe).toContain('Tendance à la hausse');
    expect(timeframe).toContain('repli dans la tendance');
    expect(timeframe).toContain('inhabituel (1.8 fois la normale)');
    expect(timeframe).toMatch(/1\.18 .*1\.176 .*Prix ?1\.175.*1\.17 creux · niveau clé/);
    expect(timeframe).toContain('0.005 4.17 ATR');
    expect(timeframe).toContain('non affichés : 3');

    const days = text('day-and-week');
    expect(days).toContain('Jour précédent, plus haut 1.177 0.002 au-dessus');
    expect(days).toContain('Jour précédent, plus bas 1.171 0.004 en dessous');
    expect(days).toContain('Semaine précédente inconnu');
    expect(days).toContain('72 %');
    expect(text('market-reading')).toContain('milieu entre bid et ask, il y a 10 s');
  });

  it('names old, short, missing and unreadable data', async () => {
    const empty = { ...hour, lastCandleClose: null, direction: null, phase: null, atr: null };
    await answer({
      ...reading,
      timeframes: [
        { ...hour, interval: 'FOUR_HOURS', status: 'STALE' },
        { ...hour, status: 'INSUFFICIENT_HISTORY', atr: null },
        { ...empty, interval: 'FIFTEEN_MINUTES', status: 'MISSING' },
        { ...empty, interval: 'THIRTY_MINUTES', status: 'UNAVAILABLE' },
      ],
      dayAndWeek: null,
    });

    const blocks = [
      ...fixture.nativeElement.querySelectorAll('[data-testid="reading-timeframe"]'),
    ].map((block) => block.textContent.replace(/\s+/g, ' '));
    expect(blocks[0]).toContain('Données anciennes');
    expect(blocks[0]).toContain('Dernière bougie');
    expect(blocks[1]).toContain('Historique trop court');
    expect(blocks[1]).toContain('ATR inconnu');
    expect(blocks[2]).toContain('Aucune bougie reçue');
    expect(blocks[2]).not.toContain('Tendance');
    expect(blocks[3]).toContain('n’ont pas pu être lues');
    expect(text('day-and-week')).toContain('n’ont pas pu être lues');
  });

  it('keeps the coming announcements only, with and without a known time', async () => {
    await answer(reading, {
      ...calendar,
      announcements: [
        announcement('Déjà publiée', '2026-12-29T13:30:00Z'),
        announcement('Emploi américain', '2026-12-29T19:00:00Z'),
        announcement('Hier', null, '2026-12-28'),
      ],
      withoutKnownCurrency: [{ ...announcement('Sommet', null), currencies: [] }],
    });

    const announcements = text('coming-announcements');
    expect(announcements).not.toContain('Déjà publiée');
    expect(announcements).not.toContain('Hier');
    expect(announcements).toContain('Emploi américain USD · importance forte');
    expect(announcements).toContain('Sommet devise inconnue');
    expect(announcements).toContain('heure inconnue');
    expect(announcements).toContain('biquote.io');
  });

  it('says that no announcement is known when the calendar is complete', async () => {
    await answer();
    expect(text('coming-announcements')).toContain('Aucune annonce d’importance');
  });

  it.each<[string, Partial<EconomicCalendar>]>([
    ['no source', { sources: [] }],
    ['an old source', { sources: [{ ...calendar.sources[0], status: 'STALE' }] }],
    [
      'a source read until tonight only',
      { sources: [{ ...calendar.sources[0], readUntil: '2026-12-29T22:00:00Z' }] },
    ],
    [
      'a currency without a source',
      { markets: [{ marketId: 'm1', symbol: 'EUR/CHF', uncoveredCurrencies: ['CHF'] }] },
    ],
    ['an unknown market', { markets: [], unknownMarkets: ['m1'] }],
  ])('never says that no announcement is due with %s', async (_name, change) => {
    await answer(reading, { ...calendar, ...change });

    const announcements = text('coming-announcements');
    expect(announcements).not.toContain('Aucune annonce d’importance');
    expect(announcements).toMatch(/incomplet|Aucune source à jour ne couvre CHF|pas reconnu/);
  });

  it('starts nothing on a second click during a reading, then reads again', async () => {
    expect(button().disabled).toBe(true);
    fixture.componentInstance.requests$.next();
    await answer();

    expect(button().disabled).toBe(false);
    button().click();
    fixture.detectChanges();
    expect(button().disabled).toBe(true);
    expect(text('reading-timeframe')).toContain('Tendance à la hausse');
    await answer({ ...reading, timeframes: [{ ...hour, direction: 'DOWN' }] });
    expect(text('reading-timeframe')).toContain('Tendance à la baisse');
  });

  it('keeps the announcements when the reading fails, and shows the reason', async () => {
    http.expectOne(READING_URL).flush(
      {
        code: 'MARKET_READING_UNAVAILABLE',
        detail: 'Les prix passés ne peuvent pas être lus.',
        nextStep: 'RETRY_LATER',
      },
      { status: 503, statusText: 'Service Unavailable' },
    );
    http.expectOne(CALENDAR_URL).flush(calendar);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(text('reading-error')).toBe('Les prix passés ne peuvent pas être lus.');
    expect(text('coming-announcements')).not.toBe('');
    expect(button().disabled).toBe(false);
  });

  it('keeps the reading when the calendar fails', async () => {
    http.expectOne(READING_URL).flush(reading);
    http.expectOne(CALENDAR_URL).error(new ProgressEvent('error'));
    fixture.detectChanges();
    await fixture.whenStable();

    expect(text('calendar-error')).not.toBe('');
    expect(text('coming-announcements')).toBe('');
    expect(text('reading-timeframe')).toContain('Tendance à la hausse');
  });
});
