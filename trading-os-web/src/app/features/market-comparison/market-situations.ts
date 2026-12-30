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
import { situationText } from '../../core/utils/situation-text';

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

  readonly situationText = situationText;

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
