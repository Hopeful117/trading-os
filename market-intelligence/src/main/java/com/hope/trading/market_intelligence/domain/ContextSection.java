package com.hope.trading.market_intelligence.domain;

public record ContextSection(
        ContextSectionType type,
        ContextSectionStatus status,
        ContextSensitivity sensitivity,
        ContextPayload payload,
        ContextProvenance provenance,
        String message
) {
    public ContextSection evaluatedAt(java.time.Instant cutoff) {
        return provenance == null ? this
                : new ContextSection(type, status, sensitivity, payload, provenance.evaluatedAt(cutoff), message);
    }

    public static ContextSection missing(ContextRequirement requirement, String message) {
        return new ContextSection(
                requirement.sectionType(),
                ContextSectionStatus.MISSING,
                requirement.sensitivity(),
                null,
                null,
                message
        );
    }

    public static ContextSection unavailable(ContextRequirement requirement, String message) {
        return new ContextSection(
                requirement.sectionType(),
                ContextSectionStatus.UNAVAILABLE,
                requirement.sensitivity(),
                null,
                null,
                message
        );
    }

    public static ContextSection unsupported(ContextRequirement requirement, String message) {
        return new ContextSection(requirement.sectionType(), ContextSectionStatus.UNSUPPORTED,
                requirement.sensitivity(), null, null, message);
    }

    public static ContextSection incomplete(ContextRequirement requirement, String message) {
        return new ContextSection(requirement.sectionType(), ContextSectionStatus.INCOMPLETE,
                requirement.sensitivity(), null, null, message);
    }
}
