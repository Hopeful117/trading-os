/** French words and numbers for the facts of Market Intelligence. An unknown code is never shown. */
const UNKNOWN = 'inconnu';

const INTERVALS: Record<string, string> = {
  ONE_MINUTE: '1 minute',
  FIVE_MINUTES: '5 minutes',
  FIFTEEN_MINUTES: '15 minutes',
  THIRTY_MINUTES: '30 minutes',
  ONE_HOUR: '1 heure',
  FOUR_HOURS: '4 heures',
  ONE_DAY: '1 jour',
  ONE_WEEK: '1 semaine',
};

const PRICE_SOURCES: Record<string, string> = {
  BID: 'prix de vente (bid)',
  ASK: 'prix d’achat (ask)',
  LAST_TRADE: 'dernier échange',
  MIDDLE_OF_BID_AND_ASK: 'milieu entre bid et ask',
  LAST_CLOSED_CANDLE: 'dernière bougie terminée, pas un prix en direct',
};

const STATUSES: Record<string, string> = {
  STALE: 'Données anciennes : le marché est peut-être fermé.',
  INSUFFICIENT_HISTORY: 'Historique trop court : certaines valeurs manquent.',
  MISSING: 'Aucune bougie reçue pour cette durée.',
  UNAVAILABLE: 'Les bougies n’ont pas pu être lues.',
};

const DIRECTIONS: Record<string, string> = {
  UP: 'Tendance à la hausse',
  DOWN: 'Tendance à la baisse',
  NEUTRAL: 'Sans tendance nette',
};

const PROVIDERS: Record<string, string> = { CTRADER: 'cTrader', KRAKEN: 'Kraken' };

export function providerText(provider: string): string {
  return PROVIDERS[provider] ?? provider;
}

export function directionText(direction: string | null): string {
  return DIRECTIONS[direction ?? ''] ?? 'Tendance inconnue';
}

/** For a distance that is positive above the price. */
export function sideText(distance: number): string {
  if (distance === 0) return 'au niveau du prix';
  return `${distanceText(distance)} ${distance > 0 ? 'au-dessus' : 'en dessous'}`;
}

export function intervalText(interval: string): string {
  return INTERVALS[interval] ?? 'Durée inconnue';
}

export function priceSourceText(source: string): string {
  return PRICE_SOURCES[source] ?? 'source inconnue';
}

/** Empty when the data is complete and recent. */
export function statusText(status: string): string {
  return status === 'AVAILABLE' ? '' : (STATUSES[status] ?? 'État des données inconnu.');
}

const NOT_READ: Record<string, string> = {
  TIME_LIMIT: 'le temps de lecture était dépassé, relancez la lecture.',
  UNKNOWN_MARKET: 'ce marché n’est plus connu.',
  CANDLES_UNAVAILABLE: 'ses prix passés n’ont pas pu être lus.',
  OLD_DATA: 'ses prix passés sont trop anciens.',
};

/** Follows the name of a market and a colon. */
export function notReadText(reason: string): string {
  return NOT_READ[reason] ?? 'il n’a pas pu être lu.';
}

/** Like the prices of the rest of the site: a dot, and no grouping. */
export function numberText(value: number | null | undefined): string {
  return value === null || value === undefined
    ? UNKNOWN
    : value.toLocaleString('en-US', { useGrouping: false, maximumFractionDigits: 8 });
}

export function distanceText(value: number | null | undefined): string {
  return numberText(value === null || value === undefined ? value : Math.abs(value));
}

export function atrText(value: number | null | undefined): string {
  return value === null || value === undefined ? 'ATR inconnu' : `${distanceText(value)} ATR`;
}

export function ageText(seconds: number): string {
  if (seconds < 60) return `il y a ${seconds} s`;
  if (seconds < 3600) return `il y a ${Math.floor(seconds / 60)} min`;
  if (seconds < 86400) return `il y a ${Math.floor(seconds / 3600)} h`;
  return `il y a ${Math.floor(seconds / 86400)} j`;
}

export function dateTimeText(value: string | null): string {
  return value === null
    ? UNKNOWN
    : new Date(value).toLocaleString('fr-FR', {
        weekday: 'short',
        day: 'numeric',
        month: 'short',
        hour: '2-digit',
        minute: '2-digit',
      });
}

/** A day without a time, so without a time zone. */
export function dayText(value: string): string {
  return new Date(`${value}T00:00:00Z`).toLocaleDateString('fr-FR', {
    weekday: 'short',
    day: 'numeric',
    month: 'short',
    timeZone: 'UTC',
  });
}
