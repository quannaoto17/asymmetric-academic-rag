# Agent notes: Asymmetric Academic RAG

This file is the durable project map for future coding sessions. Update it when architecture, commands, or important implementation decisions change.

## Product purpose

Spring Boot backend for an asymmetric academic RAG system. `PRIMARY` material (lecture slides/syllabus) defines course scope and is authoritative. `SECONDARY` material (textbooks/reference material) may explain or contextualize PRIMARY content but must never silently override it. Answers and discrepancy findings must cite source chunks.

## Repository layout

- `backend/`: Java 21, Spring Boot 3.4.3, Maven.
- `backend/src/main/java/com/rag/academic/`: feature packages `course`, `document`, `ingest`, `retrieval`, `qa`, `discrepancy`, `align`, `eval`, `common`.
- `backend/src/main/resources/application.yml`: Spring, datasource, Gemini model properties.
- `backend/src/main/resources/db/migration/`: Flyway SQL migrations.
- `frontend/`: Next.js application.
- `eval/`: evaluation data/results.
- `docs/gemini-model-comparison.md`: T-008 Gemini benchmark; selected chat default is `gemini-3.1-flash-lite`.
- `.env`: local secrets; never print or commit secret values. `.env.example` is safe to edit.

## Backend architecture and current decisions

- Spring Boot services/controllers use constructor injection; DTOs are Java records where practical.
- `AcademicRagApplication` explicitly scans the JPA entity packages (`Course`, `Document`) and repository package (`CourseRepository`) using `@EntityScan` and `@EnableJpaRepositories`; preserve these when moving the application entry point or domain packages.
- LangChain4j version is `1.23.0-beta33` because that is the aligned version published for the starter, Gemini, and pgvector artifacts used by this project. The chat model is configurable and defaults to `gemini-3.1-flash-lite`.
- Gemini chat and embeddings are declared in `common/GeminiConfig.java`. The document embedding task is `RETRIEVAL_DOCUMENT`; query embeddings use `RETRIEVAL_QUERY`.
- Both embedding models are wrapped by `common/RateLimitedEmbeddingModel.java`. `GEMINI_EMBEDDING_RATE_LIMIT_ITEMS_PER_MINUTE` defaults to 60 and charges a permit per input item, so `embedAll` batches are paced according to their number of segments. The limiter is process-local (shared between document and query embedding beans in one JVM); multiple replicas need a distributed limiter to enforce a project-wide quota. It paces requests but does not queue/persist ingestion jobs.
- Embeddings are 768-dimensional (`gemini-embedding-001`) and must stay in sync with PostgreSQL `vector(768)`.
- PostgreSQL/pgvector is the persistence/retrieval store. Documents and courses use JPA; chunk/vector operations may use JDBC/native SQL for pgvector and hybrid ranking.
- Current schema: `courses`, `documents`, `document_chunks`; documents have `PRIMARY`/`SECONDARY` role and `PENDING`/`PROCESSING`/`COMPLETED`/`FAILED` status. Chunk metadata includes index, section, page, content, embedding.
- PDFBox parses text PDFs; Apache POI parses PPTX. `DocumentTextExtractor` preserves page/slide number and a section label in `ExtractedPage`; `TextChunker` chunks within those page/slide boundaries (default 1200 chars, 160 overlap).
- `IngestService` coordinates status transitions and batch embedding. `DocumentChunkRepository` stores/replaces chunks using JDBC and PostgreSQL vector casts; it asserts 768 dimensions. Do not hold a transaction open around Gemini calls.
- Flyway `V2__hybrid_search_index.sql` adds a generated simple-config `tsvector`, GIN index, and unique `(document_id, chunk_index)` constraint. `HybridSearchService` embeds each query using `RETRIEVAL_QUERY`; `DocumentChunkRepository.hybridSearch` runs vector and lexical candidate queries, fuses ranks with RRF, and scopes every query to course and optional role.
- `BilingualQaService` searches PRIMARY and SECONDARY separately with one query embedding. `RagAnswerAiService` returns a typed draft; the service validates cited source IDs against actual retrieved chunks and requires a PRIMARY citation. No PRIMARY evidence means Vietnamese/English abstention with `withinLectureScope=false`.
- Quiz generation only retrieves PRIMARY and validates exactly four options, answer index, explanation, and source ID before returning a question.
- `SlideBookAlignmentService` aligns each PRIMARY chunk to top SECONDARY hybrid-search results. Its `confidenceScore` is a score relative to the best retrieved match, not a calibrated probability.
- `DiscrepancyDetectionService` checks a configurable bounded number of PRIMARY chunks against top SECONDARY evidence using typed `DiscrepancyAiService` output; unknown source IDs/types are discarded.
- All current routes are listed below. No controller has authentication/authorization configured yet; do not assume these routes are protected.
- Retrieval evaluation uses `GoldEvalService` and classpath `eval/gold-eval-cases.json`; the repository ships an empty array until real course-specific gold labels are curated. The endpoint returns PRIMARY/SECONDARY Recall@K and MRR.
- OCR is not implemented: scanned PDFs with no extractable text fail with a clear message. Original files are not stored; extracted content and embeddings are stored in `document_chunks`.
- Gemini benchmark entry point is `com.rag.benchmark.GeminiBenchmarkApplication`, deliberately outside `com.rag.academic` component-scan root. It excludes the production database; keep the production main class explicit in `spring-boot-maven-plugin` and keep this benchmark app outside the main scan root so its JPA/Flyway exclusions cannot affect backend startup.
- `@AiService` is already used successfully for a record-returning Gemini integration test. Keep provider calls behind services and avoid logging API keys or document contents by default.

## Current implementation status (2026-11-25)

- Implemented: course/document metadata; PDF/PPTX text extraction, chunking, Gemini embeddings and pgvector persistence; vector+FTS/RRF retrieval; bilingual grounded QA; scoped quiz generation; PRIMARY/SECONDARY alignment and discrepancy endpoint; T-008 benchmark/report.
- Still incomplete: curated non-empty gold data and answer-faithfulness metrics (retrieval Recall@K/MRR service exists), delete/re-ingest lifecycle API, OCR for scans, asynchronous ingestion for large documents, finer security/rate limiting, and automated end-to-end tests against pgvector/Gemini.
- Check current code before treating this list as current; update this file whenever implementation changes.

## API and correctness invariants

- Every retrieval query is scoped by `course_id`; role filters are explicit.
- Chunk/vector writes and search use JDBC because pgvector SQL requires native vector casts; JPA remains for Course/Document metadata.
- If no useful PRIMARY evidence exists, QA must abstain and set `withinLectureScope=false`.
- Secondary evidence may supplement an answer only when primary evidence establishes lecture scope.
- Citation identifiers must be generated from retrieved chunks/documents, never invented by the model.
- Preserve page/slide and section metadata from extraction through retrieval and response.
- Upload and model calls have configurable size/time/retry limits; do not keep a database transaction open across remote Gemini calls.
- Embedding calls are paced at a conservative configurable item-per-minute rate. The embedding provider can also retry internally; avoid raising retry counts without backoff/quota review.
- Upload currently processes synchronously; don't raise file/chunk limits without adding asynchronous jobs and durable progress tracking.
- Simple-config full-text search is intentionally language-neutral; consider Vietnamese-aware tokenization if evaluation shows lexical recall problems.
- Schema changes go into a new Flyway migration; don't rewrite an already-applied migration.

## Current HTTP API

Base URL defaults to `http://localhost:8080`. Responses use JSON unless the upload route says multipart. `{courseId}` is a UUID. Course-scoped routes return 404 when the course does not exist. Validation/invalid parameters generally return 400; duplicate course code returns 400 through `IllegalArgumentException`.

| Method | Path | Request | Response / behavior |
|---|---|---|---|
| `GET` | `/api/v1/health` | None | `{status,database,timestamp}`; executes `SELECT 1`, returns 503 when DB is unavailable. |
| `GET` | `/api/v1/courses` | None | `CourseResponse[]`, newest first. |
| `POST` | `/api/v1/courses` | JSON `{code,name,description}`; code/name required, max 50/255 chars. | 201 `CourseResponse`; code is trimmed and uppercased. |
| `GET` | `/api/v1/courses/{courseId}` | Path UUID. | `CourseResponse`. |
| `GET` | `/api/v1/courses/{courseId}/documents` | Path UUID. | `DocumentResponse[]` newest first. |
| `POST` | `/api/v1/courses/{courseId}/documents?role=PRIMARY` | `multipart/form-data`: required `file` (PDF/PPTX), optional `title`; `role` query is required and accepts `PRIMARY` or `SECONDARY`. | 201 `DocumentResponse`; synchronously parses, chunks, embeds and indexes the file. Default file limit is 25 MB. |
| `POST` | `/api/v1/courses/{courseId}/qa` | JSON `{question}`; required, max 2000 chars. | `BilingualAnswer`: `question`, `answerVi`, `answerEn`, `lockedEnglishTerms`, `primaryCitations`, `secondaryCitations`, `withinLectureScope`. Abstains if no PRIMARY support. |
| `POST` | `/api/v1/courses/{courseId}/quiz` | JSON `{count}`; integer 1–20. | `QuizQuestion[]`: Vietnamese question, four options, correct option index, explanation, PRIMARY source reference. |
| `POST` | `/api/v1/courses/{courseId}/alignment` | No body. | `SlideAlignmentResult[]`, each PRIMARY chunk with ranked SECONDARY section matches. |
| `POST` | `/api/v1/courses/{courseId}/discrepancies/detect` | No body. | `DiscrepancyReport[]`; scans up to configured PRIMARY chunk limit and is synchronous/model-call intensive. |
| `POST` | `/api/v1/courses/{courseId}/evaluation/retrieval?topK=6` | Optional query `topK` (1–20, default 6); no body. | `GoldRetrievalEvaluation`: case count, PRIMARY/SECONDARY Recall@K and MRR, per-case metrics. Requires a non-empty classpath gold dataset. |

There are no current document-delete/re-ingest endpoints, general-purpose raw search endpoint, async job/status endpoint, auth endpoints, or OCR endpoint. `GET /v3/api-docs` and `/swagger-ui.html` are provided by springdoc.

## Useful commands

- Prerequisites: JDK 21, Maven (or `./mvnw` if wrapper is present), Docker Compose, and a Gemini API key in the repository-root `.env` file. Never paste or print the key in logs/chat.
- Start PostgreSQL/pgvector only: `docker compose up -d postgres`; check logs with `docker compose logs -f postgres`; stop it with `docker compose stop postgres`.
- **PowerShell, backend** (run from repo root; PostgreSQL must be up):
  ```powershell
  $env:GEMINI_API_KEY = (Select-String -Path .env -Pattern '^GEMINI_API_KEY=(.+)$').Matches.Groups[1].Value
  mvn -f backend/pom.xml spring-boot:run
  ```
  Spring does not load the root `.env` automatically. Set `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, and `SPRING_DATASOURCE_PASSWORD` in the shell if they differ from the defaults. Flyway migrations run at startup.
- **PowerShell, frontend** (open a second terminal at repo root; run `npm ci` once if dependencies are not installed):
  ```powershell
  Set-Location frontend
  npm run dev
  ```
  Open `http://localhost:3000`; the API test console is at `http://localhost:3000/api-test`. Configure `NEXT_PUBLIC_API_BASE_URL` before `npm run dev` if the backend is not at `http://localhost:8080`.
- **Start full stack with Docker Compose:** `docker compose up --build -d`; follow logs with `docker compose logs -f backend frontend`; stop with `docker compose down` (keeps the named database volume; use `docker compose down -v` only when intentionally deleting local DB data).
- Compile/package backend without executing tests: `mvn -f backend/pom.xml -DskipTests package`.
- API base URL defaults to `http://localhost:8080`; Swagger UI: `http://localhost:8080/swagger-ui.html`; OpenAPI JSON: `http://localhost:8080/v3/api-docs`.
- The `/api-test` page is a browser-based manual API console for health, course list/create, document list/upload, QA, quiz, alignment, discrepancy detection, and retrieval evaluation. It displays HTTP status, elapsed time, and response JSON; a selected/created course UUID is saved in localStorage.
- Minimal PowerShell API smoke flow (run after PostgreSQL and backend are ready):
  ```powershell
  $base = 'http://localhost:8080'
  Invoke-RestMethod "$base/api/v1/health"
  $course = Invoke-RestMethod -Method Post -Uri "$base/api/v1/courses" -ContentType 'application/json' -Body (@{ code = "DEMO$(Get-Date -Format 'HHmmss')"; name = 'Demo RAG'; description = 'API smoke test' } | ConvertTo-Json)
  $courseId = $course.id
  Invoke-RestMethod "$base/api/v1/courses/$courseId"
  Invoke-RestMethod "$base/api/v1/courses/$courseId/documents"
  ```
  Course response field `id` is the UUID used by later routes. Course listing: `GET /api/v1/courses`. Document upload requires a real text-based PDF/PPTX and calls Gemini embeddings; example with curl: `curl.exe -X POST "http://localhost:8080/api/v1/courses/$COURSE_ID/documents?role=PRIMARY" -F "title=Lecture 1" -F "file=@lecture-1.pdf"`. PowerShell alternative: `Invoke-RestMethod -Method Post -Uri "$base/api/v1/courses/$courseId/documents?role=PRIMARY" -Form @{ title='Lecture 1'; file=Get-Item '.\lecture-1.pdf' }` (PowerShell 7+).
- After uploading at least one PRIMARY document, QA example: `Invoke-RestMethod -Method Post -Uri "$base/api/v1/courses/$courseId/qa" -ContentType 'application/json' -Body (@{ question = 'Hãy tóm tắt nội dung bài giảng.' } | ConvertTo-Json)`. Other useful routes: `POST /api/v1/courses/{courseId}/quiz` body `{"count":3}`; `POST /api/v1/courses/{courseId}/alignment`; `POST /api/v1/courses/{courseId}/discrepancies/detect`; `POST /api/v1/courses/{courseId}/evaluation/retrieval?topK=6`.
- These HTTP requests are manual smoke checks, not an automated test suite. Avoid upload/AI routes if validating only the HTTP shell because they require a valid Gemini key, available embedding quota, PostgreSQL data, and can consume quota.
- Run Gemini benchmark: set `GEMINI_API_KEY`, `GEMINI_COMPARISON_ENABLED=true`, then run `mvn -f backend/pom.xml '-Dspring-boot.run.main-class=com.rag.benchmark.GeminiBenchmarkApplication' spring-boot:run`; benchmark does not need PostgreSQL.
- API key can be loaded from local `.env` into the process environment for a command, but never echo its value.

## Ongoing work log

- 2026-11-25: Implemented synchronous PDF/PPTX ingest, per-page/slide chunking, 768-dim batched Gemini embeddings, JDBC pgvector persistence, generated tsvector/GIN index, hybrid vector+lexical RRF search, grounded bilingual Q&A, citations, scoped quiz, PRIMARY/SECONDARY alignment and discrepancy analysis, plus retrieval Recall@K/MRR evaluation infrastructure. Added endpoints and README usage. Package compilation succeeded with tests skipped; no live PostgreSQL migration or RAG end-to-end test was run in this environment.
