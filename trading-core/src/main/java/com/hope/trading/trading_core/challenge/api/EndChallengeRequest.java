package com.hope.trading.trading_core.challenge.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record EndChallengeRequest(@NotBlank @Size(max = 200) String reason) {
}
