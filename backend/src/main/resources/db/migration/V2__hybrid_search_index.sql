ALTER TABLE document_chunks
    ADD COLUMN search_vector tsvector
    GENERATED ALWAYS AS (to_tsvector('simple', content)) STORED;

CREATE INDEX idx_document_chunks_search_vector
    ON document_chunks USING GIN (search_vector);

ALTER TABLE document_chunks
    ADD CONSTRAINT uq_document_chunks_document_index UNIQUE (document_id, chunk_index);
