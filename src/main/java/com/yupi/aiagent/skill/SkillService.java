package com.yupi.aiagent.skill;

import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@Slf4j
public class SkillService {

    private static final String SKILL_LOCATION_PATTERN = "classpath*:skills/*/SKILL.md";
    private final List<SkillDefinition> skills;

    public SkillService() {
        this.skills = loadSkills();
    }

    public Optional<SkillDefinition> route(String userPrompt) {
        if (StrUtil.isBlank(userPrompt) || skills.isEmpty()) {
            return Optional.empty();
        }
        String normalizedPrompt = userPrompt.toLowerCase(Locale.ROOT);
        return skills.stream()
                .map(skill -> new SkillScore(skill, scoreSkill(skill, normalizedPrompt)))
                .filter(score -> score.score() > 0)
                .max((left, right) -> Integer.compare(left.score(), right.score()))
                .map(SkillScore::skill);
    }

    public Optional<SkillDefinition> selectSkill(String userPrompt, ChatModel chatModel) {
        return selectSkill(userPrompt, chatModel, null);
    }

    public Optional<SkillDefinition> selectSkill(String userPrompt, ChatModel chatModel, String preferredSkillId) {
        Optional<SkillDefinition> preferredSkill = getSkillById(preferredSkillId);
        if (preferredSkill.isPresent()) {
            log.info("用户主动选择 Skill：{} ({})", preferredSkill.get().name(), preferredSkill.get().id());
            return preferredSkill;
        }
        if (StrUtil.isBlank(userPrompt) || skills.isEmpty() || chatModel == null) {
            return Optional.empty();
        }
        String catalog = buildSkillCatalog();
        String systemPrompt = """
                你是一个 Skill 路由器，负责像 Codex/Claude Code 一样根据用户任务主动选择最合适的 SKILL.md。
                你只能从给定 Skill 列表中选择。
                只有当某个 Skill 的 Description、Triggers 或 Instructions 明显能帮助当前任务时才选择它。
                如果没有合适 Skill，返回 none。
                你的输出必须只包含一个 skill id 或 none，不要输出解释、标点或 Markdown。
                """;
        String userMessage = """
                可用 Skill 列表：
                %s

                用户任务：
                %s

                请返回最合适的 skill id；如果都不合适，返回 none。
                """.formatted(catalog, userPrompt);
        try {
            String selectedSkillId = ChatClient.builder(chatModel)
                    .build()
                    .prompt()
                    .system(systemPrompt)
                    .user(userMessage)
                    .call()
                    .content();
            String normalizedSkillId = normalizeSelectedSkillId(selectedSkillId);
            if ("none".equalsIgnoreCase(normalizedSkillId)) {
                log.info("主动选择 Skill：未命中");
                return Optional.empty();
            }
            Optional<SkillDefinition> selectedSkill = findSkillById(selectedSkillId);
            selectedSkill.ifPresent(skill -> log.info("主动选择 Skill：{} ({})", skill.name(), skill.id()));
            if (selectedSkill.isPresent()) {
                return selectedSkill;
            }
            log.warn("主动选择 Skill 输出无法识别：{}，降级使用触发词匹配", selectedSkillId);
            return route(userPrompt);
        } catch (Exception e) {
            log.warn("主动选择 Skill 失败，降级使用触发词匹配：{}", e.getMessage());
            return route(userPrompt);
        }
    }

    public ToolCallback[] filterTools(ToolCallback[] allTools, SkillDefinition skill) {
        if (allTools == null || skill == null || skill.tools() == null || skill.tools().isEmpty()) {
            return allTools;
        }
        Set<String> allowedToolNames = skill.tools().stream()
                .filter(StrUtil::isNotBlank)
                .map(String::trim)
                .collect(Collectors.toSet());
        ToolCallback[] filteredTools = Arrays.stream(allTools)
                .filter(tool -> allowedToolNames.contains(tool.getToolDefinition().name()))
                .toArray(ToolCallback[]::new);
        return filteredTools.length == 0 ? allTools : filteredTools;
    }

    public List<SkillDefinition> listSkills() {
        return Collections.unmodifiableList(skills);
    }

    public List<SkillSummary> listSkillSummaries() {
        return skills.stream()
                .map(skill -> new SkillSummary(
                        skill.id(),
                        skill.name(),
                        skill.description(),
                        skill.triggers(),
                        skill.tools()
                ))
                .toList();
    }

    public Optional<SkillDefinition> getSkillById(String skillId) {
        return findSkillById(skillId);
    }

    private Optional<SkillDefinition> findSkillById(String rawSkillId) {
        String normalizedSkillId = normalizeSelectedSkillId(rawSkillId);
        if (StrUtil.isBlank(normalizedSkillId) || "none".equalsIgnoreCase(normalizedSkillId)) {
            return Optional.empty();
        }
        Optional<SkillDefinition> exactMatch = skills.stream()
                .filter(skill -> skill.id().equalsIgnoreCase(normalizedSkillId))
                .findFirst();
        if (exactMatch.isPresent()) {
            return exactMatch;
        }
        return skills.stream()
                .filter(skill -> normalizedSkillId.contains(skill.id().toLowerCase(Locale.ROOT)))
                .findFirst();
    }

    private String normalizeSelectedSkillId(String rawSkillId) {
        if (rawSkillId == null) {
            return "";
        }
        String normalized = rawSkillId.trim()
                .replace("`", "")
                .replace("\"", "")
                .replace("'", "");
        int lineBreakIndex = normalized.indexOf('\n');
        if (lineBreakIndex >= 0) {
            normalized = normalized.substring(0, lineBreakIndex);
        }
        return normalized.trim().toLowerCase(Locale.ROOT);
    }

    private String buildSkillCatalog() {
        return skills.stream()
                .map(skill -> """
                        - id: %s
                          name: %s
                          description: %s
                          triggers: %s
                        """.formatted(
                        skill.id(),
                        skill.name(),
                        skill.description(),
                        String.join(", ", skill.triggers())
                ))
                .collect(Collectors.joining("\n"));
    }

    private List<SkillDefinition> loadSkills() {
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        try {
            Resource[] resources = resolver.getResources(SKILL_LOCATION_PATTERN);
            List<SkillDefinition> definitions = new ArrayList<>();
            for (Resource resource : resources) {
                definitions.add(parseSkill(resource));
            }
            log.info("加载 Skill 数量：{}", definitions.size());
            return definitions;
        } catch (IOException e) {
            log.warn("加载 Skill 失败：{}", e.getMessage());
            return List.of();
        }
    }

    private SkillDefinition parseSkill(Resource resource) throws IOException {
        String content = resource.getContentAsString(StandardCharsets.UTF_8);
        Map<String, String> sections = parseSections(content);
        String name = extractName(content);
        String id = extractSkillId(resource, name);
        return new SkillDefinition(
                id,
                name,
                sections.getOrDefault("Description", ""),
                parseList(sections.get("Triggers")),
                parseList(sections.get("Tools")),
                sections.getOrDefault("Instructions", ""),
                sections.getOrDefault("Output Format", ""),
                content
        );
    }

    private Map<String, String> parseSections(String content) {
        Map<String, StringBuilder> sectionBuilders = new LinkedHashMap<>();
        String currentSection = "";
        for (String line : content.split("\\R")) {
            if (line.startsWith("## ")) {
                currentSection = line.substring(3).trim();
                sectionBuilders.putIfAbsent(currentSection, new StringBuilder());
                continue;
            }
            if (StrUtil.isNotBlank(currentSection)) {
                sectionBuilders.get(currentSection).append(line).append('\n');
            }
        }
        Map<String, String> sections = new LinkedHashMap<>();
        sectionBuilders.forEach((key, value) -> sections.put(key, value.toString().trim()));
        return sections;
    }

    private String extractName(String content) {
        return Arrays.stream(content.split("\\R"))
                .filter(line -> line.startsWith("# "))
                .map(line -> line.substring(2).trim())
                .findFirst()
                .orElse("未命名 Skill");
    }

    private String extractSkillId(Resource resource, String fallbackName) throws IOException {
        String path = resource.getURL().getPath();
        String normalizedPath = path.replace('\\', '/');
        String[] parts = normalizedPath.split("/");
        if (parts.length >= 2) {
            return parts[parts.length - 2];
        }
        return fallbackName.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-");
    }

    private List<String> parseList(String section) {
        if (StrUtil.isBlank(section)) {
            return List.of();
        }
        return Arrays.stream(section.split("\\R"))
                .map(String::trim)
                .filter(line -> line.startsWith("- "))
                .map(line -> line.substring(2).trim())
                .filter(StrUtil::isNotBlank)
                .toList();
    }

    private int scoreSkill(SkillDefinition skill, String normalizedPrompt) {
        int score = 0;
        for (String trigger : skill.triggers()) {
            if (StrUtil.isNotBlank(trigger) && normalizedPrompt.contains(trigger.toLowerCase(Locale.ROOT))) {
                score += 10;
            }
        }
        if (StrUtil.isNotBlank(skill.name()) && normalizedPrompt.contains(skill.name().toLowerCase(Locale.ROOT))) {
            score += 5;
        }
        return score;
    }

    private record SkillScore(SkillDefinition skill, int score) {
    }

    public record SkillSummary(
            String id,
            String name,
            String description,
            List<String> triggers,
            List<String> tools
    ) {
    }
}
