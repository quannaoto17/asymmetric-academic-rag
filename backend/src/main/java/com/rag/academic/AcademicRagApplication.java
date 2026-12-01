package com.rag.academic;

import com.rag.academic.course.Course;
import com.rag.academic.document.Document;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;

@SpringBootApplication
@EntityScan(basePackageClasses = {Course.class, Document.class})
public class AcademicRagApplication {

    public static void main(String[] args) {
        SpringApplication.run(AcademicRagApplication.class, args);
    }
}
