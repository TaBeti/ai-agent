package com.yupi.aiagent.controller;

import com.yupi.aiagent.agent.Manus;
import com.yupi.aiagent.app.LoveApp;
import com.yupi.aiagent.agent.model.AgentState;
import com.yupi.aiagent.service.AgentRunService;
import com.yupi.aiagent.service.ConversationHistoryService;
import com.yupi.aiagent.skill.SkillDefinition;
import com.yupi.aiagent.skill.SkillService;
import jakarta.annotation.Resource;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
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
    @Resource
    private AgentRunService agentRunService;
    @Resource
    private SkillService skillService;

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
    public SseEmitter doChatWithManus(String message, String chatId, Boolean deepThinking, String skillId) {
        String currentChatId = chatId == null || chatId.isBlank() ? "super_" + UUID.randomUUID() : chatId;
        boolean showThinking = Boolean.TRUE.equals(deepThinking);
        SkillSelection skillSelection = resolveSkillSelection(message, skillId);
        conversationHistoryService.appendMessage("super", currentChatId, "user", skillSelection.message());
        Manus fangManus = createManus(skillSelection.message(), skillSelection.skillId());
        AgentRunService.AgentRunData run = agentRunService.createRun(
                "super",
                currentChatId,
                skillSelection.message(),
                fangManus.getMaxSteps(),
                skillSelection.skillId()
        );
        agentRunService.bindAgent(fangManus, run);
        return fangManus.runStream(skillSelection.message(), chunk -> {
            if (!"[DONE]".equals(chunk) && isUserFacingAnswer(chunk)) {
                conversationHistoryService.appendMessage("super", currentChatId, "assistant", cleanAnswer(chunk));
            }
        }, showThinking);
    }

    @GetMapping("/skills")
    public List<SkillService.SkillSummary> listSkills() {
        return skillService.listSkillSummaries();
    }

    @GetMapping("/agent/runs/latest")
    public AgentRunService.AgentRunSummary getLatestAgentRun(String appType, String chatId) {
        return agentRunService.getLatestUnfinishedRun(appType, chatId);
    }

    @GetMapping("/agent/runs/{runId}")
    public AgentRunService.AgentRunSummary getAgentRun(@PathVariable String runId) {
        AgentRunService.AgentRunSummary run = agentRunService.getRunSummary(runId);
        if (run == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Agent 任务不存在");
        }
        return run;
    }

    @GetMapping(value = "/agent/runs/{runId}/resume", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter resumeAgentRun(@PathVariable String runId, Boolean deepThinking) {
        AgentRunService.AgentRunData run = agentRunService.getRun(runId);
        if (run == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Agent 任务不存在");
        }
        if (run.state == AgentState.FINISHED) {
            return completedEmitter("任务已完成，无需恢复。");
        }
        if (run.state == AgentState.CANCELED) {
            return completedEmitter("任务已取消，无法恢复。");
        }
        boolean showThinking = Boolean.TRUE.equals(deepThinking);
        Manus fangManus = createManus(run.userPrompt, run.skillId);
        agentRunService.bindAgent(fangManus, run);
        return fangManus.runStream(run.userPrompt, chunk -> {
            if (!"[DONE]".equals(chunk) && isUserFacingAnswer(chunk)) {
                conversationHistoryService.appendMessage("super", run.chatId, "assistant", cleanAnswer(chunk));
            }
        }, showThinking);
    }

    @PostMapping("/agent/runs/{runId}/cancel")
    public void cancelAgentRun(@PathVariable String runId) {
        agentRunService.cancelRun(runId);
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
        if (chunk.startsWith("[RUN_ID]")) {
            return false;
        }
        return !chunk.matches("(?s)^(Step\\s+\\d+:\\s*)?(思考|行动|观察)[:：].*")
                && !chunk.matches("(?s)^Step\\s+\\d+:\\s*工具.+返回的结果[:：].*");
    }

    private String cleanAnswer(String chunk) {
        return chunk.replaceFirst("(?s)^Step\\s+\\d+:\\s*", "");
    }

    private Manus createManus(String message, String skillId) {
        SkillDefinition skill = skillService.selectSkill(message, dashscopeChatModel, skillId).orElse(null);
        ToolCallback[] tools = skillService.filterTools(allTools, skill);
        Manus manus = new Manus(tools, dashscopeChatModel);
        manus.applySkill(skill);
        return manus;
    }

    private SkillSelection resolveSkillSelection(String message, String skillId) {
        if (skillId != null && !skillId.isBlank()) {
            return new SkillSelection(message, skillId);
        }
        if (message == null || !message.startsWith("$")) {
            return new SkillSelection(message, null);
        }
        String trimmedMessage = message.trim();
        int spaceIndex = trimmedMessage.indexOf(' ');
        String rawSkillId = spaceIndex > 0 ? trimmedMessage.substring(1, spaceIndex) : trimmedMessage.substring(1);
        if (rawSkillId.isBlank() || skillService.getSkillById(rawSkillId).isEmpty()) {
            return new SkillSelection(message, null);
        }
        String cleanedMessage = spaceIndex > 0 ? trimmedMessage.substring(spaceIndex + 1).trim() : "";
        return new SkillSelection(cleanedMessage.isBlank() ? "请根据当前 Skill 询问我需要补充的信息。" : cleanedMessage, rawSkillId);
    }

    private record SkillSelection(String message, String skillId) {
    }

    private SseEmitter completedEmitter(String message) {
        SseEmitter emitter = new SseEmitter(30000L);
        try {
            emitter.send(SseEmitter.event().data(message));
            emitter.send(SseEmitter.event().data("[DONE]"));
            emitter.complete();
        } catch (IOException e) {
            emitter.completeWithError(e);
        }
        return emitter;
    }
}
