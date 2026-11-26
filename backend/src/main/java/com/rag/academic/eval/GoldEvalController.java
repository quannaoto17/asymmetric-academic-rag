package com.rag.academic.eval;

import com.rag.academic.common.ResourceNotFoundException;
import com.rag.academic.course.CourseRepository;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/courses/{courseId}/evaluation/retrieval")
public class GoldEvalController {

    private final CourseRepository courseRepository;
    private final GoldEvalService goldEvalService;

    public GoldEvalController(CourseRepository courseRepository, GoldEvalService goldEvalService) {
        this.courseRepository = courseRepository;
        this.goldEvalService = goldEvalService;
    }

    @PostMapping
    public GoldRetrievalEvaluation evaluate(@PathVariable UUID courseId,
                                           @RequestParam(defaultValue = "6") int topK) {
        if (!courseRepository.existsById(courseId)) {
            throw new ResourceNotFoundException("Course not found: " + courseId);
        }
        return goldEvalService.evaluateRetrieval(courseId, topK);
    }
}
