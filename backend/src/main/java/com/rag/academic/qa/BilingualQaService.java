package com.rag.academic.qa;

import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;
import com.rag.academic.document.DocumentRole;
import com.rag.academic.retrieval.HybridSearchResult;
import com.rag.academic.retrieval.HybridSearchService;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class BilingualQaService {

    private static final String OUT_OF_SCOPE_ANSWER = "Chưa tìm thấy căn cứ phù hợp trong tài liệu bài giảng chính để trả lời câu hỏi này.";
    private final HybridSearchService searchService;
    private final RagAnswerAiService answerAiService;
    private final QuizGenerationAiService quizAiService;
    private final int topK;

    public BilingualQaService(
            HybridSearchService searchService,
            RagAnswerAiService answerAiService,
            QuizGenerationAiService quizAiService,
            @Value("${rag.retrieval-top-k:6}") int topK) {
        this.searchService = searchService;
        this.answerAiService = answerAiService;
        this.quizAiService = quizAiService;
        this.topK = topK;
    }

    public BilingualAnswer answerWithinScope(UUID courseId, String question) {
        if (question == null || question.isBlank()) throw new IllegalArgumentException("Question must not be blank.");
        Map<DocumentRole, List<HybridSearchResult>> results = searchService.searchAsymmetric(courseId, question, topK);
        List<HybridSearchResult> primary = results.getOrDefault(DocumentRole.PRIMARY, List.of());
        List<HybridSearchResult> secondary = results.getOrDefault(DocumentRole.SECONDARY, List.of());
        if (primary.isEmpty()) return outOfScope(question);

        Map<String, HybridSearchResult> sources = new LinkedHashMap<>();
        String prompt = buildGroundedPrompt(question, primary, secondary, sources);
        RagAnswerDraft draft = answerAiService.answer(prompt);
        if (draft == null || !draft.withinLectureScope() || draft.answerVi() == null || draft.answerVi().isBlank()
                || draft.answerEn() == null || draft.answerEn().isBlank()) {
            return outOfScope(question);
        }

        List<String> citedPrimary = new ArrayList<>();
        List<String> citedSecondary = new ArrayList<>();
        if (draft.usedSourceIds() != null) {
            for (String sourceId : draft.usedSourceIds()) {
                HybridSearchResult source = sources.get(sourceId);
                if (source == null) continue;
                String citation = citation(sourceId, source);
                if (source.role() == DocumentRole.PRIMARY) citedPrimary.add(citation);
                else citedSecondary.add(citation);
            }
        }
        if (citedPrimary.isEmpty()) return outOfScope(question);
        List<String> terms = draft.lockedEnglishTerms() == null ? List.of()
                : draft.lockedEnglishTerms().stream().filter(term -> term != null && !term.isBlank()).distinct().toList();
        return new BilingualAnswer(question, draft.answerVi().trim(), draft.answerEn().trim(), terms,
                citedPrimary.stream().distinct().toList(), citedSecondary.stream().distinct().toList(), true);
    }

    public List<QuizQuestion> generateScopedQuiz(UUID courseId, int count) {
        if (count < 1 || count > 20) throw new IllegalArgumentException("Quiz count must be between 1 and 20.");
        int contextSize = Math.min(20, Math.max(6, count * 3));
        List<HybridSearchResult> primary = searchService.search(courseId,
                "khái niệm, định nghĩa, quy trình, công thức và điều kiện quan trọng trong bài giảng",
                DocumentRole.PRIMARY, contextSize);
        if (primary.isEmpty()) return List.of();

        Map<String, HybridSearchResult> sources = new LinkedHashMap<>();
        StringBuilder prompt = new StringBuilder("Tạo đúng ").append(count)
                .append(" câu hỏi trắc nghiệm từ các nguồn PRIMARY sau.\n");
        for (int i = 0; i < primary.size(); i++) {
            String id = "P" + (i + 1);
            HybridSearchResult source = primary.get(i);
            sources.put(id, source);
            prompt.append(citation(id, source))
                    .append("\n<excerpt>\n").append(source.content()).append("\n</excerpt>\n\n");
        }
        QuizDraft draft = quizAiService.generate(prompt.toString());
        if (draft == null || draft.questions() == null) return List.of();
        List<QuizQuestion> questions = new ArrayList<>();
        for (QuizQuestionDraft item : draft.questions()) {
            if (item == null || item.questionVi() == null || item.questionVi().isBlank()
                    || item.explanationVi() == null || item.explanationVi().isBlank()
                    || item.options() == null || item.options().size() != 4
                    || item.options().stream().anyMatch(option -> option == null || option.isBlank())
                    || item.correctOptionIndex() < 0 || item.correctOptionIndex() > 3) continue;
            HybridSearchResult source = sources.get(item.primarySourceId());
            if (source == null || source.role() != DocumentRole.PRIMARY) continue;
            questions.add(new QuizQuestion(item.questionVi().trim(), List.copyOf(item.options()),
                    item.correctOptionIndex(), item.explanationVi().trim(), citation(item.primarySourceId(), source)));
            if (questions.size() >= count) break;
        }
        return List.copyOf(questions);
    }

    private String buildGroundedPrompt(String question, List<HybridSearchResult> primary,
                                       List<HybridSearchResult> secondary,
                                       Map<String, HybridSearchResult> sources) {
        StringBuilder prompt = new StringBuilder("CÂU HỎI:\n").append(question)
                .append("\n\nTÀI LIỆU PRIMARY (nguồn quyết định phạm vi):\n");
        appendSources(prompt, "P", primary, sources);
        if (!secondary.isEmpty()) {
            prompt.append("\nTÀI LIỆU SECONDARY (chỉ giải thích thêm):\n");
            appendSources(prompt, "S", secondary, sources);
        }
        return prompt.toString();
    }

    private void appendSources(StringBuilder prompt, String prefix, List<HybridSearchResult> rows,
                               Map<String, HybridSearchResult> sources) {
        for (int i = 0; i < rows.size(); i++) {
            String sourceId = prefix + (i + 1);
            HybridSearchResult source = rows.get(i);
            sources.put(sourceId, source);
            prompt.append(citation(sourceId, source))
                    .append("\n<excerpt>\n").append(source.content()).append("\n</excerpt>\n\n");
        }
    }

    private String citation(String sourceId, HybridSearchResult source) {
        String location = source.sectionPath() == null || source.sectionPath().isBlank()
                ? "" : " — " + source.sectionPath();
        return "[" + sourceId + "] " + source.documentTitle() + location;
    }

    private BilingualAnswer outOfScope(String question) {
        return new BilingualAnswer(question, OUT_OF_SCOPE_ANSWER,
                "There is not enough evidence in the primary lecture materials to answer this question.",
                List.of(), List.of(), List.of(), false);
    }
}
