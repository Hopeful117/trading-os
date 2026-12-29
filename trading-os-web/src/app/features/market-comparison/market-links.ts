import { Component, computed, input } from '@angular/core';

import { MarketLink, MarketLinks } from '../../core/models/market-comparison.model';
import { dateTimeText, dayText, notReadText, numberText } from '../../core/utils/reading-text';

const LEFT_OUT: Record<string, string> = {
  NOT_A_CURRENCY_PAIR: 'n’est pas une paire de devises',
  NO_DOLLAR_IN_THE_PAIR: 'est une paire sans dollar',
  CURRENCY_ALREADY_READ: 'n’apporte pas de nouvelle devise',
};

/** The leading currencies and the markets that move together, as Market Intelligence gives them. */
@Component({
  selector: 'app-market-links',
  templateUrl: './market-links.html',
  styleUrl: '../../shared/market-facts/market-facts.scss',
})
export class MarketLinksPanel {
  readonly links = input.required<MarketLinks>();
  readonly names = input.required<ReadonlyMap<string, string>>();

  readonly linked = computed(() => this.links().links.filter((link) => link.linked));
  readonly notLinked = computed(() => this.links().links.filter((link) => !link.linked));

  readonly dateTimeText = dateTimeText;
  readonly dayText = dayText;
  readonly notReadText = notReadText;
  readonly numberText = numberText;

  rankingProblem(problem: string): string {
    if (problem === 'NOT_ENOUGH_CURRENCIES') {
      return `Pas de classement : il faut au moins ${this.links().rules.minimumCurrencies} devises, avec des paires qui contiennent le dollar.`;
    }
    if (problem === 'NOT_ENOUGH_DAYS') {
      return 'Pas de classement : ces marchés n’ont pas assez de jours en commun.';
    }
    return 'Pas de classement pour ces marchés.';
  }

  untilText(until: string | null): string {
    if (until === 'NOW') return 'Jusqu’aux prix du moment.';
    if (until === 'LAST_FINISHED_DAY') {
      return 'Jusqu’au dernier jour terminé : il manque un prix récent pour au moins un marché.';
    }
    return '';
  }

  leftOutText(reason: string): string {
    return LEFT_OUT[reason] ?? 'n’a pas pu être utilisé';
  }

  changeText(change: number): string {
    return `${change > 0 ? '+' : ''}${numberText(change)} %`;
  }

  linkText(link: MarketLink): string {
    return link.value < 0 ? 'en sens opposé' : 'ensemble';
  }

  notCalculatedText(reason: string, commonDays: number): string {
    if (reason === 'NOT_ENOUGH_COMMON_DAYS') {
      return `lien non calculé, seulement ${commonDays} jours en commun`;
    }
    if (reason === 'NO_MOVE') return 'lien non calculé, un des marchés n’a pas bougé';
    return 'lien non calculé';
  }
}
