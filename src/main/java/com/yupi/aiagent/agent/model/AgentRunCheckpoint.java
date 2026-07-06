package com.yupi.aiagent.agent.model;

import org.springframework.ai.chat.messages.Message;

import java.util.List;

/**
 * Agent 运行过程中的持久化检查点。
 */
public record AgentRunCheckpoint(
        String runId,
        String userPrompt,
        AgentState state,
        int currentStep,
        int maxSteps,
        List<Message> messageList,
        String stepResult,
        String errorMessage
) {
}
