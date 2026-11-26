package com.rag.academic.eval;

import java.util.List;

public record GoldRetrievalEvaluation(
        int caseCount,
        int topK,
        double primaryRecallAtK,
        double secondaryRecallAtK,
        double primaryMrr,
        double secondaryMrr,
        List<CaseResult> cases) {

    public record CaseResult(
            String id,
            double primaryRecallAtK,
            double secondaryRecallAtK,
            double primaryReciprocalRank,
            double secondaryReciprocalRank) {
    }
}
