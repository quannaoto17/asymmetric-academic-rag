package com.rag.academic.ingest;

import com.rag.academic.document.DocumentRole;
import com.rag.academic.document.Document;
import com.rag.academic.document.DocumentRepository;
import com.rag.academic.document.DocumentStatus;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class IngestService {

    private static final Logger log = LoggerFactory.getLogger(IngestService.class);
    private static final int EMBEDDING_BATCH_SIZE = 32;

    private final DocumentRepository documentRepository;
    private final DocumentTextExtractor textExtractor;
    private final TextChunker chunker;
    private final DocumentChunkRepository chunkRepository;
    private final EmbeddingModel embeddingModel;

    public IngestService(
            DocumentRepository documentRepository,
            DocumentTextExtractor textExtractor,
            TextChunker chunker,
            DocumentChunkRepository chunkRepository,
            @Qualifier("documentEmbeddingModel") EmbeddingModel embeddingModel) {
        this.documentRepository = documentRepository;
        this.textExtractor = textExtractor;
        this.chunker = chunker;
        this.chunkRepository = chunkRepository;
        this.embeddingModel = embeddingModel;
    }

    public Document ingest(UUID documentId, String fileName, byte[] fileContent) {
        Document document = documentRepository.findById(documentId)
                .orElseThrow(() -> new IllegalArgumentException("Document record was not found."));
        document.setStatus(DocumentStatus.PROCESSING);
        documentRepository.saveAndFlush(document);

        try {
            List<ExtractedPage> pages = textExtractor.extract(fileName, fileContent);
            List<DocumentChunk> chunks = chunker.chunk(pages, documentId);
            List<DocumentChunk> embeddedChunks = addEmbeddings(chunks);
            chunkRepository.replaceDocumentChunks(documentId, embeddedChunks);
            document.setStatus(DocumentStatus.COMPLETED);
            return documentRepository.save(document);
        } catch (RuntimeException e) {
            chunkRepository.deleteByDocumentId(documentId);
            document.setStatus(DocumentStatus.FAILED);
            documentRepository.save(document);
            log.warn("Document ingestion failed for {} ({}): {}", documentId, fileName, e.toString());
            throw e;
        }
    }

    private List<DocumentChunk> addEmbeddings(List<DocumentChunk> chunks) {
        List<DocumentChunk> embedded = new ArrayList<>(chunks.size());
        for (int start = 0; start < chunks.size(); start += EMBEDDING_BATCH_SIZE) {
            List<DocumentChunk> batch = chunks.subList(start, Math.min(start + EMBEDDING_BATCH_SIZE, chunks.size()));
            List<TextSegment> segments = batch.stream().map(chunk -> TextSegment.from(chunk.content())).toList();
            List<Embedding> embeddings = embeddingModel.embedAll(segments).content();
            if (embeddings.size() != batch.size()) {
                throw new IllegalStateException("Gemini returned an unexpected number of embeddings.");
            }
            for (int i = 0; i < batch.size(); i++) {
                DocumentChunk chunk = batch.get(i);
                embedded.add(new DocumentChunk(UUID.randomUUID(), chunk.documentId(), chunk.chunkIndex(),
                        chunk.sectionPath(), chunk.pageNumber(), chunk.content(), embeddings.get(i).vector(), null));
            }
        }
        return embedded;
    }
}
