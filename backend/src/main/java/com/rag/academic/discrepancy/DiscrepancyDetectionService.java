package com.rag.academic.discrepancy;

import com.rag.academic.document.DocumentRole;
import com.rag.academic.ingest.DocumentChunkRepository;
import com.rag.academic.retrieval.HybridSearchResult;
import com.rag.academic.retrieval.HybridSearchService;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class DiscrepancyDetectionService {

    private final DocumentChunkRepository chunkRepository;
    private final HybridSearchService searchService;
    private final DiscrepancyAiService aiService;
    private final int maxPrimaryChunks;
    private final int secondaryTopK;

    public DiscrepancyDetectionService(
            DocumentChunkRepository chunkRepository,
            HybridSearchService searchService,
            DiscrepancyAiService aiService,
            @Value("${rag.discrepancy-max-primary-chunks:30}") int maxPrimaryChunks,
            @Value("${rag.discrepancy-top-k:3}") int secondaryTopK) {
        this.chunkRepository = chunkRepository;
        this.searchService = searchService;
        this.aiService = aiService;
        this.maxPrimaryChunks = maxPrimaryChunks;
        this.secondaryTopK = secondaryTopK;
    }

    public List<DiscrepancyReport> detectDiscrepancies(UUID courseId) {
        List<HybridSearchResult> primaryChunks = chunkRepository.findCourseChunks(
                courseId, DocumentRole.PRIMARY, maxPrimaryChunks);
        if (primaryChunks.isEmpty() || chunkRepository.findCourseChunks(courseId, DocumentRole.SECONDARY, 1).isEmpty()) {
            return List.of();
        }

        List<DiscrepancyReport> reports = new ArrayList<>();
        for (int start = 0; start < primaryChunks.size(); start += 32) {
            List<HybridSearchResult> batch = primaryChunks.subList(start, Math.min(start + 32, primaryChunks.size()));
            List<TextSegment> segments = batch.stream().map(chunk -> TextSegment.from(chunk.content())).toList();
            List<Embedding> vectors = searchService.embedQueries(segments);
            if (vectors.size() != batch.size()) throw new IllegalStateException("Unexpected embedding count for PRIMARY chunks.");

            for (int i = 0; i < batch.size(); i++) {
                HybridSearchResult primary = batch.get(i);
                List<HybridSearchResult> secondary = searchService.search(courseId, primary.content(),
                        DocumentRole.SECONDARY, secondaryTopK, vectors.get(i).vector());
                if (secondary.isEmpty()) continue;

                Map<String, HybridSearchResult> sources = new HashMap<>();
                StringBuilder evidence = new StringBuilder("PRIMARY [P1] — ")
                        .append(primary.documentTitle()).append(" / ").append(primary.sectionPath())
                        .append("\n<excerpt>\n").append(primary.content()).append("\n</excerpt>\n\nSECONDARY OPTIONS:\n");
                for (int j = 0; j < secondary.size(); j++) {
                    String sourceId = "S" + (j + 1);
                    HybridSearchResult source = secondary.get(j);
                    sources.put(sourceId, source);
                    evidence.append('[').append(sourceId).append("] ").append(source.documentTitle())
                            .append(" / ").append(source.sectionPath()).append("\n<excerpt>\n")
                            .append(source.content()).append("\n</excerpt>\n\n");
                }

                DiscrepancyAssessment assessment = aiService.assess(evidence.toString());
                if (assessment == null || !assessment.hasDiscrepancy()) continue;
                HybridSearchResult matchedSecondary = sources.get(assessment.secondarySourceId());
                DiscrepancyReport.DiscrepancyType type = parseType(assessment.type());
                if (matchedSecondary == null || type == null || safe(assessment.summaryVi()).isBlank()
                        || safe(assessment.primaryClaim()).isBlank() || safe(assessment.secondaryEvidence()).isBlank()) continue;
                reports.add(new DiscrepancyReport(primary.chunkId(), matchedSecondary.chunkId(),
                        parseSeverity(assessment.severity()), type, safe(assessment.summaryVi()),
                        safe(assessment.primaryClaim()), safe(assessment.secondaryEvidence())));
            }
        }
        return List.copyOf(reports);
    }

    private DiscrepancyReport.Severity parseSeverity(String value) {
        try { return DiscrepancyReport.Severity.valueOf(value); }
        catch (Exception ignored) { return DiscrepancyReport.Severity.MEDIUM; }
    }

    private DiscrepancyReport.DiscrepancyType parseType(String value) {
        try { return DiscrepancyReport.DiscrepancyType.valueOf(value); }
        catch (Exception ignored) { return null; }
    }

    private String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
