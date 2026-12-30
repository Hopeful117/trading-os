import { defer, merge, Observable, retry, Subject, timer } from 'rxjs';

const FIRST_DELAY_MS = 5_000;
const LONGEST_DELAY_MS = 30_000;

/**
 * Opens live data again each time it stops, until the page leaves it. `lost` is sent at once, so that the page does
 * not keep the last value as if it were current. `open` must ask the service for the data again: a service that
 * restarted has forgotten the request.
 */
export function keepLive<T, L>(open: () => Observable<T>, lost: L): Observable<T | L> {
  return defer(() => {
    const interruptions = new Subject<L>();
    return merge(
      interruptions,
      defer(open).pipe(
        retry({
          delay: (_, failures) => {
            interruptions.next(lost);
            return timer(Math.min(FIRST_DELAY_MS * failures, LONGEST_DELAY_MS));
          },
          resetOnSuccess: true,
        }),
      ),
    );
  });
}
