import { AsyncPipe } from '@angular/common';
import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { BehaviorSubject, combineLatest, map, of, shareReplay, Subject, switchMap } from 'rxjs';

import { Account } from '../../core/models/account.model';
import { CostsProblem, IdeaFate, RiskProblem } from '../../core/models/trade-review.model';
import { AccountService } from '../../core/services/account.service';
import { TradeReviewService } from '../../core/services/trade-review.service';
import {
  originText,
  outcomeText,
  resultInRText,
  signedText,
  tradeDirectionText,
} from '../../core/utils/idea-text';
import { readAgain } from '../../core/utils/reading-state';
import { dateTimeText, numberText } from '../../core/utils/reading-text';

const STORAGE_KEY = 'trade-review-account';

const COSTS_PROBLEMS: Record<CostsProblem, string> = {
  DEALS_MISSING:
    'Résultat net inconnu : les frais n’ont pas tous été lus chez le broker, souvent parce que le trade est trop ancien.',
  CONVERSION_FEE_UNKNOWN:
    'Résultat net inconnu : ce marché n’est pas dans la devise du compte, et les frais de conversion ne sont pas lus.',
};

const RISK_PROBLEMS: Record<RiskProblem, string> = {
  NO_PLAN: 'Aucun plan rattaché : pas de résultat en R.',
  SEVERAL_ORDERS: 'Plusieurs ordres ont ouvert cette position : pas de résultat en R.',
  PLANNED_RISK_MISSING: 'Le risque prévu manque dans le plan : pas de résultat en R.',
};

const FATES: Record<IdeaFate, string> = {
  NO_PLAN: 'Aucun plan',
  PLAN_WITHOUT_ORDER: 'Plan préparé, aucun ordre accepté par le broker',
  ORDER_WITHOUT_TRADE: 'Ordre envoyé, aucun trade rattaché',
};

/** Compares the closed trades with their ideas (Story 0313). It calculates and advises nothing. */
@Component({
  selector: 'app-trade-review',
  imports: [AsyncPipe, RouterLink],
  templateUrl: './trade-review.html',
  styleUrls: ['../../shared/market-facts/market-facts.scss', './trade-review.scss'],
})
export class TradeReviewPage {
  private readonly accountService = inject(AccountService);
  private readonly reviews = inject(TradeReviewService);

  readonly periods = [7, 30, 90];
  readonly requests$ = new Subject<void>();
  private readonly accountId$ = new BehaviorSubject(localStorage.getItem(STORAGE_KEY));
  private readonly days$ = new BehaviorSubject(30);

  private readonly choice$ = combineLatest([
    readAgain(
      () => this.accountService.getAccounts(),
      this.requests$,
      'Vos comptes n’ont pas pu être lus.',
    ),
    this.accountId$,
    this.days$,
  ]).pipe(
    map(([accounts, accountId, days]) => ({
      accounts,
      account: chosenAccount(accounts.value ?? [], accountId),
      days,
    })),
  );

  readonly viewModel$ = this.choice$.pipe(
    switchMap((choice) => {
      const account = choice.account;
      if (account === null || choice.accounts.loading) return of({ ...choice, review: null });
      return readAgain(
        () => this.reviews.read(account.accountId, choice.days),
        of(),
        'Le bilan n’a pas pu être lu.',
      ).pipe(map((review) => ({ ...choice, review })));
    }),
    shareReplay({ bufferSize: 1, refCount: true }),
  );

  readonly dateTimeText = dateTimeText;
  readonly numberText = numberText;
  readonly originText = originText;
  readonly outcomeText = outcomeText;
  readonly resultInRText = resultInRText;
  readonly signedText = signedText;
  readonly directionText = tradeDirectionText;

  choose(accountId: string): void {
    localStorage.setItem(STORAGE_KEY, accountId);
    this.accountId$.next(accountId);
  }

  chooseDays(days: number): void {
    this.days$.next(days);
  }

  costsProblemText(problem: CostsProblem): string {
    return COSTS_PROBLEMS[problem] ?? 'Résultat net inconnu.';
  }

  riskProblemText(problem: RiskProblem): string {
    return RISK_PROBLEMS[problem] ?? 'Pas de résultat en R.';
  }

  fateText(fate: IdeaFate): string {
    return FATES[fate] ?? 'Suite inconnue';
  }

  tone(value: number | null): string {
    if (value === null || value === 0) return '';
    return value > 0 ? 'gain' : 'loss';
  }

  /** The fee is a cost, so it is shown as a loss. */
  costText(fee: number | null, swap: number | null): string {
    return fee === null || swap === null ? '—' : signedText(swap - fee);
  }
}

function chosenAccount(accounts: Account[], accountId: string | null): Account | null {
  return accounts.find((account) => account.accountId === accountId) ?? accounts[0] ?? null;
}
