export interface CalendarSource {
  name: string;
  status: string;
  readAt: string | null;
  readUntil: string | null;
  coveredCurrencies: string[];
  attribution: string | null;
}

export interface CalendarAnnouncement {
  title: string;
  country: string | null;
  day: string;
  scheduledAt: string | null;
  minutesFromNow: number | null;
  importance: string;
  currencies: string[];
  previousValue: string | null;
  forecastValue: string | null;
  actualValue: string | null;
  unit: string | null;
}

export interface EconomicCalendar {
  calculatedAt: string;
  to: string;
  sources: CalendarSource[];
  markets: { marketId: string; symbol: string; uncoveredCurrencies: string[] }[];
  announcements: CalendarAnnouncement[];
  withoutKnownCurrency: CalendarAnnouncement[];
  unknownMarkets: string[];
}

/** With a problem, the empty list never means that no announcement is due. */
export interface ComingAnnouncements {
  problem: string | null;
  until: string;
  list: CalendarAnnouncement[];
  sources: CalendarSource[];
  uncoveredCurrencies: string[];
}

/** Keeps what is still to come, like the follow-up of a position does in Trading Core. */
export function comingAnnouncements(calendar: EconomicCalendar): ComingAnnouncements {
  const today = calendar.calculatedAt.slice(0, 10);
  return {
    problem: calendar.unknownMarkets.length > 0 ? 'MARKET_NOT_FOUND' : null,
    until: calendar.to,
    list: [...calendar.announcements, ...calendar.withoutKnownCurrency].filter((value) =>
      value.scheduledAt === null
        ? value.day >= today
        : new Date(value.scheduledAt) >= new Date(calendar.calculatedAt),
    ),
    sources: calendar.sources,
    uncoveredCurrencies: [
      ...new Set(calendar.markets.flatMap((market) => market.uncoveredCurrencies)),
    ],
  };
}
