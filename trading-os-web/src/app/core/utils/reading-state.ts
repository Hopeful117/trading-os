import { catchError, exhaustMap, map, Observable, of, scan, startWith } from 'rxjs';

import { errorMessage } from './service-refusal';

export interface ReadingState<T> {
  loading: boolean;
  value: T | null;
  error: string | null;
}

/** One reading, from its start to its value or its error. */
export function readOnce<T>(
  load: () => Observable<T>,
  fallback: string,
): Observable<ReadingState<T>> {
  return load().pipe(
    map((value): ReadingState<T> => ({ loading: false, value, error: null })),
    catchError((error: unknown) =>
      of<ReadingState<T>>({ loading: false, value: null, error: errorMessage(error, fallback) }),
    ),
    startWith<ReadingState<T>>({ loading: true, value: null, error: null }),
  );
}

/**
 * Reads once, then again at each request. A request during a reading starts nothing. The last value
 * stays visible while a new reading runs, and disappears when that reading fails.
 */
export function readAgain<T>(
  load: () => Observable<T>,
  requests$: Observable<void>,
  fallback: string,
): Observable<ReadingState<T>> {
  return requests$.pipe(
    startWith(undefined),
    exhaustMap(() => readOnce(load, fallback)),
    scan((previous, next) => (next.loading ? { ...next, value: previous.value } : next)),
  );
}
