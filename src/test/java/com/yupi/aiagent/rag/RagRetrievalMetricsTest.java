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
import java.util.Locale;
import java.util.Map;

@SpringBootTest
class RagRetrievalMetricsTest {

    @Resource
    private VectorStore loveAppVectorStore;

    private static final int TOP_K = 5;
    private static final int MAX_GAIN_PER_DOC = 3;

    private static final List<QueryCase> QUERY_CASES = List.of(
            new QueryCase("分手后很痛苦，怎么走出来？", "单身", List.of("分手", "失恋", "放下"), 3),
            new QueryCase("我想跟喜欢的人表白，有什么建议？", "单身", List.of("表白", "喜欢", "追求"), 3),
            new QueryCase("恋爱中经常吵架该怎么沟通？", "恋爱", List.of("吵架", "沟通", "矛盾"), 3),
            new QueryCase("结婚后婆媳关系处理不好怎么办？", "已婚", List.of("婆媳", "家庭", "婚后"), 3),
            new QueryCase("异地恋没有安全感怎么办？", "恋爱", List.of("异地", "安全感", "信任"), 3));

    @Test
    void evaluateRagRetrievalMetrics() {
        List<Double> hitList = new ArrayList<>();
        List<Double> reciprocalRankList = new ArrayList<>();
        List<Double> ndcgList = new ArrayList<>();
        List<Double> precisionAtKList = new ArrayList<>();
        List<Double> recallAtKList = new ArrayList<>();
        List<Double> contextRelevanceList = new ArrayList<>();
        List<Double> answerRelevanceList = new ArrayList<>();
        List<Double> faithfulnessList = new ArrayList<>();

        for (QueryCase queryCase : QUERY_CASES) {
            List<Document> results = loveAppVectorStore.similaritySearch(
                    SearchRequest.builder()
                            .query(queryCase.query())
                            .topK(TOP_K)
                            .build());
            Assertions.assertNotNull(results, "retrieval results should not be null");

            List<Integer> gains = new ArrayList<>();
            for (Document document : results) {
                gains.add(computeGain(document, queryCase));
            }

            int relevantCount = (int) gains.stream().filter(gain -> gain > 0).count();
            String synthesizedAnswer = synthesizeAnswerFromContext(results);

            hitList.add(hasRelevant(gains) ? 1.0 : 0.0);
            reciprocalRankList.add(computeReciprocalRank(gains));
            ndcgList.add(computeNdcg(gains));
            precisionAtKList.add(computePrecisionAtK(relevantCount, TOP_K));
            recallAtKList.add(computeRecallAtK(relevantCount, queryCase.expectedRelevantCount()));
            contextRelevanceList.add(computeContextRelevance(gains));
            answerRelevanceList.add(computeAnswerRelevance(synthesizedAnswer, queryCase.expectedKeywords()));
            faithfulnessList.add(computeFaithfulness(synthesizedAnswer, results));
        }

        double hitRateAtK = hitList.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
        double mrrAtK = reciprocalRankList.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
        double ndcgAtK = ndcgList.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
        double precisionAtK = precisionAtKList.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
        double recallAtK = recallAtKList.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
        double cr = contextRelevanceList.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
        double ar = answerRelevanceList.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
        double faithfulness = faithfulnessList.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);

        System.out.println("================ RAG Retrieval Metrics ================");
        System.out.printf(Locale.ROOT, "Queries: %d, TopK: %d%n", QUERY_CASES.size(), TOP_K);
        System.out.printf(Locale.ROOT, "HitRate@%d: %.4f%n", TOP_K, hitRateAtK);
        System.out.printf(Locale.ROOT, "Precision@%d: %.4f%n", TOP_K, precisionAtK);
        System.out.printf(Locale.ROOT, "Recall@%d: %.4f%n", TOP_K, recallAtK);
        System.out.printf(Locale.ROOT, "MRR@%d: %.4f%n", TOP_K, mrrAtK);
        System.out.printf(Locale.ROOT, "nDCG@%d: %.4f%n", TOP_K, ndcgAtK);
        System.out.printf(Locale.ROOT, "CR (Context Relevance): %.4f%n", cr);
        System.out.printf(Locale.ROOT, "AR (Answer Relevance): %.4f%n", ar);
        System.out.printf(Locale.ROOT, "Faithfulness: %.4f%n", faithfulness);
        System.out.println("=======================================================");

        Assertions.assertTrue(hitRateAtK > 0, "HitRate should be greater than 0");
        Assertions.assertTrue(precisionAtK >= 0 && precisionAtK <= 1, "Precision@K should be in [0, 1]");
        Assertions.assertTrue(recallAtK >= 0 && recallAtK <= 1, "Recall@K should be in [0, 1]");
        Assertions.assertTrue(mrrAtK >= 0 && mrrAtK <= 1, "MRR should be in [0, 1]");
        Assertions.assertTrue(ndcgAtK >= 0 && ndcgAtK <= 1, "nDCG should be in [0, 1]");
        Assertions.assertTrue(cr >= 0 && cr <= 1, "CR should be in [0, 1]");
        Assertions.assertTrue(ar >= 0 && ar <= 1, "AR should be in [0, 1]");
        Assertions.assertTrue(faithfulness >= 0 && faithfulness <= 1, "Faithfulness should be in [0, 1]");
    }

    private double computePrecisionAtK(int relevantCount, int k) {
        if (k <= 0) {
            return 0.0;
        }
        return Math.min(1.0, relevantCount * 1.0 / k);
    }

    private double computeRecallAtK(int relevantCount, int expectedRelevantCount) {
        if (expectedRelevantCount <= 0) {
            return 0.0;
        }
        return Math.min(1.0, relevantCount * 1.0 / expectedRelevantCount);
    }

    private double computeContextRelevance(List<Integer> gains) {
        if (gains.isEmpty()) {
            return 0.0;
        }
        return gains.stream()
                .mapToDouble(gain -> Math.min(1.0, gain * 1.0 / MAX_GAIN_PER_DOC))
                .average()
                .orElse(0.0);
    }

    private String synthesizeAnswerFromContext(List<Document> results) {
        if (results == null || results.isEmpty()) {
            return "";
        }
        StringBuilder answerBuilder = new StringBuilder();
        int maxDocs = Math.min(2, results.size());
        for (int i = 0; i < maxDocs; i++) {
            String text = results.get(i).getText();
            if (text != null && !text.isBlank()) {
                answerBuilder.append(text).append("。\n");
            }
        }
        return answerBuilder.toString();
    }

    private double computeAnswerRelevance(String answer, List<String> expectedKeywords) {
        if (answer == null || answer.isBlank() || expectedKeywords == null || expectedKeywords.isEmpty()) {
            return 0.0;
        }
        long matched = expectedKeywords.stream().filter(answer::contains).count();
        return matched * 1.0 / expectedKeywords.size();
    }

    private double computeFaithfulness(String answer, List<Document> contextDocuments) {
        if (answer == null || answer.isBlank() || contextDocuments == null || contextDocuments.isEmpty()) {
            return 0.0;
        }
        String contextText = contextDocuments.stream()
                .map(Document::getText)
                .filter(text -> text != null && !text.isBlank())
                .reduce("", (left, right) -> left + "\n" + right);
        if (contextText.isBlank()) {
            return 0.0;
        }

        String[] claims = answer.split("[，。！？；\\n]");
        int claimCount = 0;
        int supportedCount = 0;
        for (String rawClaim : claims) {
            String claim = rawClaim == null ? "" : rawClaim.trim();
            if (claim.length() < 4) {
                continue;
            }
            claimCount++;
            if (contextText.contains(claim)) {
                supportedCount++;
            }
        }
        if (claimCount == 0) {
            return 0.0;
        }
        return supportedCount * 1.0 / claimCount;
    }

    private boolean hasRelevant(List<Integer> gains) {
        return gains.stream().anyMatch(gain -> gain > 0);
    }

    private double computeReciprocalRank(List<Integer> gains) {
        for (int i = 0; i < gains.size(); i++) {
            if (gains.get(i) > 0) {
                return 1.0 / (i + 1);
            }
        }
        return 0.0;
    }

    private double computeNdcg(List<Integer> gains) {
        double dcg = 0.0;
        for (int i = 0; i < gains.size(); i++) {
            int gain = gains.get(i);
            dcg += (Math.pow(2, gain) - 1) / log2(i + 2);
        }

        List<Integer> idealGains = new ArrayList<>(gains);
        idealGains.sort(Comparator.reverseOrder());
        double idcg = 0.0;
        for (int i = 0; i < idealGains.size(); i++) {
            int gain = idealGains.get(i);
            idcg += (Math.pow(2, gain) - 1) / log2(i + 2);
        }
        if (idcg == 0.0) {
            return 0.0;
        }
        return dcg / idcg;
    }

    private double log2(int value) {
        return Math.log(value) / Math.log(2);
    }

    private int computeGain(Document document, QueryCase queryCase) {
        int gain = 0;
        Map<String, Object> metadata = document.getMetadata();
        Object statusObj = metadata == null ? null : metadata.get("status");
        String status = statusObj == null ? "" : statusObj.toString();
        String content = document.getText() == null ? "" : document.getText();

        if (status.equals(queryCase.expectedStatus())) {
            gain += 2;
        }
        for (String keyword : queryCase.expectedKeywords()) {
            if (content.contains(keyword)) {
                gain += 1;
                break;
            }
        }
        return gain;
    }

    private record QueryCase(String query, String expectedStatus, List<String> expectedKeywords,
            int expectedRelevantCount) {
    }
}
