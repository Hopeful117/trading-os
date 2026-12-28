export interface RiskProfileRuleSummary {
  ruleId: string;
  ruleVersion: string;
  category: string;
  severity: string;
  priority: number;
  maximumRatio: number;
}

export interface RiskProfileCatalogEntry {
  profileId: string;
  semanticVersion: string;
  policyId: string;
  policyVersion: string;
  authority: string;
  createdAt: string;
  provenance: string;
  rules: RiskProfileRuleSummary[];
}

export interface RiskPolicyReference {
  profileId: string;
  semanticVersion: string;
}

export interface NamedRiskPolicy extends RiskPolicyReference {
  policyId: string | null;
}

export interface AccountRiskPolicyChange {
  id: string;
  previous: NamedRiskPolicy;
  next: NamedRiskPolicy;
  changedBy: string;
  reason: string;
  changedAt: string;
}

export interface AccountRiskPolicyView {
  brokerAccountId: string;
  assignedAt: string;
  current: RiskProfileCatalogEntry;
  changes: AccountRiskPolicyChange[];
}
