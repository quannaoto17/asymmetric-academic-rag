# Asymmetric Academic RAG Platform

Hệ thống **Asymmetric Academic RAG** hỗ trợ sinh viên IT đối chiếu tài liệu **CHÍNH (`PRIMARY` - Slide bài giảng, Đề cương)** với tài liệu **PHỤ (`SECONDARY` - Sách giáo trình tiếng Anh)**, phát hiện sai lệch kiến thức hoặc lược bỏ điều kiện biên, giải đáp song ngữ Anh–Việt (khóa thuật ngữ gốc) và sinh bộ câu hỏi ôn tập bám sát phạm vi bài giảng.

## Kiến trúc & Tech Stack

- **Backend:** Java 21 (Virtual Threads), Spring Boot 3.4+, Maven, Springdoc OpenAPI (`/v3/api-docs`), Flyway
- **AI & Orchestration:** LangChain4j (`langchain4j-spring-boot-starter`, `langchain4j-google-ai-gemini`, `langchain4j-pgvector`)
  - Embedding: `gemini-embedding-001` (768 dimensions)
  - Chat model default: `gemini-3.1-flash-lite` (temperature `0.2`, configurable with `GEMINI_CHAT_MODEL`)
- **Document Parsing:** Apache POI (`.pptx`), Apache PDFBox (`.pdf`), tùy chọn `docling-serve` (Docker profile `docling`)
- **Database:** PostgreSQL 16 + `pgvector` (HNSW vector cosine + Full-Text `tsvector` + RRF)
- **Frontend:** Next.js 15 (App Router), TypeScript, Tailwind CSS, `shadcn/ui`, `openapi-typescript` + `openapi-fetch`
- **CI/CD & Testing:** Docker Compose, GitHub Actions, Testcontainers (`pgvector/pgvector:pg16`)

## Cấu trúc Monorepo

```text
.
├── .github/                  # GitHub Actions CI workflows & PR template
├── backend/                  # Spring Boot 3.4 + LangChain4j + Flyway + Testcontainers
├── frontend/                 # Next.js 15 App Router + shadcn/ui + OpenAPI typed client
├── eval/                     # Bộ dữ liệu đánh giá (gold/) và kết quả (results/)
├── docker/postgres/          # Script khởi tạo pgvector
├── docker-compose.yml        # Cụm dịch vụ dev (postgres, backend, frontend, profile docling)
└── .env.example              # Biến môi trường mẫu
```

## Khởi chạy nhanh với Docker Compose

1. Tạo file `.env` từ mẫu:
   ```bash
   cp .env.example .env
   ```
   Cập nhật `GEMINI_API_KEY` trong `.env` nếu sử dụng các tính năng LLM/Embedding thực tế.

2. Khởi chạy toàn bộ cụm dịch vụ:
   ```bash
   docker compose up --build -d
   ```
   Kiểm tra với profile `docling` (tùy chọn):
   ```bash
   docker compose --profile docling up --build -d
   ```

3. Truy cập các dịch vụ:
   - Frontend: `http://localhost:3000`
   - Backend Health: `http://localhost:8080/api/v1/health`
   - Swagger UI: `http://localhost:8080/swagger-ui.html`
   - OpenAPI Spec: `http://localhost:8080/v3/api-docs`

## Phát triển cục bộ (Local Development)

### Gemini model benchmark

Configure `GEMINI_API_KEY`, then run the 20 Vietnamese prompts against the two configured models (40 model calls total):

```powershell
$env:GEMINI_API_KEY = (Select-String -Path .env -Pattern '^GEMINI_API_KEY=(.+)$').Matches.Groups[1].Value
$env:GEMINI_COMPARISON_ENABLED = 'true'
$env:GEMINI_COMPARISON_MODELS = 'gemini-3.1-flash-lite,gemini-3.5-flash-lite'
$env:SPRING_MAIN_WEB_APPLICATION_TYPE = 'none'
mvn -f backend/pom.xml '-Dspring-boot.run.main-class=com.rag.academic.eval.GeminiBenchmarkApplication' spring-boot:run
```

The runner does not require PostgreSQL and writes the results to [`docs/gemini-model-comparison.md`](docs/gemini-model-comparison.md). It records response quality inputs, latency, token use, valid JSON, and observed quota/rate-limit errors. The chosen chat default is `gemini-3.1-flash-lite`; exact project quota limits must be checked in Google AI Studio or Google Cloud.

### Backend
Yêu cầu JDK 21 và Docker (cho Testcontainers):
```bash
cd backend
./mvnw -B verify
./mvnw spring-boot:run
```

### RAG API

Sau khi tạo course và chạy backend với PostgreSQL/pgvector, tải tài liệu `PRIMARY` hoặc `SECONDARY`; ingest đồng bộ sẽ parse PDF/PPTX, chia chunk, gọi Gemini Embedding rồi lưu vector:

```bash
curl -X POST "http://localhost:8080/api/v1/courses/$COURSE_ID/documents?role=PRIMARY" \
  -F "title=Lecture 1" -F "file=@lecture-1.pdf"
```

Các endpoint RAG:

- `POST /api/v1/courses/{courseId}/qa` với `{"question":"..."}`: trả lời Việt–Anh dựa trên PRIMARY, có citation; SECONDARY chỉ bổ sung và không thay PRIMARY.
- `POST /api/v1/courses/{courseId}/quiz` với `{"count":5}`: sinh câu hỏi trắc nghiệm chỉ từ PRIMARY.
- `POST /api/v1/courses/{courseId}/alignment`: tìm các đoạn sách SECONDARY khớp với từng đoạn PRIMARY.
- `POST /api/v1/courses/{courseId}/discrepancies/detect`: phân tích các cặp nội dung PRIMARY/SECONDARY để phát hiện sai lệch.
- `POST /api/v1/courses/{courseId}/evaluation/retrieval?topK=6`: đo Recall@K và MRR cho tập gold trong `backend/src/main/resources/eval/gold-eval-cases.json`.

Chỉ nhận PDF có text và PPTX. PDF scan cần OCR trước; ingest hiện chạy đồng bộ và giới hạn upload mặc định 25 MB. Cấu hình chunk/retrieval và giới hạn phân tích discrepancy/alignment nằm dưới `rag` trong `application.yml`.

Gold dataset hiện để rỗng để tránh tạo nhãn chuẩn giả. Thêm từng case với `id`, `question`, `expectedPrimarySections`, `expectedSecondarySections` và `expectsDiscrepancy`; section mong đợi cần khớp/bao hàm với section path được trích xuất từ tài liệu đã ingest. Endpoint hiện chỉ tính retrieval Recall@K/MRR; chưa chấm `expectsDiscrepancy` hoặc độ faithfulness của câu trả lời.

### Frontend
Yêu cầu Node.js 20+:
```bash
cd frontend
npm ci
npm run lint
npx tsc --noEmit
npm run build
npm run dev
```

Đồng bộ TypeScript API client từ OpenAPI của Backend (khi Backend đang chạy ở `localhost:8080`):
```bash
cd frontend
npm run generate:api
```

## Quy ước Git & Pull Request

- Nhánh `main` được bảo vệ (**Protected**): không push trực tiếp lên `main`.
- Tạo nhánh mới từ `main` theo quy ước: `feat/<ten-tinh-nang>`, `fix/<ten-loi>`, `chore/<cau-hinh>`.
- Mở Pull Request về `main` và đảm bảo cả `Backend CI` (`build-and-test`) và `Frontend CI` (`lint-and-build`) đều đạt trước khi merge.
