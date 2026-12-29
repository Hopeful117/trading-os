import { Component, input } from '@angular/core';
import { RouterLink } from '@angular/router';

import {
  MarketComparison,
  MarketSituation,
  MarketWarning,
} from '../../core/models/market-comparison.model';
import {
  ageText,
  atrText,
  dateTimeText,
  directionText,
  intervalText,
  notReadText,
  numberText,
  priceSourceText,
  sideText,
} from '../../core/utils/reading-text';

/** The markets with a situation first, in the order of the choice, as in Claude. */
@Component({
  selector: 'app-market-situations',
  imports: [RouterLink],
  templateUrl: './market-situations.html',
  styleUrl: '../../shared/market-facts/market-facts.scss',
})
export class MarketSituations {
  readonly comparison = input.required<MarketComparison>();
  /** With the provider and the product, because two markets can have the same symbol. */
  readonly names = input.required<ReadonlyMap<string, string>>();

  readonly ageText = ageText;
  readonly dateTimeText = dateTimeText;
  readonly directionText = directionText;
  readonly intervalText = intervalText;
  readonly notReadText = notReadText;
  readonly numberText = numberText;
  readonly priceSourceText = priceSourceText;

  groups() {
    return [
      {
        id: 'with-situation',
        title: 'À regarder',
        empty: 'Aucun marché lu n’a de situation connue.',
        markets: this.comparison().withSituation,
      },
      {
        id: 'without-situation',
        title: 'Rien de particulier',
        empty: 'Tous les marchés lus ont une situation.',
        markets: this.comparison().withoutSituation,
      },
    ];
  }

  situationText({ type, intervals, direction, level }: MarketSituation): string {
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

  levelText({ level }: MarketSituation): string {
    return level === null ? '' : `${sideText(level.distance)}, ${atrText(level.distanceInAtr)}`;
  }

  warningText({ type, interval }: MarketWarning): string {
    const duration = interval === null ? '' : ` en ${intervalText(interval)}`;
    switch (type) {
      case 'EXTENDED_MOVE':
        return `Prix déjà loin de sa moyenne${duration}`;
      case 'ABNORMAL_ATR':
        return `ATR inhabituel${duration}`;
      case 'USUAL_DAILY_RANGE_USED':
        return 'Le mouvement habituel d’un jour est déjà fait';
      case 'TIMEFRAMES_DISAGREE':
        return 'Les durées se contredisent';
      case 'OLD_DATA':
        return `Données anciennes${duration}`;
      case 'MISSING_DATA':
        return `Données absentes ou incomplètes${duration}`;
      default:
        return `Avertissement inconnu de cette page${duration}`;
    }
  }
}

/** A break is over when a candle closes on the other side. The current price can be there before. */
function isBack(direction: string | null, level: MarketSituation['level']): boolean {
  if (level === null) return false;
  return direction === 'DOWN' ? level.distance < 0 : level.distance > 0;
}
