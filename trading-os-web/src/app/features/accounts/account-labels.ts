import { Account } from '../../core/models/account.model';
import {
  BrokerAccount,
  CTRADER_PROVIDER_REGISTRATION_REFERENCE,
  KRAKEN_PROVIDER_REGISTRATION_REFERENCE,
} from '../../core/models/broker-account.model';

export const RISK_RULES: { ruleId: string; label: string }[] = [
  { ruleId: 'MAX_POSITION_RISK', label: 'Perte par position' },
  { ruleId: 'DAILY_DRAWDOWN', label: 'Perte par jour' },
  { ruleId: 'MAX_TOTAL_DRAWDOWN', label: 'Perte totale' },
  { ruleId: 'MAX_EXPOSURE', label: 'Valeur totale des positions' },
];

const PROVIDERS: Record<string, string> = {
  KRAKEN: 'Kraken',
  [KRAKEN_PROVIDER_REGISTRATION_REFERENCE]: 'Kraken',
  CTRADER: 'cTrader',
  [CTRADER_PROVIDER_REGISTRATION_REFERENCE]: 'cTrader',
};

const CONNECTIONS: Record<string, { label: string; reason: string | null }> = {
  CREATED: {
    label: 'Connexion non terminée',
    reason: 'La connexion au broker n’a pas encore été établie.',
  },
  PENDING_VALIDATION: { label: 'Vérification en cours', reason: null },
  CONNECTED: { label: 'Connecté', reason: null },
  INVALID_CREDENTIALS: {
    label: 'Connexion à rétablir',
    reason: 'Le broker a refusé les identifiants.',
  },
  INSUFFICIENT_PERMISSIONS: {
    label: 'Connexion à rétablir',
    reason: 'Les droits accordés par le broker sont insuffisants.',
  },
  TEMPORARILY_UNAVAILABLE: {
    label: 'Broker indisponible',
    reason: 'Le broker est temporairement indisponible.',
  },
  REAUTHENTICATION_REQUIRED: {
    label: 'Connexion à rétablir',
    reason: 'Le broker demande une nouvelle authentification.',
  },
  DISCONNECTED: { label: 'Déconnecté', reason: 'Ce compte est déconnecté du broker.' },
};

const MISSING_DATA: Record<string, string> = {
  ASSET_BALANCES_UNAVAILABLE: 'soldes par actif',
  BALANCE_UNAVAILABLE: 'solde',
  CLOSED_TRADES_UNAVAILABLE: 'trades clôturés',
  DEAL_HISTORY_UNAVAILABLE: 'historique des transactions',
  EQUITY_PROVENANCE_UNAVAILABLE: 'origine des capitaux propres',
  EQUITY_UNAVAILABLE: 'capitaux propres',
  EXPOSURE_UNAVAILABLE: 'valeur totale des positions',
  FREE_MARGIN_UNAVAILABLE: 'marge libre',
  POSITIONS_UNAVAILABLE: 'positions',
  PROTECTIVE_STOPS_UNAVAILABLE: 'stops de protection',
  UNREALIZED_PNL_UNAVAILABLE: 'gains et pertes latents',
  USED_MARGIN_UNAVAILABLE: 'marge utilisée',
  VALUATION_ASSET_UNAVAILABLE: 'devise d’évaluation',
};

export function providerLabel(provider: string): string {
  return PROVIDERS[provider] ?? 'Broker inconnu';
}

export function connectionLabel(account: BrokerAccount): string {
  if (account.executionMode === 'PAPER' && account.connectionStatus === 'CONNECTED') return 'Actif';
  return CONNECTIONS[account.connectionStatus]?.label ?? 'État inconnu';
}

export function connectionReason(account: BrokerAccount): string | null {
  return CONNECTIONS[account.connectionStatus]?.reason ?? null;
}

export function missingDataLabel(reason: string): string {
  return MISSING_DATA[reason] ?? reason;
}

export function availabilityLabel(
  value: string | null | undefined,
  empty: string,
  present: string,
): string {
  switch (value) {
    case 'AVAILABLE_EMPTY':
      return empty;
    case 'AVAILABLE_NON_EMPTY':
      return present;
    case 'TRUNCATED':
      return 'Liste incomplète';
    case 'UNAVAILABLE_OR_ABSENT':
      return 'Non fourni';
    default:
      return 'Inconnu';
  }
}

/** The base currency is shown with cents, any other asset with its significant decimals. */
export function formatAmount(amount: number, asset: string, baseCurrency: string): string {
  return amount.toLocaleString(
    'fr-FR',
    asset === baseCurrency
      ? { minimumFractionDigits: 2, maximumFractionDigits: 2 }
      : { maximumFractionDigits: 10 },
  );
}

export function formatRatio(ratio: number): string {
  return ratio.toLocaleString('fr-FR', { style: 'percent', maximumFractionDigits: 2 });
}

export function hasEquity(account: Account): account is Account & { equity: number } {
  return account.equity !== null && account.equity !== undefined;
}
