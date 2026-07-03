package com.yupi.aiagent.controller;

import com.yupi.aiagent.agent.Manus;
import com.yupi.aiagent.app.LoveApp;
import com.yupi.aiagent.service.ConversationHistoryService;
import jakarta.annotation.Resource;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.publisher.Flux;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/ai")
public class AiController {
    @Resource
    private LoveApp loveApp;
    @Resource
    private ToolCallback[] allTools;
    @Resource
    private ChatModel dashscopeChatModel;
    @Resource
    private ConversationHistoryService conversationHistoryService;

    /**
     * 同步调用 AI 恋爱大师应用
     *
     * @param message
     * @param chatId
     * @return
     */
    @GetMapping("/love_app/chat/sync")
    public String doChatWithLoveAppSync(String message, String chatId) {
        conversationHistoryService.appendMessage("love", chatId, "user", message);
        String answer = loveApp.doChat(message, chatId);
        conversationHistoryService.appendMessage("love", chatId, "assistant", answer);
        return answer;
    }

    /**
     * SSE 流式调用 AI 恋爱大师应用
     *
     * @param message
     * @param chatId
     * @return
     */
    @GetMapping(value = "/love_app/chat/sse", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<String> doChatWithLoveAppSSE(String message, String chatId) {
        conversationHistoryService.appendMessage("love", chatId, "user", message);
        StringBuffer answerBuffer = new StringBuffer();
        return loveApp.doChatByStream(message, chatId)
                .doOnNext(answerBuffer::append)
                .doOnComplete(() -> conversationHistoryService.appendMessage("love", chatId, "assistant", answerBuffer.toString()))
                .doOnError(error -> conversationHistoryService.appendMessage("love", chatId, "assistant", "对话发生错误：" + error.getMessage()))
                .concatWithValues("[DONE]");
    }

    /**
     * SSE 流式调用 AI 恋爱大师应用
     *
     * @param message
     * @param chatId
     * @return
     */
    @GetMapping(value = "/love_app/chat/server_sent_event")
    public Flux<ServerSentEvent<String>> doChatWithLoveAppServerSentEvent(String message, String chatId) {
        return loveApp.doChatByStream(message, chatId)
                .map(chunk -> ServerSentEvent.<String>builder()
                        .data(chunk)
                        .build())
                .concatWithValues(ServerSentEvent.<String>builder()
                        .data("[DONE]")
                        .build());
    }

    /**
     * SSE 流式调用 AI 恋爱大师应用
     *
     * @param message
     * @param chatId
     * @return
     */
    @GetMapping(value = "/love_app/chat/sse_emitter")
    public SseEmitter doChatWithLoveAppSseEmitter(String message, String chatId) {
        //创建一个超时时间较长的SseEmitter
        SseEmitter sseEmitter = new SseEmitter(180000L);
        //获取Flux响应式数据流并且直接通过订阅推送给SseEmitter
        doChatWithLoveAppSSE(message, chatId)
                .subscribe(chunk -> {
                    try {
                        sseEmitter.send(SseEmitter.event().data(chunk));
                    } catch (IOException e) {
                        sseEmitter.completeWithError(e);
                    }
                }, sseEmitter::completeWithError, sseEmitter::complete);
        //返回
        return sseEmitter;
    }

    @GetMapping("/manus/chat")
    public SseEmitter doChatWithManus(String message, String chatId, Boolean deepThinking) {
        String currentChatId = chatId == null || chatId.isBlank() ? "super_" + UUID.randomUUID() : chatId;
        boolean showThinking = Boolean.TRUE.equals(deepThinking);
        conversationHistoryService.appendMessage("super", currentChatId, "user", message);
        Manus fangManus = new Manus(allTools, dashscopeChatModel);
        return fangManus.runStream(message, chunk -> {
            if (!"[DONE]".equals(chunk) && isUserFacingAnswer(chunk)) {
                conversationHistoryService.appendMessage("super", currentChatId, "assistant", cleanAnswer(chunk));
            }
        }, showThinking);
    }

    @GetMapping("/history/list")
    public List<ConversationHistoryService.ConversationSummary> listHistory(String appType) {
        return conversationHistoryService.list(appType);
    }

    @GetMapping("/history/{chatId}")
    public ConversationHistoryService.ConversationHistory getHistory(@PathVariable String chatId, String appType) {
        ConversationHistoryService.ConversationHistory history = conversationHistoryService.get(appType, chatId);
        if (history == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "历史对话不存在");
        }
        return history;
    }

    private boolean isUserFacingAnswer(String chunk) {
        if (chunk == null || chunk.isBlank()) {
            return false;
        }
        return !chunk.matches("(?s)^(Step\\s+\\d+:\\s*)?(思考|行动|观察)[:：].*")
                && !chunk.matches("(?s)^Step\\s+\\d+:\\s*工具.+返回的结果[:：].*");
    }

    private String cleanAnswer(String chunk) {
        return chunk.replaceFirst("(?s)^Step\\s+\\d+:\\s*", "");
    }
}
