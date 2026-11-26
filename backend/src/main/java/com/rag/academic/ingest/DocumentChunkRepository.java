package com.rag.academic.ingest;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import com.rag.academic.document.DocumentRole;
import com.rag.academic.retrieval.HybridSearchResult;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Repository
public class DocumentChunkRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public DocumentChunkRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public void replaceDocumentChunks(UUID documentId, List<DocumentChunk> chunks) {
        deleteByDocumentId(documentId);
        String sql = """
                INSERT INTO document_chunks (id, document_id, chunk_index, section_path, page_number, content, embedding)
                VALUES (:id, :documentId, :chunkIndex, :sectionPath, :pageNumber, :content, CAST(:embedding AS vector))
                """;
        MapSqlParameterSource[] batch = chunks.stream().map(chunk -> new MapSqlParameterSource()
                .addValue("id", UUID.randomUUID())
                .addValue("documentId", documentId)
                .addValue("chunkIndex", chunk.chunkIndex())
                .addValue("sectionPath", chunk.sectionPath())
                .addValue("pageNumber", chunk.pageNumber())
                .addValue("content", chunk.content())
                .addValue("embedding", toPgVector(chunk.embedding()))).toArray(MapSqlParameterSource[]::new);
        jdbc.batchUpdate(sql, batch);
    }

    public void deleteByDocumentId(UUID documentId) {
        jdbc.update("DELETE FROM document_chunks WHERE document_id = :documentId",
                new MapSqlParameterSource("documentId", documentId));
    }

    public List<HybridSearchResult> hybridSearch(
            UUID courseId, String query, DocumentRole role, float[] queryVector, int topK) {
        String roleClause = role == null ? "" : " AND d.role = :role";
        String sql = """
                WITH vector_ranked AS (
                    SELECT c.id AS chunk_id, c.document_id, d.title AS document_title, d.file_name,
                           d.role, c.section_path, c.page_number, c.content,
                           ROW_NUMBER() OVER (ORDER BY c.embedding <=> CAST(:embedding AS vector)) AS rank
                    FROM document_chunks c
                    JOIN documents d ON d.id = c.document_id
                    WHERE d.course_id = :courseId AND c.embedding IS NOT NULL
                    """ + roleClause + """
                    ORDER BY c.embedding <=> CAST(:embedding AS vector)
                    LIMIT :candidateLimit
                ), text_ranked AS (
                    SELECT c.id AS chunk_id, c.document_id, d.title AS document_title, d.file_name,
                           d.role, c.section_path, c.page_number, c.content,
                           ROW_NUMBER() OVER (ORDER BY ts_rank_cd(c.search_vector, websearch_to_tsquery('simple', :query)) DESC) AS rank
                    FROM document_chunks c
                    JOIN documents d ON d.id = c.document_id
                    WHERE d.course_id = :courseId
                      AND c.search_vector @@ websearch_to_tsquery('simple', :query)
                    """ + roleClause + """
                    ORDER BY ts_rank_cd(c.search_vector, websearch_to_tsquery('simple', :query)) DESC
                    LIMIT :candidateLimit
                ), candidates AS (
                    SELECT * FROM vector_ranked
                    UNION ALL
                    SELECT * FROM text_ranked
                ), fused AS (
                    SELECT chunk_id, document_id, document_title, file_name, role, section_path, page_number, content,
                           SUM(1.0 / (60 + rank)) AS rrf_score
                    FROM candidates
                    GROUP BY chunk_id, document_id, document_title, file_name, role, section_path, page_number, content
                )
                SELECT chunk_id, document_id, document_title, file_name, role, section_path, page_number, content, rrf_score
                FROM fused
                ORDER BY rrf_score DESC
                LIMIT :topK
                """;

        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("courseId", courseId)
                .addValue("query", query)
                .addValue("embedding", toPgVector(queryVector))
                .addValue("candidateLimit", Math.max(topK * 4, 20))
                .addValue("topK", topK);
        if (role != null) parameters.addValue("role", role.name());
        return jdbc.query(sql, parameters, (rs, rowNum) -> new HybridSearchResult(
                rs.getObject("chunk_id", UUID.class),
                rs.getObject("document_id", UUID.class),
                rs.getString("document_title"),
                rs.getString("file_name"),
                DocumentRole.valueOf(rs.getString("role")),
                rs.getString("section_path"),
                (Integer) rs.getObject("page_number"),
                rs.getString("content"),
                rs.getDouble("rrf_score")));
    }

    public List<HybridSearchResult> findCourseChunks(UUID courseId, DocumentRole role, int limit) {
        return jdbc.query("""
                SELECT c.id AS chunk_id, c.document_id, d.title AS document_title, d.file_name,
                       d.role, c.section_path, c.page_number, c.content, 0.0 AS rrf_score
                FROM document_chunks c
                JOIN documents d ON d.id = c.document_id
                WHERE d.course_id = :courseId AND d.role = :role
                ORDER BY d.created_at, c.document_id, c.chunk_index
                LIMIT :limit
                """, new MapSqlParameterSource()
                .addValue("courseId", courseId)
                .addValue("role", role.name())
                .addValue("limit", limit), (rs, rowNum) -> new HybridSearchResult(
                rs.getObject("chunk_id", UUID.class),
                rs.getObject("document_id", UUID.class),
                rs.getString("document_title"),
                rs.getString("file_name"),
                DocumentRole.valueOf(rs.getString("role")),
                rs.getString("section_path"),
                (Integer) rs.getObject("page_number"),
                rs.getString("content"),
                rs.getDouble("rrf_score")));
    }

    private String toPgVector(float[] vector) {
        if (vector == null || vector.length != 768) {
            throw new IllegalArgumentException("Expected a 768-dimensional Gemini embedding.");
        }
        StringBuilder value = new StringBuilder("[");
        for (int i = 0; i < vector.length; i++) {
            if (i > 0) value.append(',');
            value.append(vector[i]);
        }
        return value.append(']').toString();
    }
}
