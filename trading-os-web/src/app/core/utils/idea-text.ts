/** French words for an idea and its result. An unknown code is never shown. */
const ORIGINS: Record<string, string> = {
  TRADER: 'Votre idée',
  CLAUDE: 'Idée de Claude',
  MARKET_INTELLIGENCE: 'Idée de Market Intelligence',
};

const OUTCOMES: Record<string, string> = {
  STOP: 'stop touché',
  FIRST_TARGET: 'premier objectif touché',
  CLOSED_AFTER_TIME: 'fermée à la fin de sa durée',
  ENTRY_NOT_REACHED: 'prix d’entrée jamais atteint',
  NOT_MEASURABLE: 'non mesurable',
};

const REASONS: Record<string, string> = {
  NO_LIVE_PRICE: 'aucun prix en direct au moment de l’idée',
  MISSING_CANDLES: 'des bougies manquent',
  CANDLES_UNAVAILABLE: 'les bougies n’ont pas pu être lues',
};

export function originText(origin: string): string {
  return ORIGINS[origin] ?? 'Origine inconnue';
}

export function tradeDirectionText(direction: string): string {
  if (direction === 'LONG') return 'Achat';
  return direction === 'SHORT' ? 'Vente' : 'Sens inconnu';
}

/** Always with its sign, such as "+1.44 R". */
export function resultInRText(value: number | null): string {
  return value === null ? '—' : `${signedText(value)} R`;
}

/** Two decimals, like the amounts of the broker. */
export function signedText(value: number): string {
  const text = Math.abs(value).toFixed(2);
  if (Number(text) === 0) return text;
  return `${value > 0 ? '+' : '−'}${text}`;
}

export function outcomeText(outcome: string | null, reason: string | null): string {
  if (outcome === null) return 'résultat pas encore connu';
  const text = OUTCOMES[outcome] ?? 'résultat inconnu';
  return reason === null ? text : `${text} : ${REASONS[reason] ?? 'raison inconnue'}`;
}
