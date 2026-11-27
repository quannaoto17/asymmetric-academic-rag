package com.rag.academic.document;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.rag.academic.common.ResourceNotFoundException;
import com.rag.academic.course.CourseRepository;
import com.rag.academic.document.DocumentDto.DocumentResponse;
import com.rag.academic.ingest.IngestService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/courses/{courseId}/documents")
@Tag(name = "Documents", description = "PRIMARY and SECONDARY academic document management")
public class DocumentController {

    private final CourseRepository courseRepository;
    private final DocumentRepository documentRepository;
    private final IngestService ingestService;

    public DocumentController(CourseRepository courseRepository, DocumentRepository documentRepository, IngestService ingestService) {
        this.courseRepository = courseRepository;
        this.documentRepository = documentRepository;
        this.ingestService = ingestService;
    }

    @GetMapping
    @Operation(summary = "List documents belonging to a course")
    public List<DocumentResponse> listDocuments(@PathVariable UUID courseId) {
        if (!courseRepository.existsById(courseId)) {
            throw new ResourceNotFoundException("Course not found: " + courseId);
        }
        return documentRepository.findByCourseIdOrderByCreatedAtDesc(courseId)
                .stream()
                .map(DocumentResponse::from)
                .toList();
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Upload and ingest a course document")
    public ResponseEntity<DocumentResponse> uploadDocument(
            @PathVariable UUID courseId,
            @RequestParam(required = false) String title,
            @RequestParam DocumentRole role,
            @RequestPart("file") MultipartFile file) {
        var course = courseRepository.findById(courseId)
                .orElseThrow(() -> new ResourceNotFoundException("Course not found: " + courseId));
        if (file.isEmpty()) throw new IllegalArgumentException("The uploaded file is empty.");

        String fileName = safeFileName(file.getOriginalFilename());
        String documentTitle = title == null || title.isBlank() ? fileName : title.trim();
        if (documentTitle.length() > 255) throw new IllegalArgumentException("Document title must be 255 characters or fewer.");
        byte[] fileContent;
        try {
            fileContent = file.getBytes();
        } catch (java.io.IOException e) {
            throw new IllegalArgumentException("The uploaded file could not be read.", e);
        }
        Document document = documentRepository.saveAndFlush(new Document(course, documentTitle, fileName, role));
        Document ingested = ingestService.ingest(document.getId(), fileName, fileContent);
        return ResponseEntity.status(HttpStatus.CREATED).body(DocumentResponse.from(ingested));
    }

    private String safeFileName(String originalName) {
        if (originalName == null || originalName.isBlank()) throw new IllegalArgumentException("File name is required.");
        String normalized = originalName.replace('\\', '/');
        String name = normalized.substring(normalized.lastIndexOf('/') + 1);
        if (name.length() > 255) throw new IllegalArgumentException("File name must be 255 characters or fewer.");
        if (!(name.toLowerCase(Locale.ROOT).endsWith(".pdf") || name.toLowerCase(Locale.ROOT).endsWith(".pptx"))) {
            throw new IllegalArgumentException("Only PDF and PPTX files are supported.");
        }
        return name;
    }
}
