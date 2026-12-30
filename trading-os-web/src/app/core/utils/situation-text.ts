import { MarketSituation } from '../models/market-comparison.model';
import { dateTimeText, directionText, intervalText, numberText } from './reading-text';

type Level = NonNullable<MarketSituation['level']>;

/** The watch keeps a situation without the distance to the price. */
export interface SituationFacts extends Pick<MarketSituation, 'type' | 'intervals' | 'direction'> {
  level: (Pick<Level, 'price' | 'type' | 'at'> & Partial<Pick<Level, 'distance'>>) | null;
}

/** One sentence for one situation, on every page. */
export function situationText({ type, intervals, direction, level }: SituationFacts): string {
  const durations = intervals.map(intervalText).join(' et ');
  const pivot = level?.type === 'LOW' ? 'creux' : 'sommet';
  const price = numberText(level?.price);
  switch (type) {
    case 'PULLBACK_IN_TREND':
      return `Repli dans une tendance. ${directionText(direction)} en ${durations}`;
    case 'ALIGNED_TREND':
      return `${directionText(direction)} en ${durations}`;
    case 'NEAR_LEVEL':
      return `Prix près d’un ${pivot} à ${price}, en ${durations}`;
    case 'NEAR_DAY_OR_WEEK_LEVEL': {
      const extreme = level?.type === 'LOW' ? 'plus bas' : 'plus haut';
      const period = intervals.includes('ONE_DAY')
        ? 'du jour précédent'
        : 'de la semaine précédente';
      return `Prix près du ${extreme} ${period}, à ${price}`;
    }
    case 'STRUCTURE_BREAK':
      return (
        `Cassure ${direction === 'DOWN' ? 'vers le bas d’un creux' : 'vers le haut d’un sommet'} ` +
        `à ${price}, en ${durations}, ${dateTimeText(level?.at ?? null)}` +
        (isBack(direction, level)
          ? '. Le prix est repassé de l’autre côté, mais aucune bougie ne s’y est encore terminée'
          : '')
      );
    default:
      return `Situation inconnue de cette page, en ${durations}`;
  }
}

/** A break is over when a candle closes on the other side. The current price can be there before. */
function isBack(direction: string | null, level: SituationFacts['level']): boolean {
  if (!level?.distance) return false;
  return direction === 'DOWN' ? level.distance < 0 : level.distance > 0;
}
