package com.rag.academic.eval;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rag.academic.document.DocumentRole;
import com.rag.academic.retrieval.HybridSearchResult;
import com.rag.academic.retrieval.HybridSearchService;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class GoldEvalService {

    private final ObjectMapper objectMapper;
    private final ResourceLoader resourceLoader;
    private final HybridSearchService searchService;

    public GoldEvalService(ObjectMapper objectMapper, ResourceLoader resourceLoader, HybridSearchService searchService) {
        this.objectMapper = objectMapper;
        this.resourceLoader = resourceLoader;
        this.searchService = searchService;
    }

    public List<GoldEvalCase> loadGoldDataset() {
        Resource resource = resourceLoader.getResource("classpath:eval/gold-eval-cases.json");
        try (InputStream input = resource.getInputStream()) {
            List<GoldEvalCase> cases = objectMapper.readValue(input, new TypeReference<>() { });
            return cases == null ? List.of() : List.copyOf(cases);
        } catch (IOException e) {
            throw new IllegalStateException("Could not load the RAG gold evaluation dataset.", e);
        }
    }

    public GoldRetrievalEvaluation evaluateRetrieval(UUID courseId, int topK) {
        if (topK < 1 || topK > 20) throw new IllegalArgumentException("topK must be between 1 and 20.");
        List<GoldEvalCase> cases = loadGoldDataset();
        if (cases.isEmpty()) {
            throw new IllegalStateException("The RAG gold evaluation dataset is empty. Add course-specific gold cases before evaluating.");
        }
        List<GoldRetrievalEvaluation.CaseResult> results = new ArrayList<>();
        int totalPrimaryExpected = 0;
        int totalPrimaryFound = 0;
        int totalSecondaryExpected = 0;
        int totalSecondaryFound = 0;
        double primaryMrr = 0;
        int primaryQueries = 0;
        double secondaryMrr = 0;
        int secondaryQueries = 0;

        for (GoldEvalCase testCase : cases) {
            var retrieved = searchService.searchAsymmetric(courseId, testCase.question(), topK);
            RoleScore primary = score(testCase.expectedPrimarySections(), retrieved.getOrDefault(DocumentRole.PRIMARY, List.of()));
            RoleScore secondary = score(testCase.expectedSecondarySections(), retrieved.getOrDefault(DocumentRole.SECONDARY, List.of()));
            results.add(new GoldRetrievalEvaluation.CaseResult(testCase.id(), primary.recall(), secondary.recall(),
                    primary.reciprocalRank(), secondary.reciprocalRank()));
            totalPrimaryExpected += primary.expectedCount();
            totalPrimaryFound += primary.foundCount();
            totalSecondaryExpected += secondary.expectedCount();
            totalSecondaryFound += secondary.foundCount();
            if (primary.expectedCount() > 0) { primaryMrr += primary.reciprocalRank(); primaryQueries++; }
            if (secondary.expectedCount() > 0) { secondaryMrr += secondary.reciprocalRank(); secondaryQueries++; }
        }

        return new GoldRetrievalEvaluation(cases.size(), topK,
                ratio(totalPrimaryFound, totalPrimaryExpected), ratio(totalSecondaryFound, totalSecondaryExpected),
                primaryQueries == 0 ? 0 : primaryMrr / primaryQueries,
                secondaryQueries == 0 ? 0 : secondaryMrr / secondaryQueries,
                List.copyOf(results));
    }

    private RoleScore score(List<String> expectedSections, List<HybridSearchResult> results) {
        List<String> expected = expectedSections == null ? List.of()
                : expectedSections.stream().filter(s -> s != null && !s.isBlank()).distinct().toList();
        int found = 0;
        for (String expectedSection : expected) {
            boolean matched = results.stream().anyMatch(result -> result.sectionPath() != null
                    && result.sectionPath().toLowerCase().contains(expectedSection.toLowerCase()));
            if (matched) found++;
        }
        double reciprocalRank = 0;
        for (int i = 0; i < results.size(); i++) {
            String sectionPath = results.get(i).sectionPath();
            if (sectionPath == null) continue;
            boolean matched = expected.stream().anyMatch(expectedSection ->
                    sectionPath.toLowerCase().contains(expectedSection.toLowerCase()));
            if (matched) { reciprocalRank = 1.0 / (i + 1); break; }
        }
        return new RoleScore(expected.size(), found, ratio(found, expected.size()), reciprocalRank);
    }

    private double ratio(int numerator, int denominator) {
        return denominator == 0 ? 0 : (double) numerator / denominator;
    }

    private record RoleScore(int expectedCount, int foundCount, double recall, double reciprocalRank) {
    }
}
