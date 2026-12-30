package com.hope.trading.market_data.scheduler;

import com.hope.trading.market_data.service.HourlySpreadService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@Profile("!test")
@RequiredArgsConstructor
public class HourlySpreadScheduler {
    private final HourlySpreadService spreads;

    @Scheduled(
            fixedDelayString = "${market-data.hourly-spreads.fixed-delay:PT5M}",
            initialDelayString = "${market-data.startup-grace:PT1M}")
    public void measure() {
        spreads.measureFinishedHours();
    }
}
