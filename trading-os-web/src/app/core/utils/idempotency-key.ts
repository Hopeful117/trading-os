import { v4 as uuidv4 } from 'uuid';

/**
 * Identifies one user action, so that the services do not run it twice.
 *
 * Do not call `crypto.randomUUID()` directly: browsers remove it from pages opened over plain HTTP on
 * another address than localhost. `uuid` then uses `crypto.getRandomValues()`, which is always there.
 */
export function newIdempotencyKey(): string {
  return uuidv4();
}
