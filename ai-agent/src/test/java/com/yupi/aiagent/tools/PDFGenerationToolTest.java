package com.yupi.aiagent.tools;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PDFGenerationToolTest {

    @Test
    void generatePDF() {
        PDFGenerationTool tool = new PDFGenerationTool();
        String filaeName = "TaBeti.pdf";
        String content = "This is a test PDF content.";
        String result = tool.generatePDF(filaeName, content);
        assertNotNull(result);
    }
}