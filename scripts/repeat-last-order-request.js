/*
 * Drill "repeated request" (V1 Definition of Done, section E).
 *
 * Run it in the browser, on a signed-in Trading OS page, after an order was accepted by the broker.
 * It repeats the requests of the last completed execution. Every one must be refused.
 * The only execution it may ask to send is already finished, so no order can leave.
 * It returns statuses and codes only: no token, account or order identifier.
 */
(async () => {
  const call = async (method, path, body, key) => {
    const response = await fetch(`/api/v1/${path}`, {
      method,
      headers: {
        Authorization: `Bearer ${localStorage.getItem('jwt')}`,
        'Content-Type': 'application/json',
        ...(key ? { 'Idempotency-Key': key } : {}),
      },
      ...(body ? { body: JSON.stringify(body) } : {}),
    });
    return { status: response.status, body: await response.json().catch(() => null) };
  };
  const list = async () => {
    const { status, body } = await call('GET', 'executions');
    if (status !== 200) throw new Error(`Lecture des exécutions impossible (${status})`);
    return body;
  };

  const before = await list();
  const last = before
    .filter((item) => item.status === 'COMPLETED' && item.tradePlanId)
    .sort((a, b) => b.updatedAt.localeCompare(a.updatedAt))[0];
  if (!last) return 'Aucune exécution terminée : essai impossible, rien n’a été demandé.';

  const execution = (await call('GET', `executions/${last.id}`)).body;
  let accepted = null;
  for (let version = execution.tradePlanVersion; version >= 1 && !accepted; version--) {
    const plan = await call('GET', `trade-plans/${execution.tradePlanId}/versions/${version}`);
    if (plan.body?.status === 'ACCEPTED') accepted = version;
  }
  if (!accepted) return 'Version acceptée du plan introuvable : essai impossible, rien n’a été demandé.';

  const creation = {
    tradePlanId: execution.tradePlanId,
    tradePlanVersion: accepted,
    evaluationId: execution.riskEvaluationId,
    brokerAccountId: execution.brokerAccountId,
    expiresAt: new Date(Date.now() + 3600_000).toISOString(),
  };
  const attempts = {
    'création, même clé': await call('POST', 'executions/validate', creation, execution.idempotencyKey),
    'création, autre clé': await call('POST', 'executions/validate', creation, crypto.randomUUID()),
    'envoi de l’exécution terminée': await call('POST', `executions/${last.id}/execute`, {}),
  };
  const after = await list();
  const expected = ['EXECUTION_ALREADY_EXISTS', 'EXECUTION_ALREADY_EXISTS', 'EXECUTION_FINISHED'];
  const results = Object.entries(attempts).map(([name, { status, body }]) => ({
    demande: name,
    statut: status,
    code: body?.code ?? null,
  }));
  return {
    reussi:
      results.every((item, index) => item.statut === 409 && item.code === expected[index]) &&
      after.length === before.length,
    results,
    executionsAvant: before.length,
    executionsApres: after.length,
  };
})();
