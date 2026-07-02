<template>
  <div class="chat-container" :class="{ 'has-tools': showDeepThinkingToggle }">
    <!-- 聊天记录区域 -->
    <div class="chat-messages" ref="messagesContainer">
      <div v-for="(msg, index) in messages" :key="index" class="message-wrapper">
        <!-- AI消息 -->
        <div v-if="!msg.isUser && msg.type === 'ai-thinking'"
             class="message ai-message thinking-message">
          <div class="avatar ai-avatar">
            <AiAvatarFallback :type="aiType" />
          </div>
          <div class="thinking-panel">
            <button class="thinking-header" @click="toggleThinking(index)">
              <span class="thinking-icon">✦</span>
              <span>{{ msg.done ? '已思考' : '思考中' }}</span>
              <span v-if="msg.elapsedSeconds">（用时 {{ msg.elapsedSeconds }} 秒）</span>
              <span class="thinking-arrow">{{ isThinkingExpanded(index) ? '⌃' : '⌄' }}</span>
            </button>
            <div v-if="isThinkingExpanded(index)" class="thinking-steps">
              <div v-for="(step, stepIndex) in msg.steps" :key="stepIndex" class="thinking-step">
                <div class="step-title">{{ formatThinkingStep(step).title }}</div>
                <div class="step-content">{{ formatThinkingStep(step).content }}</div>
              </div>
              <div v-if="msg.steps.length === 0" class="step-content">正在规划下一步...</div>
            </div>
          </div>
        </div>

        <div v-else-if="!msg.isUser" 
             class="message ai-message" 
             :class="[msg.type]">
          <div class="avatar ai-avatar">
            <AiAvatarFallback :type="aiType" />
          </div>
          <div class="message-bubble">
            <div class="message-content">
              {{ msg.content }}
              <span v-if="connectionStatus === 'connecting' && index === messages.length - 1" class="typing-indicator">▋</span>
            </div>
            <div class="message-time">{{ formatTime(msg.time) }}</div>
          </div>
        </div>
        
        <!-- 用户消息 -->
        <div v-else class="message user-message" :class="[msg.type]">
          <div class="message-bubble">
            <div class="message-content">{{ msg.content }}</div>
            <div class="message-time">{{ formatTime(msg.time) }}</div>
          </div>
          <div class="avatar user-avatar">
            <div class="avatar-placeholder">我</div>
          </div>
        </div>
      </div>
    </div>

    <!-- 输入区域 -->
    <div class="chat-input-container" :class="{ 'with-tools': showDeepThinkingToggle }">
      <div v-if="showDeepThinkingToggle" class="chat-tools">
        <button
          class="thinking-toggle"
          :class="{ active: deepThinking }"
          :disabled="connectionStatus === 'connecting'"
          @click="$emit('update-deep-thinking', !deepThinking)"
        >
          深度思考
        </button>
      </div>
      <div class="chat-input">
        <textarea 
          v-model="inputMessage" 
          @keydown.enter.prevent="sendMessage"
          placeholder="请输入消息..." 
          class="input-box"
          :disabled="connectionStatus === 'connecting'"
        ></textarea>
        <button 
          @click="sendMessage" 
          class="send-button"
          :disabled="connectionStatus === 'connecting' || !inputMessage.trim()"
        >发送</button>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted, nextTick, watch, computed } from 'vue'
import AiAvatarFallback from './AiAvatarFallback.vue'

const props = defineProps({
  messages: {
    type: Array,
    default: () => []
  },
  connectionStatus: {
    type: String,
    default: 'disconnected'
  },
  aiType: {
    type: String,
    default: 'default'  // 'love' 或 'super'
  },
  showDeepThinkingToggle: {
    type: Boolean,
    default: false
  },
  deepThinking: {
    type: Boolean,
    default: false
  }
})

const emit = defineEmits(['send-message', 'update-deep-thinking'])

const inputMessage = ref('')
const messagesContainer = ref(null)
const expandedThinkingIndexes = ref(new Set())

// 根据AI类型选择不同头像
const aiAvatar = computed(() => {
  return props.aiType === 'love' 
    ? '/ai-love-avatar.png'  // 恋爱大师头像
    : '/ai-super-avatar.png' // 超级智能体头像
})

// 发送消息
const sendMessage = () => {
  if (!inputMessage.value.trim()) return
  
  emit('send-message', inputMessage.value)
  inputMessage.value = ''
}

const toggleThinking = (index) => {
  const next = new Set(expandedThinkingIndexes.value)
  if (next.has(index)) {
    next.delete(index)
  } else {
    next.add(index)
  }
  expandedThinkingIndexes.value = next
}

const isThinkingExpanded = (index) => {
  return !expandedThinkingIndexes.value.has(index)
}

const formatThinkingStep = (step) => {
  const text = (step || '').replace(/^Step\s+\d+:\s*/s, '').trim()
  if (/^思考[:：]/.test(text)) {
    return {
      title: '思考',
      content: text.replace(/^思考[:：]\s*/, '')
    }
  }

  if (/^行动[:：]/.test(text)) {
    return {
      title: '行动',
      content: text.replace(/^行动[:：]\s*/, '')
    }
  }

  if (/^观察[:：]/.test(text)) {
    return {
      title: '观察',
      content: text.replace(/^观察[:：]\s*/, '')
    }
  }

  const toolMatch = text.match(/^工具(.+?) 返回的结果[:：]\s*(.*)$/s)
  if (!toolMatch) {
    return {
      title: '整理思路',
      content: text || '继续分析问题'
    }
  }

  const toolName = toolMatch[1]
  const toolOutput = toolMatch[2] || ''
  if (toolName.includes('searchWeb')) {
    const normalized = toolOutput.replace(/\\"/g, '"').replace(/&#039;/g, "'")
    const titles = [...normalized.matchAll(/"title"\s*:\s*"([^"]+)"/g)]
      .map(match => match[1])
      .filter(Boolean)
    const uniqueTitles = [...new Set(titles)].slice(0, 3)
    return {
      title: '搜索网页',
      content: uniqueTitles.length > 0
        ? `检索到 ${titles.length || uniqueTitles.length} 条相关结果：${uniqueTitles.join('；')}`
        : '检索网页并整理相关信息'
    }
  }

  if (toolName.includes('terminate')) {
    return {
      title: '完成任务',
      content: '已结束工具调用，准备输出最终答案'
    }
  }

  return {
    title: `调用工具 ${toolName}`,
    content: '工具执行完成，已把结果纳入后续回答'
  }
}

// 格式化时间
const formatTime = (timestamp) => {
  const date = new Date(timestamp)
  return date.toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit' })
}

// 自动滚动到底部
const scrollToBottom = async () => {
  await nextTick()
  if (messagesContainer.value) {
    messagesContainer.value.scrollTop = messagesContainer.value.scrollHeight
  }
}

// 监听消息变化与内容变化，自动滚动
watch(() => props.messages.length, () => {
  scrollToBottom()
})

watch(() => props.messages.map(m => `${m.content || ''}${(m.steps || []).join('')}`).join(''), () => {
  scrollToBottom()
})

onMounted(() => {
  scrollToBottom()
})
</script>

<style scoped>
.chat-container {
  display: flex;
  flex-direction: column;
  flex: 1;
  width: 100%;
  min-height: 0;
  background-color: #f5f5f5;
  border-radius: 8px;
  overflow: hidden;
  position: relative;
}

.chat-messages {
  flex: 1;
  overflow-y: auto;
  padding: 16px;
  padding-bottom: 80px; /* 为输入框留出空间 */
  display: flex;
  flex-direction: column;
  align-items: stretch;
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  bottom: 72px; /* 与输入框高度相匹配 */
}

.chat-container.has-tools .chat-messages {
  bottom: 86px;
}

.message-wrapper {
  margin-bottom: 16px;
  display: flex;
  flex-direction: column;
  width: 100%;
}

.message {
  display: flex;
  align-items: flex-start;
  max-width: 92%;
  margin-bottom: 8px;
}

.user-message {
  margin-left: auto; /* 用户消息靠右 */
  flex-direction: row; /* 正常顺序，先气泡后头像 */
}

.ai-message {
  margin-right: auto; /* AI消息靠左 */
}

.avatar {
  width: 36px;
  height: 36px;
  border-radius: 50%;
  overflow: hidden;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: center;
}

.user-avatar {
  margin-left: 8px; /* 用户头像在右侧，左边距 */
}

.ai-avatar {
  margin-right: 8px; /* AI头像在左侧，右边距 */
}

.avatar-placeholder {
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  background-color: #007bff;
  color: white;
  font-weight: bold;
}

.message-bubble {
  padding: 12px;
  border-radius: 18px;
  position: relative;
  word-wrap: break-word;
  min-width: 100px; /* 最小宽度 */
  max-width: 100%;
  text-align: left;
}

.thinking-message {
  max-width: 78%;
}

.thinking-panel {
  width: 100%;
  color: #5b6472;
  text-align: left;
}

.thinking-header {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  color: #536173;
  background: transparent;
  border: none;
  padding: 4px 0;
  font-size: 16px;
  text-align: left;
}

.thinking-icon {
  color: #3f51ff;
}

.thinking-arrow {
  font-size: 14px;
  color: #7b8493;
}

.thinking-steps {
  margin-top: 8px;
  padding-left: 14px;
  border-left: 1px solid #d9dee7;
}

.thinking-step {
  margin-bottom: 12px;
}

.step-title {
  color: #4b5563;
  font-weight: 600;
  margin-bottom: 4px;
}

.step-content {
  color: #6b7280;
  line-height: 1.6;
  text-align: left;
  white-space: pre-wrap;
}

.user-message .message-bubble {
  background-color: #007bff;
  color: white;
  border-bottom-right-radius: 4px;
  text-align: left;
}

.ai-message .message-bubble {
  background-color: #e9e9eb;
  color: #333;
  border-bottom-left-radius: 4px;
  text-align: left;
}

.message-content {
  font-size: 16px;
  line-height: 1.5;
  white-space: pre-wrap;
  text-align: left;
}

.message-time {
  font-size: 12px;
  opacity: 0.7;
  margin-top: 4px;
  text-align: right;
}

.chat-input-container {
  position: absolute;
  bottom: 0;
  left: 0;
  right: 0;
  background-color: white;
  border-top: 1px solid #e0e0e0;
  z-index: 100;
  height: 72px; /* 固定高度 */
  box-shadow: 0 -2px 10px rgba(0, 0, 0, 0.05);
}

.chat-input-container.with-tools {
  height: 86px;
}

.chat-tools {
  display: flex;
  align-items: center;
  padding: 8px 16px 2px;
}

.thinking-toggle {
  color: #5f6b7a;
  background: #f4f6f9;
  border: 1px solid #dfe5ee;
  border-radius: 16px;
  padding: 4px 12px;
  font-size: 14px;
  line-height: 1.2;
}

.thinking-toggle.active {
  color: #2452d9;
  background: #eef4ff;
  border-color: #94b8ff;
}

.chat-input {
  display: flex;
  padding: 16px;
  height: 100%;
  box-sizing: border-box;
  align-items: center;
}

.chat-input-container.with-tools .chat-input {
  height: auto;
  padding: 4px 16px 10px;
}

.input-box {
  flex-grow: 1;
  border: 1px solid #ddd;
  border-radius: 20px;
  padding: 10px 16px;
  font-size: 16px;
  resize: none;
  min-height: 20px;
  max-height: 40px; /* 限制高度 */
  outline: none;
  transition: border-color 0.3s;
  overflow-y: auto;
  scrollbar-width: none; /* Firefox */
  -ms-overflow-style: none; /* IE & Edge */
}

/* 隐藏Webkit浏览器的滚动条 */
.input-box::-webkit-scrollbar {
  display: none;
}

.input-box:focus {
  border-color: #007bff;
}

.send-button {
  margin-left: 12px;
  background-color: #007bff;
  color: white;
  border: none;
  border-radius: 20px;
  padding: 0 20px;
  font-size: 16px;
  cursor: pointer;
  transition: background-color 0.3s;
  height: 40px;
  align-self: center;
}

.send-button:hover:not(:disabled) {
  background-color: #0069d9;
}

.typing-indicator {
  display: inline-block;
  animation: blink 0.7s infinite;
  margin-left: 2px;
}

@keyframes blink {
  0% { opacity: 0; }
  50% { opacity: 1; }
  100% { opacity: 0; }
}

.input-box:disabled, .send-button:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

/* 响应式设计 */
@media (max-width: 768px) {
  .message {
    max-width: 98%;
  }
  
  .message-content {
    font-size: 15px;
  }
  
  .chat-input {
    padding: 12px;
  }

  .chat-input-container.with-tools .chat-input {
    padding: 3px 12px 8px;
  }
  
  .input-box {
    padding: 8px 12px;
  }
  
  .send-button {
    padding: 0 15px;
    font-size: 14px;
  }
}

@media (max-width: 480px) {
  .avatar {
    width: 32px;
    height: 32px;
  }
  
  .message-bubble {
    padding: 10px;
  }
  
  .message-content {
    font-size: 14px;
  }
  
  .chat-input-container {
    height: 64px;
  }

  .chat-input-container.with-tools {
    height: 82px;
  }
  
  .chat-messages {
    bottom: 64px;
  }

  .chat-container.has-tools .chat-messages {
    bottom: 82px;
  }
}

/* 新增：不同类型消息的样式 */
.ai-answer {
  animation: fadeIn 0.3s ease-in-out;
}

.ai-final {
  /* 最终回答，可以有不同的样式，例如边框高亮等 */
}

.ai-error {
  opacity: 0.7;
}

.user-question {
  /* 用户提问的特殊样式 */
}

/* 连续消息气泡样式 */
.ai-message + .ai-message {
  margin-top: 4px;
}

.ai-message + .ai-message .avatar {
  visibility: hidden;
}

.ai-message + .ai-message .message-bubble {
  border-top-left-radius: 10px;
}
</style> 
