import { TestBed } from '@angular/core/testing';

import { PriceAge } from './price-age';

describe('PriceAge', () => {
  beforeEach(() => {
    vi.useFakeTimers();
    vi.setSystemTime('2026-12-29T23:23:26Z');
  });
  afterEach(() => vi.useRealTimers());

  it('warns when a price becomes old although nothing new arrives', () => {
    const fixture = TestBed.createComponent(PriceAge);
    fixture.componentRef.setInput('at', '2026-12-29T23:23:26Z');
    fixture.detectChanges();
    const text = () => fixture.nativeElement.textContent as string;
    expect(text()).toContain('Prix du');

    vi.advanceTimersByTime(60_000);
    fixture.detectChanges();
    expect(text()).not.toContain('Prix ancien');

    vi.advanceTimersByTime(10 * 3_600_000);
    fixture.detectChanges();
    expect(text()).toContain('Prix ancien');
    expect(text()).toContain('il y a 10 h');

    fixture.componentRef.setInput('at', new Date().toISOString());
    fixture.detectChanges();
    expect(text()).not.toContain('Prix ancien');
  });
});
