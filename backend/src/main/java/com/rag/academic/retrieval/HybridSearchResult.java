package com.rag.academic.retrieval;

import com.rag.academic.document.DocumentRole;

import java.util.UUID;

public record HybridSearchResult(
        UUID chunkId,
        UUID documentId,
        String documentTitle,
        String fileName,
        DocumentRole role,
        String sectionPath,
        Integer pageNumber,
        String content,
        double rrfScore
) {
}
