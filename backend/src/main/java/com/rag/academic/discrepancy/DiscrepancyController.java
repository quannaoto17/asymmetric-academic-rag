package com.rag.academic.discrepancy;

import com.rag.academic.common.ResourceNotFoundException;
import com.rag.academic.course.CourseRepository;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/courses/{courseId}/discrepancies")
public class DiscrepancyController {

    private final CourseRepository courseRepository;
    private final DiscrepancyDetectionService detectionService;

    public DiscrepancyController(CourseRepository courseRepository, DiscrepancyDetectionService detectionService) {
        this.courseRepository = courseRepository;
        this.detectionService = detectionService;
    }

    @PostMapping("/detect")
    public List<DiscrepancyReport> detect(@PathVariable UUID courseId) {
        if (!courseRepository.existsById(courseId)) {
            throw new ResourceNotFoundException("Course not found: " + courseId);
        }
        return detectionService.detectDiscrepancies(courseId);
    }
}
