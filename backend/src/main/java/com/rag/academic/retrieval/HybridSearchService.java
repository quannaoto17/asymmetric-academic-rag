package com.rag.academic.retrieval;

import com.rag.academic.document.DocumentRole;
import com.rag.academic.ingest.DocumentChunkRepository;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class HybridSearchService {

    private final EmbeddingModel queryEmbeddingModel;
    private final DocumentChunkRepository chunkRepository;

    public HybridSearchService(
            @Qualifier("queryEmbeddingModel") EmbeddingModel queryEmbeddingModel,
            DocumentChunkRepository chunkRepository) {
        this.queryEmbeddingModel = queryEmbeddingModel;
        this.chunkRepository = chunkRepository;
    }

    public List<HybridSearchResult> search(UUID courseId, String query, DocumentRole roleFilter, int topK) {
        validateQuery(query, topK);
        float[] queryVector = queryEmbeddingModel.embed(query).content().vector();
        return search(courseId, query, roleFilter, topK, queryVector);
    }

    public List<HybridSearchResult> search(
            UUID courseId, String query, DocumentRole roleFilter, int topK, float[] queryVector) {
        validateQuery(query, topK);
        return chunkRepository.hybridSearch(courseId, query, roleFilter, queryVector, topK);
    }

    public Map<DocumentRole, List<HybridSearchResult>> searchAsymmetric(UUID courseId, String query, int topK) {
        validateQuery(query, topK);
        float[] queryVector = queryEmbeddingModel.embed(query).content().vector();
        return searchAsymmetric(courseId, query, topK, queryVector);
    }

    public Map<DocumentRole, List<HybridSearchResult>> searchAsymmetric(
            UUID courseId, String query, int topK, float[] queryVector) {
        validateQuery(query, topK);
        Map<DocumentRole, List<HybridSearchResult>> results = new EnumMap<>(DocumentRole.class);
        results.put(DocumentRole.PRIMARY,
                chunkRepository.hybridSearch(courseId, query, DocumentRole.PRIMARY, queryVector, topK));
        results.put(DocumentRole.SECONDARY,
                chunkRepository.hybridSearch(courseId, query, DocumentRole.SECONDARY, queryVector, topK));
        return results;
    }

    public float[] embedQuery(String query) {
        validateQuery(query, 1);
        return queryEmbeddingModel.embed(query).content().vector();
    }

    public List<Embedding> embedQueries(List<TextSegment> segments) {
        return queryEmbeddingModel.embedAll(segments).content();
    }

    private void validateQuery(String query, int topK) {
        if (query == null || query.isBlank()) throw new IllegalArgumentException("Query must not be blank.");
        if (topK < 1 || topK > 20) throw new IllegalArgumentException("topK must be between 1 and 20.");
    }
}
