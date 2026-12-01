package com.rag.academic.qa;

import com.rag.academic.common.ResourceNotFoundException;
import com.rag.academic.course.CourseRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/courses/{courseId}/quiz")
public class QuizController {

    private final CourseRepository courseRepository;
    private final BilingualQaService qaService;

    public QuizController(CourseRepository courseRepository, BilingualQaService qaService) {
        this.courseRepository = courseRepository;
        this.qaService = qaService;
    }

    @PostMapping
    public List<QuizQuestion> generate(@PathVariable UUID courseId, @Valid @RequestBody GenerateQuizRequest request) {
        if (!courseRepository.existsById(courseId)) {
            throw new ResourceNotFoundException("Course not found: " + courseId);
        }
        return qaService.generateScopedQuiz(courseId, request.count());
    }

    public record GenerateQuizRequest(@Min(1) @Max(20) int count) {
    }
}
