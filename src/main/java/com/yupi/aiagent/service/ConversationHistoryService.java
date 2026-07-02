package com.yupi.aiagent.service;

import com.yupi.aiagent.chatmemory.FileBasedChatMemory;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

@Service
public class ConversationHistoryService {

    private final File baseDir;
    private final File legacyLoveMemoryDir;
    private final ObjectMapper objectMapper;

    public ConversationHistoryService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        this.baseDir = new File(System.getProperty("user.dir"), "tmp/conversation-history");
        this.legacyLoveMemoryDir = new File(System.getProperty("user.dir"), "tmp/chat-memory");
        if (!baseDir.exists()) {
            baseDir.mkdirs();
        }
    }

    public synchronized void appendMessage(String appType, String chatId, String role, String content) {
        if (isBlank(appType) || isBlank(chatId) || isBlank(role) || isBlank(content)) {
            return;
        }
        ConversationHistory history = readHistory(appType, chatId);
        long now = System.currentTimeMillis();
        if (history == null) {
            history = new ConversationHistory(chatId, appType, now, now, new ArrayList<>());
        }
        history.messages().add(new HistoryMessage(role, content, now));
        ConversationHistory updated = new ConversationHistory(
                history.chatId(),
                history.appType(),
                history.createTime(),
                now,
                history.messages()
        );
        writeHistory(updated);
    }

    public List<ConversationSummary> list(String appType) {
        File[] files = baseDir.listFiles((dir, name) -> name.endsWith(".json"));
        if (files == null) {
            return List.of();
        }
        List<ConversationSummary> summaries = new ArrayList<>();
        Set<String> loadedKeys = new HashSet<>();
        for (File file : files) {
            ConversationHistory history = readHistory(file);
            if (history == null) {
                continue;
            }
            if (!isBlank(appType) && !appType.equals(history.appType())) {
                continue;
            }
            summaries.add(toSummary(history));
            loadedKeys.add(history.appType() + "_" + history.chatId());
        }
        if (isBlank(appType) || "love".equals(appType)) {
            summaries.addAll(listLegacyLoveHistories(loadedKeys));
        }
        summaries.sort(Comparator.comparingLong(ConversationSummary::updateTime).reversed());
        return summaries;
    }

    public ConversationHistory get(String appType, String chatId) {
        if (!isBlank(appType)) {
            ConversationHistory history = readHistory(appType, chatId);
            if (history == null && "love".equals(appType)) {
                return readLegacyLoveHistory(chatId);
            }
            return history;
        }
        ConversationHistory jsonHistory = list(null).stream()
                .filter(summary -> summary.chatId().equals(chatId))
                .map(summary -> readHistory(summary.appType(), chatId))
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
        return jsonHistory == null ? readLegacyLoveHistory(chatId) : jsonHistory;
    }

    private ConversationSummary toSummary(ConversationHistory history) {
        List<HistoryMessage> messages = history.messages();
        String title = messages.stream()
                .filter(message -> "user".equals(message.role()))
                .map(HistoryMessage::content)
                .findFirst()
                .orElse(history.chatId());
        String lastMessage = messages.isEmpty() ? "" : messages.get(messages.size() - 1).content();
        return new ConversationSummary(
                history.chatId(),
                history.appType(),
                abbreviate(title, 40),
                history.createTime(),
                history.updateTime(),
                messages.size(),
                abbreviate(lastMessage, 80)
        );
    }

    private ConversationHistory readHistory(String appType, String chatId) {
        File file = getHistoryFile(appType, chatId);
        if (!file.exists()) {
            return null;
        }
        return readHistory(file);
    }

    private ConversationHistory readHistory(File file) {
        try {
            return objectMapper.readValue(file, ConversationHistory.class);
        } catch (IOException e) {
            return null;
        }
    }

    private void writeHistory(ConversationHistory history) {
        try {
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(getHistoryFile(history.appType(), history.chatId()), history);
        } catch (IOException e) {
            throw new RuntimeException("保存历史对话失败", e);
        }
    }

    private File getHistoryFile(String appType, String chatId) {
        return new File(baseDir, safeName(appType) + "_" + safeName(chatId) + ".json");
    }

    private List<ConversationSummary> listLegacyLoveHistories(Set<String> loadedKeys) {
        File[] files = legacyLoveMemoryDir.listFiles((dir, name) -> name.startsWith("love_") && name.endsWith(".kyro"));
        if (files == null) {
            return List.of();
        }
        List<ConversationSummary> summaries = new ArrayList<>();
        for (File file : files) {
            String chatId = file.getName().substring(0, file.getName().length() - ".kyro".length());
            if (loadedKeys.contains("love_" + chatId)) {
                continue;
            }
            ConversationHistory history = readLegacyLoveHistory(chatId);
            if (history != null && !history.messages().isEmpty()) {
                summaries.add(toSummary(new ConversationHistory(
                        history.chatId(),
                        history.appType(),
                        file.lastModified(),
                        file.lastModified(),
                        history.messages()
                )));
            }
        }
        return summaries;
    }

    private ConversationHistory readLegacyLoveHistory(String chatId) {
        if (isBlank(chatId) || !chatId.startsWith("love_")) {
            return null;
        }
        File file = new File(legacyLoveMemoryDir, safeName(chatId) + ".kyro");
        if (!file.exists()) {
            return null;
        }
        try {
            FileBasedChatMemory chatMemory = new FileBasedChatMemory(legacyLoveMemoryDir.getAbsolutePath());
            List<?> messages = chatMemory.get(chatId);
            List<HistoryMessage> historyMessages = new ArrayList<>();
            for (Object message : messages) {
                HistoryMessage historyMessage = toHistoryMessage(message, file.lastModified());
                if (historyMessage != null) {
                    historyMessages.add(historyMessage);
                }
            }
            return new ConversationHistory(chatId, "love", file.lastModified(), file.lastModified(), historyMessages);
        } catch (Exception e) {
            return null;
        }
    }

    private HistoryMessage toHistoryMessage(Object sourceMessage, long time) {
        String role = invokeString(sourceMessage, "getMessageType").toLowerCase();
        String content = invokeString(sourceMessage, "getText");
        if (isBlank(content)) {
            content = invokeString(sourceMessage, "getContent");
        }
        if (isBlank(role) || isBlank(content)) {
            return null;
        }
        if (role.contains("user")) {
            return new HistoryMessage("user", content, time);
        }
        if (role.contains("assistant")) {
            return new HistoryMessage("assistant", content, time);
        }
        return null;
    }

    private String invokeString(Object target, String methodName) {
        try {
            Object value = target.getClass().getMethod(methodName).invoke(target);
            return value == null ? "" : value.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private String safeName(String value) {
        return value.replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    private String abbreviate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value == null ? "" : value;
        }
        return value.substring(0, maxLength) + "...";
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    public record HistoryMessage(String role, String content, long time) {
    }

    public record ConversationHistory(
            String chatId,
            String appType,
            long createTime,
            long updateTime,
            List<HistoryMessage> messages
    ) {
    }

    public record ConversationSummary(
            String chatId,
            String appType,
            String title,
            long createTime,
            long updateTime,
            int messageCount,
            String lastMessage
    ) {
    }
}
