package com.yupi.aiagent.rag;

import jakarta.annotation.Resource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
public class EmbeddingTest {

    private static final int EXPECTED_DIMENSION = 1536;

    @Resource
    private EmbeddingModel dashscopeEmbeddingModel;

    @Test
    @DisplayName("Embedding dimension should be 1536")
    void testEmbeddingDimensions() {
        float[] vector = dashscopeEmbeddingModel.embed("测试文本");
        assertThat(vector).hasSize(EXPECTED_DIMENSION);
    }

    @Test
    @DisplayName("Embedding dimension should be consistent across multiple calls")
    void testEmbeddingDimensionConsistency() {
        float[] vector1 = dashscopeEmbeddingModel.embed("第一段文本");
        float[] vector2 = dashscopeEmbeddingModel.embed("第二段文本");
        float[] vector3 = dashscopeEmbeddingModel.embed("第三段文本");

        assertThat(vector1).hasSize(EXPECTED_DIMENSION);
        assertThat(vector2).hasSize(EXPECTED_DIMENSION);
        assertThat(vector3).hasSize(EXPECTED_DIMENSION);
    }

    @Test
    @DisplayName("Embedding vector should not be zero vector")
    void testEmbeddingNotZeroVector() {
        float[] vector = dashscopeEmbeddingModel.embed("非零向量测试");

        boolean hasNonZero = false;
        for (float v : vector) {
            if (v != 0.0f) {
                hasNonZero = true;
                break;
            }
        }
        assertThat(hasNonZero).isTrue();
    }
}
