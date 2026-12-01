package com.rag.academic.align;

import com.rag.academic.common.ResourceNotFoundException;
import com.rag.academic.course.CourseRepository;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/courses/{courseId}/alignment")
public class MaterialAlignmentController {

    private final CourseRepository courseRepository;
    private final SlideBookAlignmentService alignmentService;

    public MaterialAlignmentController(CourseRepository courseRepository, SlideBookAlignmentService alignmentService) {
        this.courseRepository = courseRepository;
        this.alignmentService = alignmentService;
    }

    @PostMapping
    public List<SlideAlignmentResult> align(@PathVariable UUID courseId) {
        if (!courseRepository.existsById(courseId)) {
            throw new ResourceNotFoundException("Course not found: " + courseId);
        }
        return alignmentService.alignCourseMaterials(courseId);
    }
}
