import {
  MarketThesisEvidence,
  MarketThesisResponse,
} from '../../../core/models/market-thesis.model';

export interface ThesisReadinessView {
  ready: boolean;
  /** Information the analysis needs and does not have. Nothing is known about the market. */
  missingInformation: string[];
  /** Information that was read and that does not support a plan. */
  marketNotConfirmed: string[];
  /** Known limits that do not block, but that the trader has to check. */
  limits: string[];
}

const MISSING_INFORMATION: Record<string, string> = {
  MARKET_SNAPSHOT_UNAVAILABLE: 'Le prix actuel n’a pas pu être lu.',
  SPREAD_STALE: 'Le prix lu est trop ancien.',
  SPREAD_UNAVAILABLE: 'Le prix d’achat ou de vente manque.',
  SPREAD_CUTOFF_INCOMPATIBLE: 'L’heure du prix ne permet pas de l’utiliser.',
  SPREAD_POLICY_UNAVAILABLE: 'Aucune limite d’écart achat-vente n’est définie pour ce marché.',
  LIQUIDITY_UNAVAILABLE: 'Le carnet d’ordres n’est pas disponible.',
  LIQUIDITY_STALE: 'Le carnet d’ordres lu est trop ancien.',
  LIQUIDITY_THRESHOLD_POLICY_UNAVAILABLE: 'Aucun seuil de liquidité n’est défini pour ce marché.',
  RANGE_CONTEXT_UNAVAILABLE: 'Les bougies n’ont pas pu être lues.',
  RANGE_CONTEXT_STALE: 'Les bougies lues sont trop anciennes.',
  RANGE_CONTEXT_UNKNOWN: 'L’état des bougies est inconnu.',
  RANGE_CONTEXT_INVALID: 'Les bougies lues ne sont pas utilisables.',
  NEWS_CONTEXT_UNAVAILABLE: 'Le calendrier économique n’a pas pu être lu.',
  NEWS_CONTEXT_STALE: 'Le calendrier économique lu est trop ancien.',
  NEWS_CALENDAR_NOT_COVERED:
    'Le calendrier économique ne couvre aucune des deux devises de ce marché.',
  NEWS_EVENT_PROVENANCE_UNKNOWN: 'Une annonce proche n’a pas de date de lecture fiable.',
  TREND_CONTEXT_UNAVAILABLE: 'L’analyse de tendance n’est pas disponible.',
  MOMENTUM_UNAVAILABLE: 'L’analyse de l’élan du marché n’est pas disponible.',
  MOMENTUM_STALE: 'L’analyse de l’élan du marché est trop ancienne.',
  TRADEABILITY_UNAVAILABLE: 'L’analyse des conditions pour trader n’est pas disponible.',
  TRADEABILITY_STALE: 'L’analyse des conditions pour trader est trop ancienne.',
  OBJECTIVE: 'Aucun objectif de prix n’a pu être identifié.',
  REFERENCE_PRICE: 'Le prix de référence manque.',
};

const MARKET_CONDITIONS: Record<string, string> = {
  BLOCKING_EVENT_RISK: 'Une annonce économique importante est proche.',
  MEDIUM_EVENT_CONTEXT: 'Une annonce économique d’importance moyenne est proche.',
  MOMENTUM_NEUTRAL: 'L’élan du marché ne donne pas de direction.',
};

const CALENDAR_LIMIT = 'NEWS_CALENDAR_COVERAGE_PARTIAL';

export function describeThesisReadiness(thesis: MarketThesisResponse): ThesisReadinessView {
  const missing = thesis.missingEvidence ?? [];
  const ready = thesis.state === 'CANDIDATE';
  const limits = missing
    .filter((evidence) => evidence.reference === CALENDAR_LIMIT)
    .map(calendarLimit);

  if (ready) {
    return { ready, missingInformation: [], marketNotConfirmed: [], limits: unique(limits) };
  }

  const required = missing.filter((evidence) => evidence.required);
  const missingInformation = required
    .filter((evidence) => !(evidence.reference in MARKET_CONDITIONS))
    .map(describeMissing);
  const marketNotConfirmed = [
    ...(thesis.scenario?.direction === 'NONE'
      ? ['Le marché ne montre pas de direction claire.']
      : []),
    ...required
      .filter((evidence) => evidence.reference in MARKET_CONDITIONS)
      .map((evidence) => MARKET_CONDITIONS[evidence.reference]),
    ...(thesis.contradictingEvidence ?? []).filter(blocks).map(describeContradiction),
  ];

  return {
    ready,
    missingInformation: unique(missingInformation),
    marketNotConfirmed: unique(marketNotConfirmed),
    limits: unique(limits),
  };
}

/** Same rule as the server: a weakening fact blocks only for momentum and news. */
function blocks(evidence: MarketThesisEvidence): boolean {
  return (
    evidence.severity === 'BLOCKING' ||
    (evidence.severity === 'WEAKENING' &&
      (evidence.source === 'MOMENTUM' || evidence.source === 'NEWS_SERVICE'))
  );
}

function describeMissing(evidence: MarketThesisEvidence): string {
  const known = MISSING_INFORMATION[evidence.reference];
  if (known) {
    return known;
  }
  if (evidence.source === 'TREND_CONTEXT') {
    return evidence.availability === 'STALE'
      ? 'Une partie des bougies de l’analyse de tendance est trop ancienne.'
      : 'Il manque des bougies pour l’analyse de tendance.';
  }
  return `Une information nécessaire manque (${evidence.reference}).`;
}

function describeContradiction(evidence: MarketThesisEvidence): string {
  const known = MARKET_CONDITIONS[evidence.reference];
  if (known) {
    return known;
  }
  if (evidence.source === 'MOMENTUM') {
    return evidence.severity === 'BLOCKING'
      ? 'L’élan du marché va contre la tendance.'
      : 'L’élan du marché ralentit.';
  }
  if (evidence.source === 'TREND_CONTEXT') {
    return 'La structure du marché contredit le scénario.';
  }
  return `Une condition de marché s’oppose au scénario (${evidence.reference}).`;
}

function calendarLimit(evidence: MarketThesisEvidence): string {
  const currency = /does not cover ([A-Z]{3})\b/.exec(evidence.explanation ?? '')?.[1];
  const example = currency === 'EUR' ? ' (BCE par exemple)' : '';
  return currency
    ? `Le calendrier ne couvre que les annonces américaines. Les annonces en ${currency}${example} sont à vérifier par vous avant de trader.`
    : 'Le calendrier ne couvre que les annonces américaines. Les annonces de l’autre devise sont à vérifier par vous avant de trader.';
}

function unique(values: string[]): string[] {
  return [...new Set(values)];
}
