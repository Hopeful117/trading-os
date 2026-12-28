import {
  Agent,
  AgentOperationRequest,
  AgentOperationStatus,
  AgentPermission,
} from '../../core/models/agent.model';

export interface PermissionOption {
  permission: AgentPermission;
  label: string;
  description: string;
}

export const PERMISSION_GROUPS: { title: string; options: PermissionOption[] }[] = [
  {
    title: 'Consulter',
    options: [
      {
        permission: 'accounts:read',
        label: 'Lire le compte',
        description: 'Nom, état et données du compte',
      },
      {
        permission: 'positions:read',
        label: 'Lire les positions',
        description: 'Positions ouvertes du compte',
      },
    ],
  },
  {
    title: 'Analyser',
    options: [
      {
        permission: 'scans:run',
        label: 'Lancer une analyse de marché',
        description: 'Cherche des opportunités sur les marchés du compte',
      },
      {
        permission: 'research:inspect',
        label: 'Vérifier les données de recherche',
        description: 'Dit si les données suffisent pour une étude',
      },
      {
        permission: 'research:export',
        label: 'Exporter les données de recherche',
        description: 'Produit un jeu de données pour une étude',
      },
    ],
  },
  {
    title: 'Préparer un trade',
    options: [
      {
        permission: 'plans:create',
        label: 'Créer un trade plan',
        description: 'Le plan attend ensuite votre décision',
      },
      {
        permission: 'trade-plan-risk:evaluate',
        label: 'Évaluer le risque d’un plan',
        description: 'Applique les limites de risque du compte',
      },
      {
        permission: 'trade-plan-approval:status:read',
        label: 'Suivre l’approbation d’un plan',
        description: 'Lit si le plan est approuvé ou refusé',
      },
    ],
  },
  {
    title: 'Agir avec votre accord',
    options: [
      {
        permission: 'accounts:sync',
        label: 'Demander une synchronisation',
        description: 'Vous approuvez chaque demande sur cette page',
      },
      {
        permission: 'trade-plan-decision:submit-confirmed',
        label: 'Transmettre votre décision sur un plan',
        description: 'Vous confirmez dans un formulaire',
      },
    ],
  },
];

const PERMISSION_LABELS = new Map<string, string>(
  PERMISSION_GROUPS.flatMap(({ options }) =>
    options.map(({ permission, label }) => [permission, label] as const),
  ),
);

export const PAST_OPERATION_STATUSES: AgentOperationStatus[] = [
  'APPROVED',
  'EXECUTING',
  'SUCCEEDED',
  'FAILED',
  'OUTCOME_UNKNOWN',
  'REJECTED',
  'EXPIRED',
];

const OPERATION_STATUS_LABELS: Record<string, string> = {
  PENDING_APPROVAL: 'À décider',
  APPROVED: 'Approuvée, pas encore lancée',
  EXECUTING: 'En cours',
  SUCCEEDED: 'Réussie',
  FAILED: 'Échouée',
  OUTCOME_UNKNOWN: 'Résultat inconnu',
  REJECTED: 'Refusée',
  EXPIRED: 'Expirée',
};

const AGENT_STATUS_LABELS: Record<string, string> = {
  ACTIVE: 'Actif',
  SUSPENDED: 'Suspendu',
  REVOKED: 'Révoqué',
};

export function isKnownPermission(permission: string): boolean {
  return PERMISSION_LABELS.has(permission);
}

/** Permissions this page does not know are numbered, so that they can be told apart. */
export function permissionLabel(permission: string, unknown: readonly string[] = []): string {
  const known = PERMISSION_LABELS.get(permission);
  if (known) return known;
  return unknown.length > 1
    ? `Permission inconnue ${unknown.indexOf(permission) + 1}`
    : 'Permission inconnue';
}

export function agentStatusLabel(agent: Agent): string {
  return AGENT_STATUS_LABELS[agent.status] ?? 'État inconnu';
}

export function agentTypeLabel(agent: Agent): string {
  return agent.agentType === 'OPENCODE' ? 'OpenCode' : 'Autre type d’agent';
}

export function operationLabel(request: AgentOperationRequest): string {
  return request.operationType === 'ACCOUNT_SYNCHRONIZATION'
    ? 'une synchronisation'
    : 'une opération inconnue';
}

export function operationStatusLabel(status: string): string {
  return OPERATION_STATUS_LABELS[status] ?? 'État inconnu';
}

export function formatDateTime(value: string): string {
  return new Date(value).toLocaleString('fr-FR', { dateStyle: 'short', timeStyle: 'short' });
}
