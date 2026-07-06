package com.yupi.aiagent.service;

import com.esotericsoftware.kryo.Kryo;
import com.esotericsoftware.kryo.io.Input;
import com.esotericsoftware.kryo.io.Output;
import com.yupi.aiagent.agent.BaseAgent;
import com.yupi.aiagent.agent.model.AgentRunCheckpoint;
import com.yupi.aiagent.agent.model.AgentState;
import org.objenesis.strategy.StdInstantiatorStrategy;
import org.springframework.ai.chat.messages.Message;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

@Service
public class AgentRunService {

    private final File baseDir;
    private static final Kryo kryo = new Kryo();

    static {
        kryo.setRegistrationRequired(false);
        kryo.setInstantiatorStrategy(new StdInstantiatorStrategy());
    }

    public AgentRunService() {
        this.baseDir = new File(System.getProperty("user.dir"), "tmp/agent-runs");
        if (!baseDir.exists()) {
            baseDir.mkdirs();
        }
    }

    public synchronized AgentRunData createRun(String appType, String chatId, String userPrompt, int maxSteps) {
        return createRun(appType, chatId, userPrompt, maxSteps, null);
    }

    public synchronized AgentRunData createRun(String appType, String chatId, String userPrompt, int maxSteps, String skillId) {
        long now = System.currentTimeMillis();
        AgentRunData run = new AgentRunData();
        run.runId = "run_" + UUID.randomUUID().toString().replace("-", "");
        run.appType = appType;
        run.chatId = chatId;
        run.userPrompt = userPrompt;
        run.skillId = skillId;
        run.state = AgentState.IDLE;
        run.currentStep = 0;
        run.maxSteps = maxSteps;
        run.messages = new ArrayList<>();
        run.steps = new ArrayList<>();
        run.createTime = now;
        run.updateTime = now;
        saveRun(run);
        return run;
    }

    public void bindAgent(BaseAgent agent, AgentRunData run) {
        agent.setRunId(run.runId);
        agent.setOriginalUserPrompt(run.userPrompt);
        agent.setCurrentStep(run.currentStep);
        if (run.maxSteps > 0) {
            agent.setMaxSteps(run.maxSteps);
        }
        if (run.messages != null && !run.messages.isEmpty()) {
            agent.setMessageList(new ArrayList<>(run.messages));
        }
        agent.setState(AgentState.IDLE);
        agent.setCheckpointPublisher(this::saveCheckpoint);
    }

    public synchronized void saveCheckpoint(AgentRunCheckpoint checkpoint) {
        if (checkpoint == null || isBlank(checkpoint.runId())) {
            return;
        }
        AgentRunData run = getRun(checkpoint.runId());
        if (run == null) {
            run = new AgentRunData();
            run.runId = checkpoint.runId();
            run.createTime = System.currentTimeMillis();
            run.steps = new ArrayList<>();
        }
        run.userPrompt = checkpoint.userPrompt();
        run.state = checkpoint.state();
        run.currentStep = checkpoint.currentStep();
        run.maxSteps = checkpoint.maxSteps();
        run.messages = checkpoint.messageList() == null ? new ArrayList<>() : new ArrayList<>(checkpoint.messageList());
        run.errorMessage = checkpoint.errorMessage();
        run.updateTime = System.currentTimeMillis();
        if (!isBlank(checkpoint.stepResult()) && checkpoint.currentStep() > 0) {
            upsertStep(run, checkpoint.currentStep(), checkpoint.stepResult(), run.updateTime);
        }
        saveRun(run);
    }

    public synchronized AgentRunData getRun(String runId) {
        File file = getRunFile(runId);
        if (!file.exists()) {
            return null;
        }
        try (Input input = new Input(new FileInputStream(file))) {
            return kryo.readObject(input, AgentRunData.class);
        } catch (Exception e) {
            return null;
        }
    }

    public synchronized AgentRunSummary getLatestUnfinishedRun(String appType, String chatId) {
        return listRuns().stream()
                .filter(run -> isBlank(appType) || appType.equals(run.appType))
                .filter(run -> isBlank(chatId) || chatId.equals(run.chatId))
                .filter(run -> run.state == AgentState.RUNNING || run.state == AgentState.ERROR || run.state == AgentState.IDLE)
                .max(Comparator.comparingLong(run -> run.updateTime))
                .map(this::toSummary)
                .orElse(null);
    }

    public synchronized AgentRunSummary getRunSummary(String runId) {
        AgentRunData run = getRun(runId);
        return run == null ? null : toSummary(run);
    }

    public synchronized void cancelRun(String runId) {
        AgentRunData run = getRun(runId);
        if (run == null) {
            return;
        }
        run.state = AgentState.CANCELED;
        run.updateTime = System.currentTimeMillis();
        saveRun(run);
    }

    private List<AgentRunData> listRuns() {
        File[] files = baseDir.listFiles((dir, name) -> name.endsWith(".kryo"));
        if (files == null) {
            return List.of();
        }
        List<AgentRunData> runs = new ArrayList<>();
        for (File file : files) {
            try (Input input = new Input(new FileInputStream(file))) {
                AgentRunData run = kryo.readObject(input, AgentRunData.class);
                if (run != null) {
                    runs.add(run);
                }
            } catch (Exception ignored) {
            }
        }
        return runs;
    }

    private void upsertStep(AgentRunData run, int stepNumber, String result, long time) {
        if (run.steps == null) {
            run.steps = new ArrayList<>();
        }
        for (AgentStepData step : run.steps) {
            if (step.stepNumber == stepNumber) {
                step.result = result;
                step.time = time;
                return;
            }
        }
        AgentStepData step = new AgentStepData();
        step.stepNumber = stepNumber;
        step.result = result;
        step.time = time;
        run.steps.add(step);
    }

    private AgentRunSummary toSummary(AgentRunData run) {
        return new AgentRunSummary(
                run.runId,
                run.appType,
                run.chatId,
                run.userPrompt,
                run.state == null ? AgentState.IDLE : run.state,
                run.currentStep,
                run.maxSteps,
                run.createTime,
                run.updateTime,
                run.errorMessage,
                run.steps == null ? 0 : run.steps.size(),
                run.skillId
        );
    }

    private void saveRun(AgentRunData run) {
        try (Output output = new Output(new FileOutputStream(getRunFile(run.runId)))) {
            kryo.writeObject(output, run);
        } catch (IOException e) {
            throw new RuntimeException("保存 Agent 任务失败", e);
        }
    }

    private File getRunFile(String runId) {
        return new File(baseDir, safeName(runId) + ".kryo");
    }

    private String safeName(String value) {
        return value == null ? "" : value.replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    public static class AgentRunData {
        public String runId;
        public String appType;
        public String chatId;
        public String userPrompt;
        public String skillId;
        public AgentState state;
        public int currentStep;
        public int maxSteps;
        public List<Message> messages;
        public List<AgentStepData> steps;
        public long createTime;
        public long updateTime;
        public String errorMessage;
    }

    public static class AgentStepData {
        public int stepNumber;
        public String result;
        public long time;
    }

    public record AgentRunSummary(
            String runId,
            String appType,
            String chatId,
            String userPrompt,
            AgentState state,
            int currentStep,
            int maxSteps,
            long createTime,
            long updateTime,
            String errorMessage,
            int stepCount,
            String skillId
    ) {
    }
}
