import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { AgentService } from '../../../../core/services/agent.service';
import { BrokerAccountService } from '../../../../core/services/broker-account.service';
import { Agents } from './agents';

const AGENT = {
  id: 'agent-uuid-1',
  displayName: 'Assistant',
  agentType: 'OPENCODE',
  status: 'ACTIVE',
  createdAt: '2026-12-28T08:00:00Z',
};
const ACCOUNTS = [
  { id: 'account-1', displayName: 'Compte CFD', provider: 'CTRADER' },
  { id: 'account-2', displayName: 'Compte Kraken', provider: 'KRAKEN' },
];
const SCOPE = { id: 'scope-1', brokerAccountId: 'account-1', status: 'ACTIVE' };

let grantCount = 0;
function grant(permission: string, resourceId = 'account-1', resourceType = 'BROKER_ACCOUNT') {
  return {
    id: `grant-${permission}-${++grantCount}`,
    permission,
    resourceId,
    resourceType,
    status: 'ACTIVE',
    expiresAt: null,
  };
}

describe('Agents', () => {
  let component: Agents;
  let fixture: ComponentFixture<Agents>;
  let service: Record<string, ReturnType<typeof vi.fn>>;
  let brokerAccounts: ReturnType<typeof vi.fn>;

  beforeEach(() => {
    const done = () => vi.fn(() => of(undefined));
    service = {
      list: vi.fn(() => of([AGENT])),
      create: vi.fn(() => of(AGENT)),
      connectToOpenCode: done(),
      reconnectToOpenCode: done(),
      rotateOpenCodeCredential: done(),
      recoverLostOpenCodeCredential: done(),
      listGrants: vi.fn(() => of([grant('accounts:read'), grant('accounts:sync')])),
      createGrant: vi.fn(() => of({})),
      listResearchScopes: vi.fn(() => of([SCOPE])),
      createResearchScope: vi.fn(() => of({ id: 'scope-2' })),
      suspend: done(),
      activate: done(),
      revoke: done(),
      revokeGrant: done(),
      operationRequests: vi.fn(() => of([])),
      approveOperation: done(),
      rejectOperation: done(),
    };
    brokerAccounts = vi.fn(() => of(ACCOUNTS));
  });

  afterEach(() => vi.restoreAllMocks());

  function open(): void {
    TestBed.configureTestingModule({
      imports: [Agents],
      providers: [
        { provide: AgentService, useValue: service },
        { provide: BrokerAccountService, useValue: { list: brokerAccounts } },
      ],
    });
    fixture = TestBed.createComponent(Agents);
    component = fixture.componentInstance;
    fixture.detectChanges();
  }

  const page = () => fixture.nativeElement as HTMLElement;
  const find = <T extends HTMLElement>(selector: string) => page().querySelector<T>(selector);
  const account = (id = 'account-1') => find(`[data-account="${id}"]`)!;
  const checkbox = (permission: string) =>
    find<HTMLInputElement>(`[data-permission="${permission}"]`)!;
  const save = () => find<HTMLButtonElement>('[data-testid="save-permissions"]')!;

  function click(text: string, within: HTMLElement = page()): void {
    const button = [...within.querySelectorAll('button')].find(
      (candidate) => candidate.textContent?.trim() === text,
    );
    expect(button, `button "${text}"`).toBeTruthy();
    button!.click();
    fixture.detectChanges();
  }

  function toggle(permission: string): void {
    checkbox(permission).click();
    fixture.detectChanges();
  }

  function granted(within: HTMLElement): string[] {
    return [...within.querySelectorAll('li.granted')].map((item) =>
      item.querySelector('span:last-child')!.textContent!.trim(),
    );
  }

  /** The visible text without the technical sections. */
  function plainText(): string {
    const copy = page().cloneNode(true) as HTMLElement;
    copy.querySelectorAll('.technical').forEach((section) => section.remove());
    return copy.textContent ?? '';
  }

  it('shows what the agent may do on each account, without codes', () => {
    service['listGrants'].mockReturnValue(
      of([
        grant('accounts:read'),
        grant('research:export', 'scope-1', 'RESEARCH_SCOPE'),
        grant('positions:read', 'account-2'),
        { ...grant('plans:create'), status: 'REVOKED' },
      ]),
    );
    open();

    expect(granted(account())).toEqual(['Lire le compte', 'Exporter les données de recherche']);
    expect(granted(account('account-2'))).toEqual(['Lire les positions']);
    expect(account().querySelectorAll('li')).toHaveLength(10);
    expect(plainText()).not.toMatch(/agent-uuid-1|account-1|accounts:read|ACTIVE|OPENCODE/);
    expect(find('.technical')!.textContent).toContain('accounts:read');
  });

  it('keeps unknown permissions and missing accounts visible and removable', () => {
    service['listGrants'].mockReturnValue(
      of([grant('future:one', 'gone'), grant('future:two', 'gone')]),
    );
    open();

    expect(account('gone').textContent).toContain('Compte introuvable');
    expect(granted(account('gone'))).toEqual(['Permission inconnue 1', 'Permission inconnue 2']);
    click('Retirer des permissions', account('gone'));
    expect(checkbox('accounts:read').disabled).toBe(true);
    toggle('future:two');
    save().click();

    expect(service['revokeGrant']).toHaveBeenCalledOnce();
    expect(service['revokeGrant'].mock.calls[0][1]).toContain('future:two');
  });

  it('never shows permissions that could not be loaded as not granted', () => {
    service['listGrants'].mockReturnValue(throwError(() => new Error()));
    open();

    expect(page().textContent).toContain('Les permissions de cet agent sont indisponibles');
    expect(find('.permissions')).toBeNull();
  });

  it('sends only the listed changes, and only after the confirmation', () => {
    open();
    click('Modifier les permissions');
    expect(save().disabled).toBe(true);
    toggle('plans:create');
    toggle('accounts:sync');

    const changes = find('[data-testid="changes"]')!.textContent!.replace(/\s+/g, ' ');
    expect(changes).toContain('+ Ajouter Créer un trade plan');
    expect(changes).toContain('− Retirer Demander une synchronisation');
    expect(service['createGrant']).not.toHaveBeenCalled();
    expect(service['revokeGrant']).not.toHaveBeenCalled();

    save().click();
    fixture.detectChanges();
    expect(service['revokeGrant']).toHaveBeenCalledOnce();
    expect(service['createGrant'].mock.calls).toEqual([
      [AGENT.id, 'plans:create', 'BROKER_ACCOUNT', 'account-1'],
    ]);
    expect(account().textContent).toContain('Permissions enregistrées.');
  });

  it('sends nothing when the change is cancelled', () => {
    open();
    click('Modifier les permissions');
    toggle('plans:create');
    click('Annuler');

    expect(service['createGrant']).not.toHaveBeenCalled();
    expect(find('[data-testid="save-permissions"]')).toBeNull();
  });

  it('names the changes that failed, sends the others and shows the real state', () => {
    open();
    service['createGrant'].mockImplementation((_agent: string, permission: string) =>
      permission === 'plans:create' ? throwError(() => new Error()) : of({}),
    );
    click('Modifier les permissions');
    toggle('plans:create');
    toggle('scans:run');
    service['listGrants'].mockReturnValue(of([grant('scans:run')]));
    save().click();
    fixture.detectChanges();

    expect(service['createGrant']).toHaveBeenCalledTimes(2);
    expect(account().querySelector('.message.error')!.textContent).toBe(
      'Changements non confirmés : ajouter « Créer un trade plan ».',
    );
    expect(granted(account())).toEqual(['Lancer une analyse de marché']);
  });

  it('gives access to another account and creates its research scope when needed', () => {
    open();
    click('Donner accès à un autre compte');
    toggle('research:export');
    expect(save().disabled).toBe(true);
    const select = find<HTMLSelectElement>('[data-testid="new-account"] select')!;
    expect([...select.options].map((option) => option.value)).toEqual(['', 'account-2']);
    select.value = 'account-2';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    save().click();

    expect(service['createResearchScope']).toHaveBeenCalledWith('account-2');
    expect(service['createGrant'].mock.calls).toEqual([
      [AGENT.id, 'research:export', 'RESEARCH_SCOPE', 'scope-2'],
    ]);
  });

  it('only removes permissions from a suspended agent', () => {
    service['list'].mockReturnValue(of([{ ...AGENT, status: 'SUSPENDED' }]));
    open();

    expect(page().textContent).not.toContain('Donner accès');
    click('Retirer des permissions');
    expect(checkbox('plans:create').disabled).toBe(true);
    expect(checkbox('accounts:read').disabled).toBe(false);
    click('Réactiver');
    expect(service['activate']).toHaveBeenCalledWith(AGENT.id);
    expect(page().textContent).toContain('Agent réactivé.');
  });

  it('asks before suspending, revoking or changing a key', () => {
    open();
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false);
    const actions = [
      ['Remplacer', 'rotateOpenCodeCredential'],
      ['Rétablir', 'recoverLostOpenCodeCredential'],
      ['Suspendre', 'suspend'],
      ['Révoquer', 'revoke'],
    ];
    for (const [label, method] of actions) {
      click(label);
      expect(service[method]).not.toHaveBeenCalled();
    }
    confirm.mockReturnValue(true);
    for (const [label, method] of actions) {
      click(label);
      expect(service[method]).toHaveBeenCalledWith(AGENT.id);
    }
    expect(confirm).toHaveBeenCalledTimes(8);
  });

  it('reconnects OpenCode without a new key', () => {
    open();
    click('Reconnecter OpenCode');

    expect(service['reconnectToOpenCode']).toHaveBeenCalledOnce();
    expect(service['connectToOpenCode']).not.toHaveBeenCalled();
  });

  it('puts a revoked agent aside and shows the result at the top', () => {
    open();
    vi.spyOn(window, 'confirm').mockReturnValue(true);
    service['list'].mockReturnValue(of([{ ...AGENT, status: 'REVOKED' }]));
    click('Révoquer');

    expect(find('.agents-page > .message')!.textContent).toContain('Agent Assistant révoqué.');
    expect(find('[data-testid="revoked-agents"] .agent')).toBeTruthy();
    expect(find('.agents-page > .agent')).toBeNull();
  });

  it('shows the requests to decide first and filters the past ones', () => {
    const request = {
      id: 'request-1',
      agentId: AGENT.id,
      resourceId: 'account-1',
      operationType: 'ACCOUNT_SYNCHRONIZATION',
      status: 'PENDING_APPROVAL',
      createdAt: '2026-12-28T16:24:00Z',
      expiresAt: '2026-12-28T16:29:00Z',
    };
    service['operationRequests'].mockReturnValue(
      of([
        request,
        { ...request, id: 'request-2', status: 'REJECTED' },
        { ...request, id: 'request-3', status: 'SUCCEEDED' },
      ]),
    );
    open();

    expect(find('[data-testid="pending-request"]')!.textContent).toContain(
      'Assistant demande une synchronisation',
    );
    component.pastStatusFilter.set('REJECTED');
    fixture.detectChanges();
    const past = find('[data-testid="past-requests"]')!;
    expect(past.querySelectorAll('li')).toHaveLength(1);
    expect(past.querySelector('li')!.textContent).toContain('Refusée');

    click('Approuver');
    expect(service['approveOperation']).toHaveBeenCalledWith('request-1');
    click('Refuser');
    expect(service['rejectOperation']).toHaveBeenCalledWith('request-1');
  });

  it('opens the creation form by itself only when there is no agent', () => {
    open();
    expect(find('[data-testid="creation"]')).toBeNull();
    service['list'].mockReturnValue(of([]));
    component.reload();
    fixture.detectChanges();
    expect(find('[data-testid="creation"]')).toBeTruthy();
  });

  it('requires a name and an account before creating an agent', () => {
    open();
    click('Créer un agent');
    click('Créer et connecter à OpenCode');

    expect(service['create']).not.toHaveBeenCalled();
    expect(page().textContent).toContain('Donnez un nom à l’agent.');
    expect(page().textContent).toContain('Choisissez un compte.');
  });

  it('creates an agent with the two default permissions, then connects it', () => {
    open();
    click('Créer un agent');
    component.form.setValue({
      displayName: ' Nouveau ',
      agentType: 'OPENCODE',
      brokerAccountId: 'account-2',
    });
    click('Créer et connecter à OpenCode');

    expect(service['create']).toHaveBeenCalledWith('Nouveau', 'OPENCODE');
    expect(service['createGrant'].mock.calls).toEqual([
      [AGENT.id, 'accounts:read', 'BROKER_ACCOUNT', 'account-2'],
      [AGENT.id, 'positions:read', 'BROKER_ACCOUNT', 'account-2'],
    ]);
    expect(service['connectToOpenCode']).toHaveBeenCalledWith(AGENT.id);
    expect(find('[data-testid="creation"]')).toBeNull();
  });

  it('does not connect a new agent whose permissions are not all confirmed', () => {
    open();
    service['createGrant'].mockReturnValue(throwError(() => new Error()));
    click('Créer un agent');
    component.form.patchValue({ displayName: 'Nouveau', brokerAccountId: 'account-2' });
    click('Créer et connecter à OpenCode');

    expect(service['connectToOpenCode']).not.toHaveBeenCalled();
    expect(page().textContent).toContain('créé, mais pas connecté à OpenCode');
  });

  it('keeps the page and says that it may be old when a refresh fails', () => {
    open();
    service['list'].mockReturnValue(throwError(() => new Error()));
    click('Actualiser');

    expect(page().textContent).toContain('Les informations affichées peuvent être anciennes.');
    expect(account()).toBeTruthy();
  });

  it('does not claim that there is no agent when the first load fails', () => {
    service['list'].mockReturnValue(throwError(() => new Error()));
    open();

    expect(page().textContent).toContain('Les agents ou les comptes sont indisponibles.');
    expect(page().textContent).not.toContain('Aucun agent');
    expect(find('[data-testid="creation"]')).toBeNull();
  });
});
