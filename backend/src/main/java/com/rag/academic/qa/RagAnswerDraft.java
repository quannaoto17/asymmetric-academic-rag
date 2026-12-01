package com.rag.academic.qa;

import java.util.List;

public record RagAnswerDraft(
        String answerVi,
        String answerEn,
        List<String> lockedEnglishTerms,
        List<String> usedSourceIds,
        boolean withinLectureScope) {
}
