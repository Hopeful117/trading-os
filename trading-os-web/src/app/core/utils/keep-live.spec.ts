import { Observable, of, Subject, throwError } from 'rxjs';

import { keepLive } from './keep-live';

describe('keepLive', () => {
  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  it('says that the data is lost, then opens it again', () => {
    const first = new Subject<number>();
    const open = vi
      .fn<() => Observable<number>>()
      .mockReturnValueOnce(first)
      .mockReturnValue(new Observable((subscriber) => subscriber.next(2)));
    const values: (number | null)[] = [];
    const subscription = keepLive(open, null).subscribe((value) => values.push(value));

    first.next(1);
    first.error(new Error('closed'));
    expect(values).toEqual([1, null]);

    vi.advanceTimersByTime(5_000);
    expect(values).toEqual([1, null, 2]);
    subscription.unsubscribe();
  });

  it('waits longer after each failure, at most 30 seconds, and stops with the page', () => {
    const open = vi.fn(() => throwError(() => new Error('down')));
    const subscription = keepLive(open, null).subscribe();

    vi.advanceTimersByTime(5_000);
    expect(open).toHaveBeenCalledTimes(2);
    vi.advanceTimersByTime(9_999);
    expect(open).toHaveBeenCalledTimes(2);
    vi.advanceTimersByTime(1);
    expect(open).toHaveBeenCalledTimes(3);

    vi.advanceTimersByTime(3_600_000);
    const before = open.mock.calls.length;
    vi.advanceTimersByTime(30_000);
    expect(open).toHaveBeenCalledTimes(before + 1);

    subscription.unsubscribe();
    vi.advanceTimersByTime(60_000);
    expect(open).toHaveBeenCalledTimes(before + 1);
  });

  it('does not open again what is not lost', () => {
    const open = vi.fn(() => of(1));
    keepLive(open, null).subscribe();
    vi.advanceTimersByTime(60_000);
    expect(open).toHaveBeenCalledOnce();
  });
});
