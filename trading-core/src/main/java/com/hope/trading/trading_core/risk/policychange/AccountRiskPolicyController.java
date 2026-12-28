package com.hope.trading.trading_core.risk.policychange;

import com.hope.trading.trading_core.dto.UserDto;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** For the trader only: no agent route leads here (ADR-107). */
@RestController
@RequestMapping("/api/v1/broker-accounts/{brokerAccountId}/risk-policy")
@RequiredArgsConstructor
public class AccountRiskPolicyController {
    private final AccountRiskPolicyService service;

    @GetMapping
    public ResponseEntity<AccountRiskPolicyDtos.View> view(@PathVariable UUID brokerAccountId,
                                                           Authentication authentication) {
        return ResponseEntity.ok(service.view(trader(authentication), brokerAccountId));
    }

    @PostMapping("/changes")
    public ResponseEntity<AccountRiskPolicyDtos.View> change(
            @PathVariable UUID brokerAccountId, @Valid @RequestBody AccountRiskPolicyDtos.ChangeRequest request,
            Authentication authentication) {
        return ResponseEntity.ok(service.change(trader(authentication), brokerAccountId, request));
    }

    private static UUID trader(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof UserDto user)) {
            throw new AccountRiskPolicyException(HttpStatus.FORBIDDEN, "HUMAN_AUTHENTICATION_REQUIRED",
                    "Only the trader can use the risk policy of an account");
        }
        return user.getUserId();
    }
}

@RestControllerAdvice(assignableTypes = AccountRiskPolicyController.class)
class AccountRiskPolicyExceptionHandler {
    @ExceptionHandler(AccountRiskPolicyException.class)
    ResponseEntity<ProblemDetail> refused(AccountRiskPolicyException failure) {
        return problem(failure.status(), failure.code(), failure.getMessage());
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
    ResponseEntity<ProblemDetail> invalid(Exception failure) {
        return problem(HttpStatus.BAD_REQUEST, "INVALID_RISK_POLICY_CHANGE",
                "The change needs both policies, a reason and a confirmation");
    }

    private static ResponseEntity<ProblemDetail> problem(HttpStatus status, String code, String message) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(status, message);
        detail.setProperty("code", code);
        return ResponseEntity.status(status).body(detail);
    }
}
