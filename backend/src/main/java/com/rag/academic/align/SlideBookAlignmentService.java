package com.rag.academic.align;

import com.rag.academic.document.DocumentRole;
import com.rag.academic.ingest.DocumentChunkRepository;
import com.rag.academic.retrieval.HybridSearchResult;
import com.rag.academic.retrieval.HybridSearchService;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class SlideBookAlignmentService {

    private final DocumentChunkRepository chunkRepository;
    private final HybridSearchService searchService;
    private final int maxPrimaryChunks;
    private final int secondaryTopK;

    public SlideBookAlignmentService(
            DocumentChunkRepository chunkRepository,
            HybridSearchService searchService,
            @Value("${rag.alignment-max-primary-chunks:100}") int maxPrimaryChunks,
            @Value("${rag.alignment-secondary-top-k:3}") int secondaryTopK) {
        this.chunkRepository = chunkRepository;
        this.searchService = searchService;
        this.maxPrimaryChunks = maxPrimaryChunks;
        this.secondaryTopK = secondaryTopK;
    }

    public List<SlideAlignmentResult> alignCourseMaterials(UUID courseId) {
        List<HybridSearchResult> primary = chunkRepository.findCourseChunks(courseId, DocumentRole.PRIMARY, maxPrimaryChunks);
        if (primary.isEmpty()) return List.of();
        List<SlideAlignmentResult> aligned = new ArrayList<>();
        for (int start = 0; start < primary.size(); start += 32) {
            List<HybridSearchResult> batch = primary.subList(start, Math.min(start + 32, primary.size()));
            List<TextSegment> segments = batch.stream().map(chunk -> TextSegment.from(chunk.content())).toList();
            List<Embedding> vectors = searchService.embedQueries(segments);
            for (int i = 0; i < batch.size(); i++) {
                HybridSearchResult slideChunk = batch.get(i);
                List<HybridSearchResult> matches = searchService.search(courseId, slideChunk.content(),
                        DocumentRole.SECONDARY, secondaryTopK, vectors.get(i).vector());
                List<SlideAlignmentResult.MatchedBookSection> sections = new ArrayList<>();
                double bestScore = matches.isEmpty() ? 1.0 : matches.getFirst().rrfScore();
                for (int j = 0; j < matches.size(); j++) {
                    HybridSearchResult match = matches.get(j);
                    sections.add(new SlideAlignmentResult.MatchedBookSection(match.chunkId(), match.sectionPath(),
                            match.pageNumber(), bestScore == 0 ? 0 : match.rrfScore() / bestScore, "Hybrid rank " + (j + 1)
                            + " (RRF " + String.format("%.4f", match.rrfScore()) + ") in " + match.documentTitle()));
                }
                aligned.add(new SlideAlignmentResult(slideChunk.chunkId(), slideChunk.sectionPath(),
                        slideChunk.pageNumber(), List.copyOf(sections)));
            }
        }
        return List.copyOf(aligned);
    }
}
