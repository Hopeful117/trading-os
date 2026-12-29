import { catchError, exhaustMap, map, Observable, of, scan, startWith } from 'rxjs';

import { errorMessage } from './service-refusal';

export interface ReadingState<T> {
  loading: boolean;
  value: T | null;
  error: string | null;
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
    exhaustMap(() =>
      load().pipe(
        map((value): ReadingState<T> => ({ loading: false, value, error: null })),
        catchError((error: unknown) =>
          of<ReadingState<T>>({
            loading: false,
            value: null,
            error: errorMessage(error, fallback),
          }),
        ),
        startWith<ReadingState<T>>({ loading: true, value: null, error: null }),
      ),
    ),
    scan((previous, next) => (next.loading ? { ...next, value: previous.value } : next)),
  );
}
