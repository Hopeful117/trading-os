import { NgTemplateOutlet } from '@angular/common';
import { Component, computed, inject, signal } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { concat, forkJoin, Observable, of } from 'rxjs';
import { catchError, map, switchMap, toArray } from 'rxjs/operators';
import {
  Agent,
  AgentGrant,
  AgentOperationRequest,
  AgentOperationStatus,
  AgentPermission,
  AgentType,
  ResearchScope,
} from '../../../../core/models/agent.model';
import { BrokerAccount } from '../../../../core/models/broker-account.model';
import { AgentService } from '../../../../core/services/agent.service';
import { BrokerAccountService } from '../../../../core/services/broker-account.service';
import { providerLabel } from '../../../accounts/account-labels';
import { accessByAccount, AccountAccess } from '../../agent-access';
import {
  agentStatusLabel,
  agentTypeLabel,
  formatDateTime,
  operationLabel,
  operationStatusLabel,
  PAST_OPERATION_STATUSES,
  PERMISSION_GROUPS,
  permissionLabel,
} from '../../agent-labels';
import { AgentPermissionFields } from '../../components/agent-permission-fields/agent-permission-fields';
import { refusalMessage, serviceRefusal } from '../../../../core/utils/service-refusal';

/** Where a message is shown: the page, one agent, its technical section or one of its accounts. */
interface Place {
  agentId?: string;
  section?: string;
}

interface Feedback extends Place {
  kind: 'success' | 'error';
  message: string;
}

interface PermissionEditor {
  agentId: string;
  /** Empty while the trader has not chosen the new account. */
  accountKey: string;
  newAccount: boolean;
  selected: ReadonlySet<string>;
}

interface PermissionChanges {
  added: string[];
  removed: string[];
}

const TECHNICAL = 'technical';
const DEFAULT_PERMISSIONS: ReadonlySet<string> = new Set(['accounts:read', 'positions:read']);
const NO_PERMISSIONS: ReadonlySet<string> = new Set();

@Component({
  selector: 'app-agents',
  imports: [ReactiveFormsModule, NgTemplateOutlet, AgentPermissionFields],
  templateUrl: './agents.html',
  styleUrl: './agents.scss',
})
export class Agents {
  private readonly agentService = inject(AgentService);
  private readonly brokerAccountService = inject(BrokerAccountService);

  readonly agents = signal<Agent[]>([]);
  /** The permissions of each agent, or null when they could not be loaded. */
  readonly grants = signal<Record<string, AgentGrant[] | null>>({});
  readonly brokerAccounts = signal<BrokerAccount[]>([]);
  readonly researchScopes = signal<ResearchScope[]>([]);
  readonly operationRequests = signal<AgentOperationRequest[]>([]);
  readonly pastStatusFilter = signal<AgentOperationStatus | 'ALL'>('ALL');

  readonly loading = signal(true);
  readonly loaded = signal(false);
  readonly loadFailed = signal(false);
  readonly busy = signal(false);
  readonly feedback = signal<Feedback | null>(null);
  readonly editor = signal<PermissionEditor | null>(null);
  readonly createRequested = signal(false);
  readonly createSelection = signal(DEFAULT_PERMISSIONS);

  readonly currentAgents = computed(() =>
    this.agents().filter((agent) => agent.status !== 'REVOKED'),
  );
  readonly revokedAgents = computed(() =>
    this.agents().filter((agent) => agent.status === 'REVOKED'),
  );
  readonly pendingRequests = computed(() =>
    this.operationRequests().filter((request) => request.status === 'PENDING_APPROVAL'),
  );
  readonly pastRequests = computed(() =>
    this.operationRequests().filter((request) => request.status !== 'PENDING_APPROVAL'),
  );
  readonly filteredPastRequests = computed(() => {
    const filter = this.pastStatusFilter();
    return this.pastRequests().filter((request) => filter === 'ALL' || request.status === filter);
  });
  readonly access = computed<Record<string, AccountAccess[] | null>>(() =>
    Object.fromEntries(
      Object.entries(this.grants()).map(([agentId, grants]) => [
        agentId,
        grants && accessByAccount(grants, this.brokerAccounts(), this.researchScopes()),
      ]),
    ),
  );
  readonly createVisible = computed(
    () => this.createRequested() || (this.loaded() && this.agents().length === 0),
  );
  readonly changes = computed<PermissionChanges>(() => {
    const editor = this.editor();
    if (!editor) return { added: [], removed: [] };
    const granted = this.accessOf(editor)?.permissions ?? NO_PERMISSIONS;
    return {
      added: [...editor.selected].filter((permission) => !granted.has(permission)),
      removed: [...granted].filter((permission) => !editor.selected.has(permission)),
    };
  });

  readonly form = new FormGroup({
    displayName: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(80), Validators.pattern(/\S/)],
    }),
    agentType: new FormControl<AgentType>('OPENCODE', { nonNullable: true }),
    brokerAccountId: new FormControl('', { nonNullable: true, validators: [Validators.required] }),
  });

  readonly technical = TECHNICAL;
  readonly noPermissions = NO_PERMISSIONS;
  readonly permissionGroups = PERMISSION_GROUPS;
  readonly pastStatuses = PAST_OPERATION_STATUSES;
  readonly agentStatusLabel = agentStatusLabel;
  readonly agentTypeLabel = agentTypeLabel;
  readonly formatDateTime = formatDateTime;
  readonly operationLabel = operationLabel;
  readonly operationStatusLabel = operationStatusLabel;
  readonly permissionLabel = permissionLabel;
  readonly providerLabel = providerLabel;

  constructor() {
    this.reload();
  }

  reload(): void {
    this.loading.set(true);
    forkJoin({
      agents: this.agentService.list(),
      brokerAccounts: this.brokerAccountService.list(),
      researchScopes: this.agentService.listResearchScopes(),
      operationRequests: this.agentService.operationRequests(),
    })
      .pipe(
        switchMap((data) =>
          this.loadGrants(data.agents).pipe(map((grants) => ({ ...data, grants }))),
        ),
      )
      .subscribe({
        next: ({ agents, brokerAccounts, researchScopes, operationRequests, grants }) => {
          this.agents.set(agents);
          this.brokerAccounts.set(brokerAccounts);
          this.researchScopes.set(researchScopes);
          this.operationRequests.set(operationRequests);
          this.grants.set(grants);
          this.loaded.set(true);
          this.loadFailed.set(false);
          this.loading.set(false);
        },
        error: () => {
          this.loadFailed.set(true);
          this.loading.set(false);
        },
      });
  }

  toggleCreation(): void {
    this.createRequested.update((requested) => !requested);
  }

  createAgent(): void {
    if (this.busy()) return;
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const permissions = [...this.createSelection()];
    if (permissions.length === 0) {
      this.feedback.set({ kind: 'error', message: 'Sélectionnez au moins une permission.' });
      return;
    }

    const { displayName, agentType, brokerAccountId } = this.form.getRawValue();
    this.start();
    this.agentService.create(displayName.trim(), agentType).subscribe({
      next: (agent) => {
        this.applyChanges(agent.id, brokerAccountId, { added: permissions, removed: [] }).subscribe(
          (failures) => {
            this.closeCreation();
            if (failures.length > 0) {
              this.fail(
                `Agent ${agent.displayName} créé, mais pas connecté à OpenCode. Non confirmé : ${failures.join(', ')}.`,
              );
              return;
            }
            this.connectNewAgent(agent);
          },
        );
      },
      error: (failure: unknown) =>
        this.fail(refusalMessage(failure, 'La création de l’agent n’a pas abouti.')),
    });
  }

  reconnectAgent(agent: Agent): void {
    if (!this.canUseOpenCode(agent)) return;
    this.run(this.agentService.reconnectToOpenCode(), {
      success: `Session OpenCode rétablie pour ${agent.displayName}.`,
      error:
        'La reconnexion à OpenCode a échoué. Si OpenCode n’a plus sa clé, utilisez « Rétablir une clé perdue ».',
      place: { agentId: agent.id },
    });
  }

  rotateAgent(agent: Agent): void {
    if (
      !this.canUseOpenCode(agent) ||
      !window.confirm(
        `Remplacer la clé d’accès de « ${agent.displayName} » ? L’ancienne clé cessera de fonctionner.`,
      )
    )
      return;
    this.run(this.agentService.rotateOpenCodeCredential(agent.id), {
      success: 'Clé d’accès remplacée. L’ancienne ne fonctionne plus.',
      error:
        'Le remplacement de la clé a échoué. L’ancienne clé peut déjà être annulée : vérifiez OpenCode puis recommencez.',
      place: { agentId: agent.id, section: TECHNICAL },
    });
  }

  recoverAgent(agent: Agent): void {
    if (
      !this.canUseOpenCode(agent) ||
      !window.confirm(
        `Rétablir la clé perdue de « ${agent.displayName} » ? Une nouvelle clé sera créée et les permissions seront conservées.`,
      )
    )
      return;
    this.run(this.agentService.recoverLostOpenCodeCredential(agent.id), {
      success: 'Clé d’accès rétablie. Les permissions sont conservées.',
      error: 'Le rétablissement de la clé a échoué. Vérifiez OpenCode puis recommencez.',
      place: { agentId: agent.id, section: TECHNICAL },
    });
  }

  suspendAgent(agent: Agent): void {
    if (
      this.busy() ||
      agent.status !== 'ACTIVE' ||
      !window.confirm(
        `Suspendre « ${agent.displayName} » ? Il ne pourra plus rien faire et sa clé d’accès sera annulée.`,
      )
    )
      return;
    this.editor.set(null);
    this.run(this.agentService.suspend(agent.id), {
      success: 'Agent suspendu.',
      error: 'La suspension de l’agent n’a pas pu être confirmée.',
      place: { agentId: agent.id, section: TECHNICAL },
    });
  }

  activateAgent(agent: Agent): void {
    if (this.busy() || agent.status !== 'SUSPENDED') return;
    this.run(this.agentService.activate(agent.id), {
      success:
        agent.agentType === 'OPENCODE'
          ? 'Agent réactivé. Pour le reconnecter, utilisez « Remplacer la clé d’accès » dans les détails techniques.'
          : 'Agent réactivé. Il lui faut encore une nouvelle clé d’accès.',
      error: 'La réactivation de l’agent n’a pas pu être confirmée.',
      place: { agentId: agent.id },
    });
  }

  revokeAgent(agent: Agent): void {
    if (
      this.busy() ||
      agent.status === 'REVOKED' ||
      !window.confirm(
        `Révoquer définitivement « ${agent.displayName} » ? Il faudra créer un nouvel agent pour le remplacer.`,
      )
    )
      return;
    this.editor.set(null);
    this.run(this.agentService.revoke(agent.id), {
      success: `Agent ${agent.displayName} révoqué.`,
      error: 'La révocation de l’agent n’a pas pu être confirmée.',
      place: { agentId: agent.id, section: TECHNICAL },
    });
  }

  approveOperation(request: AgentOperationRequest): void {
    if (this.busy() || request.status !== 'PENDING_APPROVAL') return;
    this.run(this.agentService.approveOperation(request.id), {
      success: 'Demande approuvée. L’agent doit encore lancer l’opération.',
      error: 'La demande n’a pas pu être approuvée. Elle a peut-être expiré.',
    });
  }

  rejectOperation(request: AgentOperationRequest): void {
    if (this.busy() || request.status !== 'PENDING_APPROVAL') return;
    this.run(this.agentService.rejectOperation(request.id), {
      success: 'Demande refusée.',
      error: 'La demande n’a pas pu être refusée. Elle a peut-être expiré.',
    });
  }

  editPermissions(agent: Agent, access: AccountAccess): void {
    this.feedback.set(null);
    this.editor.set({
      agentId: agent.id,
      accountKey: access.key,
      newAccount: false,
      selected: access.permissions,
    });
  }

  addAccount(agent: Agent): void {
    this.feedback.set(null);
    this.editor.set({
      agentId: agent.id,
      accountKey: '',
      newAccount: true,
      selected: NO_PERMISSIONS,
    });
  }

  updateEditor(change: Partial<Pick<PermissionEditor, 'accountKey' | 'selected'>>): void {
    this.editor.update((editor) => editor && { ...editor, ...change });
  }

  savePermissions(): void {
    const editor = this.editor();
    const changes = this.changes();
    const total = changes.added.length + changes.removed.length;
    if (this.busy() || !editor?.accountKey || total === 0) return;

    const place: Place = { agentId: editor.agentId, section: editor.accountKey };
    this.start();
    this.applyChanges(editor.agentId, editor.accountKey, changes).subscribe((failures) => {
      this.editor.set(null);
      if (failures.length > 0) {
        this.fail(`Changements non confirmés : ${failures.join(', ')}.`, place);
        return;
      }
      this.succeed('Permissions enregistrées.', place);
    });
  }

  isEditing(agent: Agent, access: AccountAccess): boolean {
    const editor = this.editor();
    return editor?.agentId === agent.id && !editor.newAccount && editor.accountKey === access.key;
  }

  isAddingAccount(agent: Agent): boolean {
    const editor = this.editor();
    return editor?.agentId === agent.id && editor.newAccount;
  }

  /** The service refuses new permissions for an agent that is not active. */
  canAdd(agent: Agent, access: AccountAccess): boolean {
    return agent.status === 'ACTIVE' && access.known;
  }

  accountsWithoutAccess(agent: Agent): BrokerAccount[] {
    const access = this.access()[agent.id];
    if (!access || agent.status !== 'ACTIVE') return [];
    return this.brokerAccounts().filter(({ id }) => !access.some(({ key }) => key === id));
  }

  expiryOf(access: AccountAccess, permission: string): string | null {
    return access.grants.find((grant) => grant.permission === permission)?.expiresAt ?? null;
  }

  agentName(agentId: string): string {
    return this.agents().find(({ id }) => id === agentId)?.displayName ?? 'Un agent inconnu';
  }

  accountName(accountId: string): string {
    return (
      this.brokerAccounts().find(({ id }) => id === accountId)?.displayName ?? 'Compte introuvable'
    );
  }

  /** The message for one place. It moves up when that place is no longer on the page. */
  feedbackFor(agentId?: string, section?: string): Feedback | null {
    const feedback = this.feedback();
    if (!feedback) return null;
    const place = this.visiblePlace(feedback);
    return place.agentId === agentId && place.section === section ? feedback : null;
  }

  private visiblePlace({ agentId, section }: Place): Place {
    const agent = this.agents().find(({ id }) => id === agentId);
    const onAccount = this.access()[agentId ?? '']?.some(({ key }) => key === section) ?? false;
    if (!agent || (agent.status === 'REVOKED' && !onAccount)) return {};
    return section === TECHNICAL || onAccount ? { agentId, section } : { agentId };
  }

  private accessOf({ agentId, accountKey }: PermissionEditor): AccountAccess | undefined {
    return this.access()[agentId]?.find(({ key }) => key === accountKey);
  }

  private canUseOpenCode(agent: Agent): boolean {
    return !this.busy() && agent.status === 'ACTIVE' && agent.agentType === 'OPENCODE';
  }

  private loadGrants(agents: Agent[]): Observable<Record<string, AgentGrant[] | null>> {
    if (agents.length === 0) return of({});
    return forkJoin(
      Object.fromEntries(
        agents.map((agent) => [
          agent.id,
          this.agentService.listGrants(agent.id).pipe(catchError(() => of(null))),
        ]),
      ),
    );
  }

  /** Sends the changes one by one, removals first, and returns those that are not confirmed. */
  private applyChanges(
    agentId: string,
    accountKey: string,
    { added, removed }: PermissionChanges,
  ): Observable<string[]> {
    const access = this.access()[agentId]?.find(({ key }) => key === accountKey);
    const label = (permission: string) => permissionLabel(permission, access?.unknownPermissions);
    const removals = (access?.grants ?? [])
      .filter(({ permission }) => removed.includes(permission))
      .map((grant) =>
        this.failureOf(
          this.agentService.revokeGrant(agentId, grant.id),
          `retirer « ${label(grant.permission)} »`,
        ),
      );
    const additions = added.map((permission) =>
      this.failureOf(
        this.grant(agentId, permission as AgentPermission, accountKey),
        `ajouter « ${label(permission)} »`,
      ),
    );
    return concat(...removals, ...additions).pipe(
      toArray(),
      map((results) => results.filter((failure) => failure !== null)),
    );
  }

  private failureOf(call: Observable<unknown>, change: string): Observable<string | null> {
    return call.pipe(
      map(() => null),
      catchError((failure: unknown) => {
        const reason = serviceRefusal(failure)?.detail.replace(/\.$/, '');
        return of(reason ? `${change} (${reason})` : change);
      }),
    );
  }

  private grant(
    agentId: string,
    permission: AgentPermission,
    brokerAccountId: string,
  ): Observable<AgentGrant> {
    if (permission !== 'research:export') {
      return this.agentService.createGrant(agentId, permission, 'BROKER_ACCOUNT', brokerAccountId);
    }
    return this.researchScope(brokerAccountId).pipe(
      switchMap((scope) =>
        this.agentService.createGrant(agentId, permission, 'RESEARCH_SCOPE', scope.id),
      ),
    );
  }

  private researchScope(brokerAccountId: string): Observable<ResearchScope> {
    const existing = this.researchScopes().find(
      (scope) => scope.status === 'ACTIVE' && scope.brokerAccountId === brokerAccountId,
    );
    return existing ? of(existing) : this.agentService.createResearchScope(brokerAccountId);
  }

  private connectNewAgent(agent: Agent): void {
    this.agentService.connectToOpenCode(agent.id).subscribe({
      next: () => this.succeed(`Agent ${agent.displayName} créé et connecté à OpenCode.`),
      error: (failure: unknown) => {
        const sentences = [
          `Agent ${agent.displayName} créé, mais la connexion à OpenCode a échoué.`,
          serviceRefusal(failure)?.detail,
          agent.agentType === 'OPENCODE'
            ? 'Redémarrez OpenCode, puis utilisez « Remplacer la clé d’accès » dans les détails techniques de l’agent.'
            : null,
        ];
        this.fail(sentences.filter(Boolean).join(' '));
      },
    });
  }

  private closeCreation(): void {
    this.createRequested.set(false);
    this.createSelection.set(DEFAULT_PERMISSIONS);
    this.form.reset();
  }

  private run(
    call: Observable<unknown>,
    { success, error, place }: { success: string; error: string; place?: Place },
  ): void {
    this.start();
    call.subscribe({
      next: () => this.succeed(success, place),
      error: (failure: unknown) => this.fail(refusalMessage(failure, error), place),
    });
  }

  private start(): void {
    this.busy.set(true);
    this.feedback.set(null);
  }

  private succeed(message: string, place: Place = {}): void {
    this.finish({ kind: 'success', message, ...place });
  }

  private fail(message: string, place: Place = {}): void {
    this.finish({ kind: 'error', message, ...place });
  }

  /** The page is always read again, because a failed call may still have changed something. */
  private finish(feedback: Feedback): void {
    this.busy.set(false);
    this.feedback.set(feedback);
    this.reload();
  }
}
