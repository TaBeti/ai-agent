package com.yupi.aiagent.agent;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatOptions;
import com.yupi.aiagent.agent.model.AgentState;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.model.tool.ToolExecutionResult;
import org.springframework.ai.tool.ToolCallback;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 处理工具调用的基础代理类，具体实现了 think 和 act 方法，可以用作创建实例的父类
 */
@EqualsAndHashCode(callSuper = true)
@Data
@Slf4j
public class ToolCallAgent extends ReActAgent {
    // 可用的工具
    private final ToolCallback[] availableTools;

    // 保存工具调用信息的响应结果（要调用哪些工具）
    private ChatResponse toolCallChatResponse;

    // 工具调用管理者
    private final ToolCallingManager toolCallingManager;

    // 记录当前轮最终回答（无工具调用时）
    private String finalAnswer;

    // 记录当前轮可展示的思考和行动摘要
    private String lastThoughtSummary;
    private String lastActionSummary;
    private boolean lastActionTerminated;

    // 禁用Spring AI内置的工具调用机制，自己维护选项和消息上下文
    private final ChatOptions chatOptions;

    public ToolCallAgent(ToolCallback[] availableTools) {
        super();
        this.availableTools = availableTools;
        this.toolCallingManager = ToolCallingManager.builder().build();
        // 禁用Spring AI内置的工具调用机制，自己维护选项和消息上下文
        this.chatOptions = DashScopeChatOptions.builder()
                .withInternalToolExecutionEnabled(false)
                .build();
    }

    /**
     * 处理当前状态并决定下一步行动
     *
     * @return 是否需要执行行动
     */
    @Override
    public boolean think() {
        // 1.校验提示词，拼接用户提示词
        if (StrUtil.isNotBlank(getNextStepPrompt())) {
            UserMessage userMessage = new UserMessage(getNextStepPrompt());
            getMessageList().add(userMessage);
        }
        // 2.调用AI大模型，获取工具调取结果
        List<Message> messageList = getMessageList();
        Prompt prompt = new Prompt(messageList, this.chatOptions);
        try {
            ChatResponse chatResponse = getChatClient().prompt(prompt)
                    .system(getSystemPrompt())
                    .toolCallbacks(availableTools)
                    .call()
                    .chatResponse();
            // 记录响应，用于等下Act
            this.toolCallChatResponse = chatResponse;
            // 3.解析工具调用结果，获取要调用的工具
            // 助手消息
            AssistantMessage assistantMessage = chatResponse.getResult().getOutput();
            // 获取要调用的工具列表
            List<AssistantMessage.ToolCall> toolCallList = assistantMessage.getToolCalls();
            // 输出提示信息
            String result = assistantMessage.getText();
            this.finalAnswer = result;
            this.lastThoughtSummary = summarizeThought(result, toolCallList.size());
            this.lastActionSummary = summarizeToolCalls(toolCallList);
            publishStepEvent("思考：" + this.lastThoughtSummary);
            log.info(getName() + "的思考：" + result);
            log.info(getName() + "选择了：" + toolCallList.size() + "个工具来使用");
            String toolCallInfo = toolCallList.stream()
                    .map(toolCall -> String.format("工具名称：%s，参数：%s", toolCall.name(), toolCall.arguments()))
                    .collect(Collectors.joining("\n"));
            log.info(toolCallInfo);
            // 如果不需要调用工具，返回false
            if (toolCallList.isEmpty()) {
                // 只有不调用工具时，才需要手动记录助手消息
                getMessageList().add(assistantMessage);
                setState(AgentState.FINISHED);
                return false;
            } else {
                publishStepEvent("行动：" + this.lastActionSummary);
                // 需要调用工具时，无需记录助手消息，因为调用工具时会自动记录
                return true;
            }
        } catch (Exception e) {
            log.error(getName() + "的思考过程遇到了问题：" + e.getMessage());
            getMessageList().add(new AssistantMessage("处理时遇到了错误：" + e.getMessage()));
            return false;
        }
    }

    /**
     * 执行工具调用并处理结果
     *
     * @return 执行结果
     */
    @Override
    public String act() {
        if (!toolCallChatResponse.hasToolCalls()) {
            return "没有工具需要调用";
        }
        // 调用工具
        Prompt prompt = new Prompt(getMessageList(), this.chatOptions);
        ToolExecutionResult toolExecutionResult = toolCallingManager.executeToolCalls(prompt, toolCallChatResponse);
        // 记录消息上下文，conversationHistory 已经包含了助手消息和工具调用返回的结果
        setMessageList(toolExecutionResult.conversationHistory());
        ToolResponseMessage toolResponseMessage = (ToolResponseMessage) CollUtil
                .getLast(toolExecutionResult.conversationHistory());
        // 判断是否调用了终止工具
        boolean terminatedToolCalled = toolResponseMessage.getResponses().stream()
                .anyMatch(response -> response.name().equals("doTerminate"));
        this.lastActionTerminated = terminatedToolCalled;
        if (terminatedToolCalled) {
            // 任务结束，更改状态
            setState(AgentState.FINISHED);
        }
        String results = toolResponseMessage.getResponses().stream()
                .map(response -> summarizeToolResponse(response.name(), String.valueOf(response.responseData())))
                .collect(Collectors.joining("\n"));
        log.info(results);
        publishStepEvent("观察：" + results);
        return String.format("思考：%s\n行动：%s\n观察：%s", lastThoughtSummary, lastActionSummary, results);
    }

    @Override
    public String step() {
        try {
            boolean shouldAct = think();
            if (!shouldAct) {
                if (StrUtil.isBlank(finalAnswer)) {
                    return "思考完成";
                }
                return finalAnswer;
            }
            String actResult = act();
            // terminate 只表示工具调用流程结束，不能把“准备输出”的中间文本当成最终答案
            if (getState() == AgentState.FINISHED && lastActionTerminated) {
                return generateFinalAnswerAfterTerminate(actResult);
            }
            return actResult;
        } catch (Exception e) {
            e.printStackTrace();
            return "步骤执行失败：" + e.getMessage();
        }
    }

    private String generateFinalAnswerAfterTerminate(String fallbackAnswer) {
        List<Message> finalMessages = new ArrayList<>(getMessageList());
        String finalAnswerPrompt = """
                请基于以上完整对话、工具调用结果和用户原始需求，直接输出给用户的最终答案。
                要求：
                1. 不要再描述“准备输出”“将要生成”“调用工具”等过程；
                2. 不要再调用任何工具；
                3. 只输出最终可交付内容，内容要完整、清晰、可直接使用。
        """;
        finalMessages.add(new UserMessage(finalAnswerPrompt));
        try {
            ChatResponse chatResponse = getChatClient().prompt(new Prompt(finalMessages, this.chatOptions))
                    .system(getSystemPrompt())
                    .call()
                    .chatResponse();
            AssistantMessage assistantMessage = chatResponse.getResult().getOutput();
            String answer = assistantMessage.getText();
            if (StrUtil.isNotBlank(answer)) {
                getMessageList().add(new UserMessage(finalAnswerPrompt));
                getMessageList().add(assistantMessage);
                return answer;
            }
        } catch (Exception e) {
            log.error(getName() + "生成最终答案失败：" + e.getMessage(), e);
        }
        if (StrUtil.isNotBlank(finalAnswer)) {
            return finalAnswer;
        }
        return fallbackAnswer;
    }

    private String summarizeThought(String thought, int toolCallCount) {
        if (StrUtil.isNotBlank(thought)) {
            return abbreviate(cleanText(thought), 160);
        }
        if (toolCallCount > 0) {
            return "需要借助工具补充信息，再基于结果整理答案。";
        }
        return "信息已经足够，准备直接回答。";
    }

    private String summarizeToolCalls(List<AssistantMessage.ToolCall> toolCallList) {
        if (toolCallList.isEmpty()) {
            return "无需调用工具。";
        }
        return toolCallList.stream()
                .map(toolCall -> String.format("调用 %s%s", toolCall.name(), summarizeArguments(toolCall.arguments())))
                .collect(Collectors.joining("；"));
    }

    private String summarizeArguments(String arguments) {
        String cleanedArguments = cleanText(arguments);
        String query = extractJsonValue(cleanedArguments, "query");
        if (StrUtil.isBlank(query)) {
            query = extractJsonValue(cleanedArguments, "message");
        }
        if (StrUtil.isBlank(query)) {
            query = extractJsonValue(cleanedArguments, "url");
        }
        if (StrUtil.isBlank(query)) {
            return "";
        }
        return "（" + abbreviate(query, 50) + "）";
    }

    private String summarizeToolResponse(String toolName, String responseData) {
        String data = cleanText(responseData);
        if (toolName.contains("searchWeb")) {
            List<String> titles = extractJsonValues(data, "title").stream()
                    .distinct()
                    .limit(3)
                    .collect(Collectors.toList());
            int resultCount = Math.max(extractJsonValues(data, "position").size(), titles.size());
            if (!titles.isEmpty()) {
                return String.format("搜索到 %d 条相关网页，候选来源包括：%s。", resultCount, String.join("；", titles));
            }
            return "完成网页搜索，已整理可参考的信息。";
        }
        if (toolName.contains("doTerminate")) {
            return "任务已完成，准备输出最终答案。";
        }
        return "工具 " + toolName + " 执行完成，结果已纳入后续回答：" + abbreviate(data, 120);
    }

    private List<String> extractJsonValues(String text, String key) {
        String pattern = "\\\\?\"" + key + "\\\\?\"\\s*:\\s*\\\\?\"([^\"\\\\]+)\\\\?\"";
        return java.util.regex.Pattern.compile(pattern)
                .matcher(text)
                .results()
                .map(match -> cleanText(match.group(1)))
                .filter(StrUtil::isNotBlank)
                .collect(Collectors.toList());
    }

    private String extractJsonValue(String text, String key) {
        return extractJsonValues(text, key).stream().findFirst().orElse("");
    }

    private String cleanText(String text) {
        if (text == null) {
            return "";
        }
        return text
                .replace("\\\"", "\"")
                .replace("\\n", " ")
                .replace("&#039;", "'")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private String abbreviate(String text, int maxLength) {
        if (text == null || text.length() <= maxLength) {
            return text == null ? "" : text;
        }
        return text.substring(0, maxLength) + "...";
    }
}
