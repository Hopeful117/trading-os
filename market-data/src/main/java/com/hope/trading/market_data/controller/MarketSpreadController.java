package com.hope.trading.market_data.controller;

import com.hope.trading.market_data.dto.UsualSpreadResponse;
import com.hope.trading.market_data.service.HourlySpreadService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/markets")
@RequiredArgsConstructor
public class MarketSpreadController {
    private final HourlySpreadService spreads;

    /** Without any measured hour, the list is empty. */
    @GetMapping("/{marketId}/usual-spreads")
    public ResponseEntity<UsualSpreadResponse> findUsualSpreads(@PathVariable UUID marketId) {
        return ResponseEntity.ok(spreads.usual(marketId));
    }
}
