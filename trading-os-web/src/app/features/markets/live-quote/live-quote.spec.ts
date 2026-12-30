import { TestBed } from '@angular/core/testing';
import { Subject } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { TickerEvent } from '../../../core/models/ticker-event.model';
import { LivePriceService } from '../../../core/services/live-price.service';
import { LiveQuote } from './live-quote';

describe('LiveQuote', () => {
  afterEach(() => vi.useRealTimers());

  it('never shows an old or interrupted price as live', () => {
    vi.useFakeTimers();
    const prices = new Subject<TickerEvent | null>();
    const price = vi.fn(() => prices);
    TestBed.configureTestingModule({
      providers: [{ provide: LivePriceService, useValue: { price } }],
    });
    const fixture = TestBed.createComponent(LiveQuote);
    fixture.componentRef.setInput('marketId', 'a');
    fixture.componentRef.setInput('symbol', 'USD/JPY');
    fixture.componentRef.setInput('precision', 3);
    fixture.detectChanges();
    vi.advanceTimersByTime(0);
    const text = () => {
      fixture.detectChanges();
      return fixture.nativeElement.textContent as string;
    };
    expect(text()).toContain('Prix en attente');

    prices.next({ bid: 156.4, ask: 156.421, occurredAt: new Date().toISOString() } as TickerEvent);
    expect(text()).toContain('156.400 / 156.421');
    expect(text()).toContain('en direct');

    vi.advanceTimersByTime(120_000);
    expect(text()).toContain('Prix ancien, il y a 2 min');
    expect(text()).not.toContain('en direct');

    prices.next(null);
    expect(text()).toContain('Prix interrompu');
    expect(text()).not.toContain('156.4');

    fixture.componentRef.setInput('precision', 2);
    fixture.detectChanges();
    expect(price).toHaveBeenCalledTimes(1);
  });
});
