import { AsyncPipe, DatePipe, PercentPipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, input, signal } from '@angular/core';
import { toObservable } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import {
  BehaviorSubject,
  catchError,
  combineLatest,
  map,
  Observable,
  of,
  shareReplay,
  startWith,
  switchMap,
} from 'rxjs';
import {
  AccountRiskPolicyView,
  RiskPolicyReference,
  RiskProfileCatalogEntry,
} from '../../../../core/models/risk-profile.model';
import { BrokerAccountService } from '../../../../core/services/broker-account.service';

const RULES: { ruleId: string; label: string }[] = [
  { ruleId: 'MAX_POSITION_RISK', label: 'Perte par position' },
  { ruleId: 'DAILY_DRAWDOWN', label: 'Perte par jour' },
  { ruleId: 'MAX_TOTAL_DRAWDOWN', label: 'Perte totale' },
  { ruleId: 'MAX_EXPOSURE', label: 'Valeur totale des positions' },
];

const REFUSALS: Record<string, string> = {
  RISK_POLICY_SET_BY_CHALLENGE: 'Un challenge en cours fixe la politique de ce compte.',
  RISK_POLICY_CHANGED_MEANWHILE:
    'La politique a changé depuis son affichage. Vérifiez-la avant de recommencer.',
  RISK_POLICY_UNCHANGED: 'Le compte utilise déjà cette politique.',
  RISK_POLICY_NOT_ELIGIBLE: 'Cette politique n’est plus disponible.',
};

type PolicyState = { view: AccountRiskPolicyView | null; error: boolean };

@Component({
  selector: 'app-account-risk-policy',
  imports: [AsyncPipe, DatePipe, PercentPipe, ReactiveFormsModule],
  templateUrl: './account-risk-policy.html',
  styleUrl: './account-risk-policy.scss',
})
export class AccountRiskPolicy {
  private readonly service = inject(BrokerAccountService);

  readonly brokerAccountId = input.required<string>();
  readonly rules = RULES;
  readonly editing = signal(false);
  readonly saving = signal(false);
  readonly feedback = signal<{ kind: 'success' | 'error'; message: string } | null>(null);

  readonly form = new FormGroup({
    policy: new FormControl('', { nonNullable: true, validators: [Validators.required] }),
    reason: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.pattern(/\S/), Validators.maxLength(500)],
    }),
  });

  private readonly reload = new BehaviorSubject<void>(undefined);

  readonly state: Observable<PolicyState> = combineLatest([
    toObservable(this.brokerAccountId),
    this.reload,
  ]).pipe(
    switchMap(([id]) =>
      this.service.accountRiskPolicy(id).pipe(
        map((view) => ({ view, error: false })),
        catchError(() => of({ view: null, error: true })),
      ),
    ),
    shareReplay({ bufferSize: 1, refCount: true }),
  );

  readonly policies: Observable<RiskProfileCatalogEntry[] | null> = this.service
    .eligibleRiskProfiles()
    .pipe(
      catchError(() => of(null)),
      shareReplay({ bufferSize: 1, refCount: true }),
    );

  readonly selected: Observable<RiskProfileCatalogEntry | null> = combineLatest([
    this.policies,
    this.form.controls.policy.valueChanges.pipe(startWith('')),
  ]).pipe(map(([policies, key]) => policies?.find((policy) => this.key(policy) === key) ?? null));

  key(policy: RiskPolicyReference): string {
    return `${policy.profileId}::${policy.semanticVersion}`;
  }

  limit(policy: RiskProfileCatalogEntry, ruleId: string): number | null {
    return policy.rules.find((rule) => rule.ruleId === ruleId)?.maximumRatio ?? null;
  }

  edit(): void {
    this.form.reset();
    this.feedback.set(null);
    this.editing.set(true);
  }

  cancel(): void {
    this.editing.set(false);
  }

  confirm(current: RiskProfileCatalogEntry, next: RiskProfileCatalogEntry): void {
    if (this.saving() || this.form.invalid) return;
    this.saving.set(true);
    this.feedback.set(null);
    this.service
      .changeAccountRiskPolicy(this.brokerAccountId(), {
        expectedCurrent: this.reference(current),
        newPolicy: this.reference(next),
        reason: this.form.controls.reason.value.trim(),
      })
      .subscribe({
        next: () => this.finish('success', 'La politique de risque a été changée.'),
        error: (failure: HttpErrorResponse) =>
          this.finish(
            'error',
            REFUSALS[failure.error?.code] ??
              'Le changement n’a pas pu être confirmé. Vérifiez la politique affichée.',
          ),
      });
  }

  private finish(kind: 'success' | 'error', message: string): void {
    this.saving.set(false);
    this.editing.set(false);
    this.feedback.set({ kind, message });
    this.reload.next();
  }

  private reference(policy: RiskPolicyReference): RiskPolicyReference {
    return { profileId: policy.profileId, semanticVersion: policy.semanticVersion };
  }
}
