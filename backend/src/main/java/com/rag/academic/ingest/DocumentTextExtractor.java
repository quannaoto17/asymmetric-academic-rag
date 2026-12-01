package com.rag.academic.ingest;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFShape;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.apache.poi.xslf.usermodel.XSLFTextShape;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Component
public class DocumentTextExtractor {

    public List<ExtractedPage> extract(String fileName, byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            throw new IllegalArgumentException("The uploaded file is empty.");
        }
        String lowerName = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
        try {
            if (lowerName.endsWith(".pdf")) return extractPdf(bytes);
            if (lowerName.endsWith(".pptx")) return extractPowerPoint(bytes);
        } catch (IOException e) {
            throw new IllegalArgumentException("The document could not be parsed. Verify that it is a valid PDF or PPTX file.", e);
        }
        throw new IllegalArgumentException("Only PDF and PPTX files are supported.");
    }

    private List<ExtractedPage> extractPdf(byte[] bytes) throws IOException {
        List<ExtractedPage> pages = new ArrayList<>();
        try (PDDocument document = Loader.loadPDF(bytes)) {
            PDFTextStripper stripper = new PDFTextStripper();
            for (int page = 1; page <= document.getNumberOfPages(); page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                String text = stripper.getText(document).trim();
                if (!text.isBlank()) pages.add(new ExtractedPage(page, "Page " + page, text));
            }
        }
        return requireText(pages);
    }

    private List<ExtractedPage> extractPowerPoint(byte[] bytes) throws IOException {
        List<ExtractedPage> slides = new ArrayList<>();
        try (XMLSlideShow show = new XMLSlideShow(new ByteArrayInputStream(bytes))) {
            int index = 0;
            for (XSLFSlide slide : show.getSlides()) {
                index++;
                List<String> blocks = new ArrayList<>();
                for (XSLFShape shape : slide.getShapes()) {
                    if (shape instanceof XSLFTextShape textShape && !textShape.getText().isBlank()) {
                        blocks.add(textShape.getText().trim());
                    }
                }
                String text = String.join("\n", blocks).trim();
                if (!text.isBlank()) {
                    String title = blocks.isEmpty() ? "" : blocks.getFirst().lines().findFirst().orElse("");
                    slides.add(new ExtractedPage(index, "Slide " + index + (title.isBlank() ? "" : ": " + title), text));
                }
            }
        }
        return requireText(slides);
    }

    private List<ExtractedPage> requireText(List<ExtractedPage> extracted) {
        if (extracted.isEmpty()) {
            throw new IllegalArgumentException("No extractable text was found. Scanned PDFs require OCR before ingestion.");
        }
        return extracted;
    }
}
