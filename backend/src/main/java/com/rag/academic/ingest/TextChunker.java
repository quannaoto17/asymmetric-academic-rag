package com.rag.academic.ingest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
public class TextChunker {

    private final int chunkSize;
    private final int overlap;

    public TextChunker(
            @Value("${rag.chunk-size:1200}") int chunkSize,
            @Value("${rag.chunk-overlap:160}") int overlap) {
        if (chunkSize < 200 || overlap < 0 || overlap >= chunkSize / 2) {
            throw new IllegalArgumentException("Chunk size must be at least 200 and overlap must be less than half the chunk size.");
        }
        this.chunkSize = chunkSize;
        this.overlap = overlap;
    }

    public List<DocumentChunk> chunk(List<ExtractedPage> pages, java.util.UUID documentId) {
        List<DocumentChunk> chunks = new ArrayList<>();
        for (ExtractedPage page : pages) {
            String text = page.text().replaceAll("[\\t\\x0B\\f\\r]+", " ")
                    .replaceAll(" +", " ").replaceAll("\\n{3,}", "\n\n").trim();
            int start = 0;
            while (start < text.length()) {
                int end = Math.min(start + chunkSize, text.length());
                if (end < text.length()) {
                    int boundary = Math.max(text.lastIndexOf("\n", end), text.lastIndexOf(". ", end));
                    if (boundary > start + (chunkSize * 2 / 3)) end = boundary + 1;
                }
                String content = text.substring(start, end).trim();
                if (!content.isBlank()) {
                    chunks.add(new DocumentChunk(null, documentId, chunks.size(), page.sectionPath(), page.pageNumber(),
                            content, null, null));
                }
                if (end >= text.length()) break;
                start = Math.max(start + 1, end - overlap);
                while (start < text.length() && Character.isWhitespace(text.charAt(start))) start++;
            }
        }
        if (chunks.isEmpty()) throw new IllegalArgumentException("No non-empty text chunks were produced from the document.");
        return chunks;
    }
}
