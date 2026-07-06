package com.yupi.aiagent.agent;

import cn.hutool.core.util.StrUtil;
import com.yupi.aiagent.advisor.MyLoggerAdvisor;
import com.yupi.aiagent.skill.SkillDefinition;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.stereotype.Component;

/**
 * 鱼皮的 AI 超级智能体（拥有自主规划能力，可以直接使用）
 */
@Component
public class Manus extends ToolCallAgent {

    public Manus(ToolCallback[] allTools, ChatModel dashscopeChatModel) {
        super(allTools);
        this.setName("fangManus");
        String SYSTEM_PROMPT = """
                You are fangManus, an all-capable AI assistant, aimed at solving any task presented by the user.
                You have various tools at your disposal that you can call upon to efficiently complete complex requests.
                Except for special cases, all other questions must be answered in Chinese.
                """;
        this.setSystemPrompt(SYSTEM_PROMPT);
        String NEXT_STEP_PROMPT = """
                Based on user needs, proactively select the most appropriate tool or combination of tools.
                For complex tasks, you can break down the problem and use different tools step by step to solve it.
                After using each tool, clearly explain the execution results and suggest the next steps.
                If you want to stop the interaction at any point, use the `terminate` tool/function call.
                """;
        this.setNextStepPrompt(NEXT_STEP_PROMPT);
        this.setMaxSteps(10);
        //初始化AI对话客户端
        ChatClient chatClient = ChatClient.builder(dashscopeChatModel)
                .defaultAdvisors(new MyLoggerAdvisor())
                .build();
        this.setChatClient(chatClient);
    }

    public void applySkill(SkillDefinition skill) {
        if (skill == null) {
            return;
        }
        this.setSystemPrompt(this.getSystemPrompt() + skill.toSystemPromptBlock());
        if (StrUtil.isNotBlank(skill.name())) {
            this.setName(this.getName() + "-" + skill.id());
        }
    }

}
