package com.yupi.aiagent.rag;

import jakarta.annotation.Resource;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@SpringBootTest
class DocumentRecallLatencyTest {

    @Resource
    private VectorStore loveAppVectorStore;

    private static final List<String> TEST_QUERIES = List.of(
            "分手后怎么挽回关系？",
            "表白被拒绝了怎么办？",
            "异地恋如何保持安全感？",
            "吵架后怎么有效沟通？",
            "如何判断对方是否真心？");

    @Test
    void testDocumentRecallLatency() {
        int warmupRounds = 3;
        int measureRounds = 30;
        int topK = 3;

        for (int i = 0; i < warmupRounds; i++) {
            runOneRound(topK);
        }

        List<Long> latencyList = new ArrayList<>();
        int totalQueryCount = measureRounds * TEST_QUERIES.size();
        int totalResultCount = 0;

        for (int i = 0; i < measureRounds; i++) {
            for (String query : TEST_QUERIES) {
                long startNs = System.nanoTime();
                List<Document> results = loveAppVectorStore.similaritySearch(
                        SearchRequest.builder()
                                .query(query)
                                .topK(topK)
                                .build());
                long elapsedMs = (System.nanoTime() - startNs) / 1_000_000;
                latencyList.add(elapsedMs);
                totalResultCount += (results == null ? 0 : results.size());
            }
        }

        Assertions.assertFalse(latencyList.isEmpty(), "latencyList should not be empty");

        latencyList.sort(Comparator.naturalOrder());
        double avgMs = latencyList.stream().mapToLong(Long::longValue).average().orElse(0.0);
        long p50 = percentile(latencyList, 50);
        long p95 = percentile(latencyList, 95);
        long p99 = percentile(latencyList, 99);
        long max = latencyList.get(latencyList.size() - 1);
        double avgResultCount = totalResultCount * 1.0 / totalQueryCount;

        System.out.println("========== Document Recall Latency Benchmark ==========");
        System.out.printf("Warmup rounds: %d, Measure rounds: %d, TopK: %d%n", warmupRounds, measureRounds, topK);
        System.out.printf("Total queries: %d%n", totalQueryCount);
        System.out.printf("Avg latency: %.2f ms%n", avgMs);
        System.out.printf("P50 latency: %d ms%n", p50);
        System.out.printf("P95 latency: %d ms%n", p95);
        System.out.printf("P99 latency: %d ms%n", p99);
        System.out.printf("Max latency: %d ms%n", max);
        System.out.printf("Avg recalled docs per query: %.2f%n", avgResultCount);
        System.out.println("=======================================================");

        Assertions.assertTrue(avgResultCount > 0, "No documents recalled, please check vector store data");
    }

    private void runOneRound(int topK) {
        for (String query : TEST_QUERIES) {
            loveAppVectorStore.similaritySearch(
                    SearchRequest.builder()
                            .query(query)
                            .topK(topK)
                            .build());
        }
    }

    private long percentile(List<Long> sortedLatencyList, int percentile) {
        int size = sortedLatencyList.size();
        int index = (int) Math.ceil((percentile / 100.0) * size) - 1;
        index = Math.max(0, Math.min(index, size - 1));
        return sortedLatencyList.get(index);
    }
}
