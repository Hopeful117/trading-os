package com.hope.trading.trading_core.positionclose.api;

import com.hope.trading.trading_core.api.NextStep;
import com.hope.trading.trading_core.positionclose.application.service.PositionCloseConflictException;
import com.hope.trading.trading_core.positionclose.api.dto.PositionCloseRequest;
import com.hope.trading.trading_core.positionclose.api.dto.PositionCloseResponse;
import com.hope.trading.trading_core.positionclose.application.service.PositionCloseService;
import com.hope.trading.trading_core.positionclose.application.service.PaperExitService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

@RestController
@RequestMapping("/api/v1/accounts/{accountId}/positions/close")
public class PositionCloseController {
    private final PositionCloseService service;
    private final PaperExitService paperExitService;

    public PositionCloseController(PositionCloseService service) {
        this.service = service; this.paperExitService = null;
    }

    @Autowired
    public PositionCloseController(PositionCloseService service, PaperExitService paperExitService) {
        this.service = service; this.paperExitService = paperExitService;
    }

    private static UUID principal(Authentication authentication) {
        return ((com.hope.trading.trading_core.dto.UserDto) authentication.getPrincipal()).getUserId();
    }

    @PostMapping
    public ResponseEntity<PositionCloseResponse> close(@PathVariable UUID accountId,
            @RequestHeader("Idempotency-Key") @NotBlank String idempotencyKey,
            @Valid @RequestBody PositionCloseRequest request,
            Authentication authentication) {
        UUID userId = principal(authentication);
        if (paperExitService != null && request.tradeId() != null) {
            return ResponseEntity.ok(toResponse(
                    paperExitService.close(userId, accountId, request.tradeId(), idempotencyKey)));
        }
        var command = service.close(userId, accountId, request.brokerPositionReference(),
                request.closeQuantity(), idempotencyKey);
        return ResponseEntity.accepted().body(toResponse(command));
    }

    @PostMapping("/{commandId}/reconcile")
    public ResponseEntity<PositionCloseResponse> reconcile(@PathVariable UUID accountId,
            @PathVariable UUID commandId,
            Authentication authentication) {
        UUID userId = principal(authentication);
        var command = service.reconcile(userId, commandId);
        return ResponseEntity.ok(toResponse(command));
    }

    private PositionCloseResponse toResponse(Object command) {
        // Use reflection to avoid compilation dependency on PositionCloseCommand
        try {
            var id = command.getClass().getField("id").get(command);
            var status = command.getClass().getField("status").get(command);
            var externalOrderId = command.getClass().getField("externalOrderId").get(command);
            var failureReason = command.getClass().getField("failureReason").get(command);
            var resolvedMutationScope = command.getClass().getField("resolvedMutationScope").get(command);
            var reconciliationResult = command.getClass().getField("reconciliationResult").get(command);
            var remainingQuantity = command.getClass().getField("remainingQuantity").get(command);
            
            return new PositionCloseResponse(
                    id.toString(),
                    status.toString(),
                    externalOrderId != null ? externalOrderId.toString() : null,
                    failureReason != null ? failureReason.toString() : null,
                    resolvedMutationScope != null ? resolvedMutationScope.toString() : null,
                    reconciliationResult != null ? reconciliationResult.toString() : null,
                    (java.math.BigDecimal) remainingQuantity
            );
        } catch (Exception e) {
            throw new IllegalStateException("Failed to extract command response", e);
        }
    }

    @ExceptionHandler(PaperExitService.PaperExitException.class)
    public ResponseEntity<Map<String, String>> paperExitFailure(PaperExitService.PaperExitException exception) {
        String code = exception.getMessage();
        HttpStatus status = switch (code) {
            case "POSITION_NOT_FOUND" -> HttpStatus.NOT_FOUND;
            case "POSITION_NOT_OWNED", "BROKER_ACCOUNT_FORBIDDEN" -> HttpStatus.FORBIDDEN;
            case "POSITION_ALREADY_CLOSED", "EXECUTION_MODE_MISMATCH", "CANONICAL_RELATION_MISSING",
                    "IDEMPOTENCY_KEY_CONFLICT" -> HttpStatus.CONFLICT;
            default -> HttpStatus.UNPROCESSABLE_ENTITY;
        };
        return refused(status, code, NextStep.ACT_FIRST, switch (code) {
            case "POSITION_NOT_FOUND" -> "Cette position est introuvable sur ce compte.";
            case "POSITION_NOT_OWNED", "BROKER_ACCOUNT_FORBIDDEN" -> "Ce compte n’est pas accessible.";
            case "POSITION_ALREADY_CLOSED" -> "Cette position est déjà fermée.";
            case "EXECUTION_MODE_MISMATCH" -> "Ce compte n’est pas un compte de simulation.";
            case "CANONICAL_RELATION_MISSING" -> "Ce compte n’est relié à aucun compte broker.";
            case "IDEMPOTENCY_KEY_CONFLICT" -> "Cette demande a déjà servi pour une autre fermeture.";
            default -> "La fermeture a été refusée.";
        });
    }

    @ExceptionHandler(PositionCloseConflictException.class)
    public ResponseEntity<Map<String, String>> closeInProgress(PositionCloseConflictException exception) {
        return refused(HttpStatus.CONFLICT, "POSITION_CLOSE_IN_PROGRESS", NextStep.CHECK_OUTCOME,
                "Une fermeture de cette position est déjà enregistrée. Vérifiez son résultat avant de recommencer.");
    }

    /** {@code message} keeps the code for current clients; {@code detail} is the sentence (ADR-108). */
    private static ResponseEntity<Map<String, String>> refused(HttpStatus status, String code, NextStep nextStep,
                                                               String detail) {
        return ResponseEntity.status(status).body(Map.of(
                "code", code, "message", code, "detail", detail, "nextStep", nextStep.name()));
    }

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ResponseEntity<Map<String, String>> concurrentPaperExit(
            ObjectOptimisticLockingFailureException exception) {
        return refused(HttpStatus.CONFLICT, "POSITION_CLOSE_CONFLICT", NextStep.CHECK_OUTCOME,
                "Une autre action a modifié cette position en même temps. Vérifiez la position avant de recommencer.");
    }
}
