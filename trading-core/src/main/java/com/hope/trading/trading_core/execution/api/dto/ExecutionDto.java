package com.hope.trading.trading_core.execution.api.dto;

import com.hope.trading.trading_core.execution.api.BrokerRejectionText;
import com.hope.trading.trading_core.execution.domain.aggregate.*;
import com.hope.trading.trading_core.execution.domain.valueobject.*;
import com.hope.trading.trading_core.risk.application.RiskEvaluationModels;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.*;

public record ExecutionDto(
        UUID id,UUID tradePlanId,long tradePlanVersion,UUID riskEvaluationId,
        String idempotencyKey,UUID brokerAccountId,ExecutionStatus status,
        Instant createdAt,Instant updatedAt,Instant expiresAt,long version,
        String brokerExternalOrderId,String brokerOrderStatus,
        BigDecimal filledQuantity,BigDecimal averageFillPrice,BigDecimal totalFees,Instant lastFilledAt,
        String failureReason,String failureCode
) {
    public static ExecutionDto from(ExecutionIntent value){
        return new ExecutionDto(value.id().value(),value.tradePlan() == null ? null : value.tradePlan().tradePlanId(),
                value.tradePlan() == null ? 0 : value.tradePlan().version(),value.riskApproval() == null ? null : value.riskApproval().evaluationId(),
                value.idempotencyKey().value(),value.brokerAccountId(),value.status(),
                value.createdAt(),value.updatedAt(),value.expiresAt(),value.version(),
                null,null,null,null,null,null,null,null);
    }
    public static ExecutionDto from(ExecutionIntent intent,
            Optional<BrokerOrder> brokerOrder,Optional<ExecutionAttempt> latestAttempt){
        return from(intent,brokerOrder,latestAttempt,Optional.empty());
    }
    /** {@code refusal} is why the check just before the order refused it, when it has a sentence. */
    public static ExecutionDto from(ExecutionIntent intent,Optional<BrokerOrder> brokerOrder,
            Optional<ExecutionAttempt> latestAttempt,Optional<RiskEvaluationModels.Reason> refusal){
        String extId=null;String brokerStatus=null;
        BigDecimal filledQty=null;BigDecimal avgPrice=null;BigDecimal fees=null;Instant lastFilledAt=null;
        if(brokerOrder.isPresent()){
            BrokerOrder order=brokerOrder.get();
            extId=order.externalOrderId();brokerStatus=order.status().name();
            if(!order.fills().isEmpty()){
                BigDecimal totalQty=BigDecimal.ZERO;BigDecimal weightedPrice=BigDecimal.ZERO;
                BigDecimal totalFees=BigDecimal.ZERO;
                for(BrokerOrder.Fill f:order.fills()){
                    totalQty=totalQty.add(f.quantity());
                    weightedPrice=weightedPrice.add(f.price().multiply(f.quantity()));
                    totalFees=totalFees.add(f.fee());
                }
                filledQty=totalQty;
                avgPrice=totalQty.signum()>0?weightedPrice.divide(totalQty,12,RoundingMode.HALF_UP):null;
                fees=totalFees;
                lastFilledAt=order.fills().stream().map(BrokerOrder.Fill::executedAt).max(Comparator.naturalOrder()).orElse(null);
            }
        }
        String resultCode=latestAttempt.map(ExecutionAttempt::resultCode).orElse(null);
        String failReason=BrokerRejectionText.ofAttempt(resultCode);
        if(refusal.isPresent()){resultCode=refusal.get().code();failReason=refusal.get().detail();}
        return new ExecutionDto(intent.id().value(),intent.tradePlan() == null ? null : intent.tradePlan().tradePlanId(),
                intent.tradePlan() == null ? 0 : intent.tradePlan().version(),intent.riskApproval() == null ? null : intent.riskApproval().evaluationId(),
                intent.idempotencyKey().value(),intent.brokerAccountId(),intent.status(),
                intent.createdAt(),intent.updatedAt(),intent.expiresAt(),intent.version(),
                extId,brokerStatus,filledQty,avgPrice,fees,lastFilledAt,failReason,
                failReason==null?null:resultCode);
    }
}
