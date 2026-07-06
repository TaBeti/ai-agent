package com.yupi.aiagent.skill;

import java.util.List;

public record SkillDefinition(
        String id,
        String name,
        String description,
        List<String> triggers,
        List<String> tools,
        String instructions,
        String outputFormat,
        String rawContent
) {
    public String toSystemPromptBlock() {
        return """

                当前已启用 Skill：%s

                Skill 描述：
                %s

                Skill 执行说明：
                %s

                Skill 输出格式：
                %s
                """.formatted(name, description, instructions, outputFormat);
    }
}
