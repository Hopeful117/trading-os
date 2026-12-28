import { AgentGrant, ResearchScope } from '../../core/models/agent.model';
import { BrokerAccount } from '../../core/models/broker-account.model';
import { providerLabel } from '../accounts/account-labels';
import { isKnownPermission } from './agent-labels';

/** What one agent may do on one account. */
export interface AccountAccess {
  /** The broker account id, or the resource id when the account is not known. */
  key: string;
  name: string;
  provider: string | null;
  /** False when the account is not known: its permissions can only be removed. */
  known: boolean;
  grants: AgentGrant[];
  permissions: ReadonlySet<string>;
  unknownPermissions: string[];
}

/** Groups the active permissions by account, in the order of the accounts. */
export function accessByAccount(
  grants: AgentGrant[],
  accounts: BrokerAccount[],
  scopes: ResearchScope[],
): AccountAccess[] {
  const grouped = new Map<string, AgentGrant[]>();
  for (const grant of grants) {
    if (grant.status !== 'ACTIVE') continue;
    const key = accountIdOf(grant, scopes) ?? grant.resourceId;
    grouped.set(key, [...(grouped.get(key) ?? []), grant]);
  }

  const known = accounts
    .filter((account) => grouped.has(account.id))
    .map((account) => access(account.id, grouped.get(account.id)!, account));
  const knownIds = new Set(known.map(({ key }) => key));
  const unknown = [...grouped]
    .filter(([key]) => !knownIds.has(key))
    .map(([key, accountGrants]) => access(key, accountGrants));
  return [...known, ...unknown];
}

function access(key: string, grants: AgentGrant[], account?: BrokerAccount): AccountAccess {
  const permissions = new Set<string>(grants.map(({ permission }) => permission));
  return {
    key,
    name: account?.displayName ?? unknownName(grants[0].resourceType),
    provider: account ? providerLabel(account.provider) : null,
    known: account !== undefined,
    grants,
    permissions,
    unknownPermissions: [...permissions].filter((permission) => !isKnownPermission(permission)),
  };
}

function accountIdOf(grant: AgentGrant, scopes: ResearchScope[]): string | null {
  if (grant.resourceType !== 'RESEARCH_SCOPE') return grant.resourceId;
  return scopes.find(({ id }) => id === grant.resourceId)?.brokerAccountId ?? null;
}

function unknownName(resourceType: string): string {
  switch (resourceType) {
    case 'BROKER_ACCOUNT':
      return 'Compte introuvable';
    case 'RESEARCH_SCOPE':
      return 'Données de recherche sans compte connu';
    default:
      return 'Autre ressource';
  }
}
