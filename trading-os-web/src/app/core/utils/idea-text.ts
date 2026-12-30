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

const RULES: Record<string, string> = {
  BREAKOUT_AFTER_A_QUIET_DAY_V1: 'Sortie d’une journée calme',
};

export function ruleText(name: string): string {
  return RULES[name] ?? 'Règle de Market Intelligence';
}

const NO_IDEA: Record<string, string> = {
  NO_SIGNAL: 'La dernière bougie n’a pas donné de signal.',
  IDEA_STILL_OPEN: 'Une idée était encore en cours au dernier passage.',
  DAILY_PAUSE: 'Pause quotidienne du marché.',
  WEEK_ENDS_SOON: 'Le week-end est trop proche.',
  OLD_CANDLES: 'Les derniers prix reçus sont trop anciens.',
  MISSING_CANDLES: 'Des bougies manquent.',
  NOT_ENOUGH_CANDLES: 'L’historique est encore trop court.',
  NO_LIVE_PRICE: 'Aucun prix en direct au moment du signal.',
  UNKNOWN_MARKET: 'Ce marché n’est pas connu de Trading OS.',
  UNAVAILABLE: 'Les prix n’ont pas pu être lus.',
  NOT_LOOKED_YET: 'Pas encore regardé depuis le démarrage du service.',
  NOT_WATCHED: 'Ce marché n’est pas dans vos marchés suivis.',
  IDEA: 'Une idée a été donnée au dernier passage.',
};

/** Why there is no open idea on a market. */
export function noIdeaText(answer: string): string {
  return NO_IDEA[answer] ?? 'Raison inconnue.';
}

/** Such as "8 fois sur 10". */
export function timesText(outOf100: number): string {
  return outOf100 % 10 === 0 ? `${outOf100 / 10} fois sur 10` : `${outOf100} fois sur 100`;
}

/** What was around the idea when it was given. A part that was not read is said to be absent. */
export function contextTexts(context: Record<string, number>): string[] {
  return [announcementsText(context), trendText(context), chancesText(context)];
}

function announcementsText(context: Record<string, number>): string {
  const count = context['highImportanceAnnouncements'];
  if (count === undefined) return 'Annonces : non lues.';
  const first = context['minutesToFirstAnnouncement'];
  const when =
    first === undefined ? '' : `, la première ${Math.round(first / 6) / 10} h après l’idée`;
  const partial =
    context['currenciesNotCovered'] === 0 ? '' : ' Le calendrier ne couvre pas tout le marché.';
  return count === 0
    ? `Aucune annonce importante connue avant la fin.${partial}`
    : `Annonces importantes avant la fin : ${count}${when}.${partial}`;
}

function trendText(context: Record<string, number>): string {
  const part = (value: number | undefined) => {
    if (value === undefined) return 'non lue';
    if (value === 0) return 'sans tendance nette';
    return value > 0 ? 'dans le sens de l’idée' : 'contre l’idée';
  };
  return `Tendance sur 4 heures : ${part(context['trendFourHours'])}. Sur 1 heure : ${part(context['trendOneHour'])}.`;
}

function chancesText(context: Record<string, number>): string {
  const stop = context['stopTouchedInFourHoursOutOf100'];
  const target = context['targetTouchedInFourHoursOutOf100'];
  if (stop === undefined || target === undefined) return 'Chances de toucher les prix : non lues.';
  const record = context['chancesTrackRecord'];
  let proof = 'fiabilité inconnue';
  if (record === 1) proof = 'mieux que l’habitude sur ce marché';
  if (record === 0) proof = 'pas encore vérifié';
  if (record === -1) proof = 'pas mieux que l’habitude';
  return `En quatre heures environ, stop touché ${stop} fois sur 100 et objectif ${target} fois sur 100 (${proof}).`;
}
