import { Component, computed, input } from '@angular/core';

import { ComingAnnouncements } from '../../core/models/economic-calendar.model';
import { dateTimeText, dayText } from '../../core/utils/reading-text';

const PROBLEMS: Record<string, string> = {
  ECONOMIC_CALENDAR_UNAVAILABLE:
    'Le calendrier économique ne peut pas être lu. Vérifiez les annonces ailleurs.',
  MARKET_NOT_FOUND: 'Ce marché n’est pas reconnu : ses annonces ne sont pas connues.',
};

const IMPORTANCES: Record<string, string> = { HIGH: 'forte', MEDIUM: 'moyenne', LOW: 'faible' };

/** Says that no announcement is due only when the sources cover every currency until the end. */
@Component({
  selector: 'app-coming-announcements',
  templateUrl: './coming-announcements.html',
  styleUrl: './market-facts.scss',
})
export class ComingAnnouncementsList {
  readonly announcements = input.required<ComingAnnouncements>();

  readonly dateTimeText = dateTimeText;
  readonly dayText = dayText;

  readonly problem = computed(() => {
    const problem = this.announcements().problem;
    return problem === null
      ? null
      : (PROBLEMS[problem] ?? 'Le calendrier économique est incomplet pour ce marché.');
  });

  readonly readEntirely = computed(() => {
    const { sources, until, uncoveredCurrencies } = this.announcements();
    const read = sources.filter((source) => source.status === 'AVAILABLE');
    return (
      uncoveredCurrencies.length === 0 &&
      read.length > 0 &&
      read.every(
        (source) => source.readUntil !== null && new Date(source.readUntil) >= new Date(until),
      )
    );
  });

  readonly attributions = computed(() => [
    ...new Set(
      this.announcements()
        .sources.map((source) => source.attribution)
        .filter((value) => !!value),
    ),
  ]);

  importanceText(importance: string): string {
    return IMPORTANCES[importance] ?? 'inconnue';
  }
}
