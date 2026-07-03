<template>
  <div class="super-agent-container">
    <div class="header">
      <div class="back-button" @click="goBack">返回</div>
      <h1 class="title">AI超级智能体</h1>
      <div class="header-actions">
        <button class="history-button" @click="goHistory">历史</button>
        <div class="chat-id">会话ID: {{ chatId }}</div>
      </div>
    </div>
    
    <div class="content-wrapper">
      <div class="chat-area">
        <ChatRoom 
          :messages="messages" 
          :connection-status="connectionStatus"
          ai-type="super"
          :show-deep-thinking-toggle="true"
          :deep-thinking="deepThinking"
          @send-message="sendMessage"
          @update-deep-thinking="deepThinking = $event"
        />
      </div>
    </div>
    
    <div class="footer-container">
      <AppFooter />
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted, onBeforeUnmount } from 'vue'
import { useRouter } from 'vue-router'
import { useHead } from '@vueuse/head'
import ChatRoom from '../components/ChatRoom.vue'
import AppFooter from '../components/AppFooter.vue'
import { chatWithManus } from '../api'

// 设置页面标题和元数据
useHead({
  title: 'AI超级智能体 - AI超级智能体应用平台',
  meta: [
    {
      name: 'description',
      content: 'AI超级智能体是AI超级智能体应用平台的全能助手，能解答各类专业问题，提供精准建议和解决方案'
    },
    {
      name: 'keywords',
      content: 'AI超级智能体,智能助手,专业问答,AI问答,专业建议,AI智能体'
    }
  ]
})

const router = useRouter()
const messages = ref([])
const chatId = ref('')
const connectionStatus = ref('disconnected')
const deepThinking = ref(true)
let eventSource = null

const closeEventSource = () => {
  if (!eventSource) return
  eventSource.onmessage = null
  eventSource.onerror = null
  eventSource.close()
  eventSource = null
}

const generateChatId = () => {
  return 'super_' + Math.random().toString(36).substring(2, 10)
}

// 添加消息到列表
const addMessage = (content, isUser, type = '') => {
  messages.value.push({
    content,
    isUser,
    type,
    time: new Date().getTime()
  })
}

// 发送消息
const sendMessage = (message) => {
  addMessage(message, true, 'user-question')
  
  // 连接SSE
  closeEventSource()
  
  // 设置连接状态
  connectionStatus.value = 'connecting'
  
  const thinkingStartTime = Date.now()
  let streamQueue = Promise.resolve()
  let streamCompleted = false
  let thinkingMessage = null
  let answerMessage = null
  if (deepThinking.value) {
    thinkingMessage = {
      content: '',
      isUser: false,
      type: 'ai-thinking',
      elapsedSeconds: 0,
      done: false,
      time: new Date().getTime()
    }
    messages.value.push(thinkingMessage)
  }
  
  eventSource = chatWithManus(message, chatId.value, deepThinking.value)
  const currentEventSource = eventSource
  
  // 监听SSE消息
  currentEventSource.onmessage = (event) => {
    const data = event.data
    
    if (data && data !== '[DONE]') {
      if (deepThinking.value && isThinkingChunk(data)) {
        streamQueue = streamQueue.then(() => {
          const thinkingText = normalizeThinkingChunk(data)
          if (!thinkingText) return
          if (thinkingMessage.content) {
            thinkingMessage.content += ' '
          }
          return streamText((chunk) => {
            thinkingMessage.content += chunk
            thinkingMessage.elapsedSeconds = Math.max(1, Math.round((Date.now() - thinkingStartTime) / 1000))
          }, thinkingText)
        })
      } else {
        if (!answerMessage) {
          answerMessage = {
            content: '',
            isUser: false,
            type: 'ai-answer',
            time: new Date().getTime()
          }
          messages.value.push(answerMessage)
        }
        if (thinkingMessage) {
          thinkingMessage.done = true
          thinkingMessage.elapsedSeconds = Math.max(1, Math.round((Date.now() - thinkingStartTime) / 1000))
        }
        answerMessage.content += stripStepPrefix(data)
      }
    }
    
    if (data === '[DONE]') {
      streamCompleted = true
      streamQueue = streamQueue.then(() => {
        if (thinkingMessage) {
          thinkingMessage.done = true
          thinkingMessage.elapsedSeconds = Math.max(1, Math.round((Date.now() - thinkingStartTime) / 1000))
        }
        // 完成后关闭连接
        connectionStatus.value = 'disconnected'
        currentEventSource.close()
        if (eventSource === currentEventSource) {
          eventSource = null
        }
      })
    }
  }
  
  // 监听SSE错误
  currentEventSource.onerror = (error) => {
    currentEventSource.close()
    if (eventSource === currentEventSource) {
      eventSource = null
    }

    if (streamCompleted) {
      connectionStatus.value = 'disconnected'
      return
    }

    console.error('SSE Error:', error)
    connectionStatus.value = 'error'
    addMessage('连接出现异常，请稍后重试。', false, 'ai-error')
  }
}

const streamText = (appendChunk, text) => {
  return new Promise(resolve => {
    const content = text || ''
    const chunkSize = content.length > 800 ? 8 : content.length > 300 ? 4 : 2
    let index = 0

    const tick = () => {
      if (index >= content.length) {
        resolve()
        return
      }
      appendChunk(content.slice(index, index + chunkSize))
      index += chunkSize
      setTimeout(tick, 10)
    }

    tick()
  })
}

const isThinkingChunk = (content) => {
  return /^(思考|行动|观察)[:：]/s.test(content)
    || /^Step\s+\d+:\s*(思考[:：]|工具.+返回的结果[:：])/s.test(content)
}

const stripStepPrefix = (content) => {
  return content.replace(/^Step\s+\d+:\s*/s, '')
}

const normalizeThinkingChunk = (content) => {
  return stripStepPrefix(content)
    .replace(/\s+/g, ' ')
    .trim()
}

// 返回主页
const goBack = () => {
  router.push('/')
}

const goHistory = () => {
  router.push('/history?appType=super')
}

// 页面加载时添加欢迎消息
onMounted(() => {
  chatId.value = generateChatId()
  // 添加欢迎消息
  addMessage('你好，我是AI超级智能体。我可以解答各类问题，提供专业建议，请问有什么可以帮助你的吗？', false)
})

// 组件销毁前关闭SSE连接
onBeforeUnmount(() => {
  closeEventSource()
})
</script>

<style scoped>
.super-agent-container {
  display: grid;
  grid-template-rows: auto minmax(0, 1fr) auto;
  min-height: 100vh;
  background-color: #f9fbff;
}

.header {
  display: grid;
  grid-template-columns: 1fr auto 1fr;
  align-items: center;
  padding: 16px 24px;
  background-color: #3f51b5;
  color: white;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.1);
  position: sticky;
  top: 0;
  z-index: 10;
}

.back-button {
  font-size: 16px;
  cursor: pointer;
  display: flex;
  align-items: center;
  transition: opacity 0.2s;
  justify-self: start;
}

.back-button:hover {
  opacity: 0.8;
}

.back-button:before {
  content: '←';
  margin-right: 8px;
}

.title {
  font-size: 20px;
  font-weight: bold;
  margin: 0;
  text-align: center;
  justify-self: center;
}

.header-actions {
  display: flex;
  align-items: center;
  justify-self: end;
  gap: 16px;
}

.history-button {
  color: white;
  background: rgba(255, 255, 255, 0.18);
  border: 1px solid rgba(255, 255, 255, 0.35);
  border-radius: 16px;
  padding: 6px 14px;
  font-size: 14px;
}

.history-button:hover {
  background: rgba(255, 255, 255, 0.28);
}

.chat-id {
  font-size: 14px;
  opacity: 0.8;
  justify-self: end;
}

.content-wrapper {
  display: flex;
  flex-direction: column;
  min-height: 0;
}

.chat-area {
  display: flex;
  flex: 1;
  padding: 16px;
  overflow: hidden;
  position: relative;
  min-height: 0;
}

.footer-container {
  margin-top: auto;
}

/* 响应式样式 */
@media (max-width: 768px) {
  .header {
    padding: 12px 16px;
  }
  
  .title {
    font-size: 18px;
  }

  .chat-id {
    font-size: 12px;
  }
  
  .chat-area {
    padding: 12px;
    min-height: 0;
  }
}

@media (max-width: 480px) {
  .header {
    padding: 10px 12px;
  }
  
  .back-button {
    font-size: 14px;
  }
  
  .title {
    font-size: 16px;
  }

  .chat-id {
    display: none;
  }

  .history-button {
    padding: 5px 10px;
    font-size: 13px;
  }
  
  .chat-area {
    padding: 8px;
    min-height: 0;
  }
}
</style> 
