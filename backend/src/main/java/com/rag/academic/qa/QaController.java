package com.rag.academic.qa;

import com.rag.academic.common.ResourceNotFoundException;
import com.rag.academic.course.CourseRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/courses/{courseId}/qa")
public class QaController {

    private final CourseRepository courseRepository;
    private final BilingualQaService qaService;

    public QaController(CourseRepository courseRepository, BilingualQaService qaService) {
        this.courseRepository = courseRepository;
        this.qaService = qaService;
    }

    @PostMapping
    public BilingualAnswer ask(@PathVariable UUID courseId, @Valid @RequestBody AskRequest request) {
        if (!courseRepository.existsById(courseId)) {
            throw new ResourceNotFoundException("Course not found: " + courseId);
        }
        return qaService.answerWithinScope(courseId, request.question());
    }

    public record AskRequest(
            @NotBlank(message = "Question is required.")
            @Size(max = 2000, message = "Question must be 2000 characters or fewer.")
            String question) {
    }
}
