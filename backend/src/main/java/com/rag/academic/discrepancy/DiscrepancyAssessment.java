package com.rag.academic.discrepancy;

public record DiscrepancyAssessment(
        boolean hasDiscrepancy,
        String severity,
        String type,
        String summaryVi,
        String primaryClaim,
        String secondaryEvidence,
        String secondarySourceId) {
}
