<template>
  <div class="history-page">
    <header class="history-header">
      <button class="back-button" @click="goBack">返回</button>
      <h1>历史对话</h1>
      <div class="filter-tabs">
        <button
          v-for="item in filters"
          :key="item.value"
          :class="{ active: appType === item.value }"
          @click="changeFilter(item.value)"
        >
          {{ item.label }}
        </button>
      </div>
    </header>

    <main class="history-content">
      <aside class="conversation-list">
        <div v-if="loadingList" class="empty-state">加载中...</div>
        <div v-else-if="histories.length === 0" class="empty-state">暂无历史对话</div>
        <template v-else>
          <button
            v-for="item in histories"
            :key="`${item.appType}_${item.chatId}`"
            class="conversation-item"
            :class="{ selected: selectedKey === `${item.appType}_${item.chatId}` }"
            @click="selectConversation(item)"
          >
            <div class="conversation-top">
              <span class="conversation-title">{{ item.title }}</span>
              <span class="conversation-type">{{ appTypeLabel(item.appType) }}</span>
            </div>
            <div class="conversation-preview">{{ item.lastMessage || '暂无内容' }}</div>
            <div class="conversation-meta">
              <span>{{ formatTime(item.updateTime) }}</span>
              <span>{{ item.messageCount }} 条</span>
            </div>
          </button>
        </template>
      </aside>

      <section class="conversation-detail">
        <div v-if="loadingDetail" class="empty-state">加载中...</div>
        <div v-else-if="!currentHistory" class="empty-state">请选择一条历史对话</div>
        <template v-else>
          <div class="detail-header">
            <div>
              <h2>{{ currentTitle }}</h2>
              <p>{{ appTypeLabel(currentHistory.appType) }} · 会话ID: {{ currentHistory.chatId }}</p>
            </div>
          </div>

          <div class="message-list">
            <div
              v-for="(message, index) in currentHistory.messages"
              :key="index"
              class="history-message"
              :class="message.role"
            >
              <div class="message-role">{{ message.role === 'user' ? '我' : 'AI' }}</div>
              <div class="message-bubble">
                <div class="message-content">
                  <MarkdownContent :content="message.content" />
                </div>
                <div class="message-time">{{ formatTime(message.time) }}</div>
              </div>
            </div>
          </div>
        </template>
      </section>
    </main>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useHead } from '@vueuse/head'
import { getConversationHistories, getConversationHistory } from '../api'
import MarkdownContent from '../components/MarkdownContent.vue'

useHead({
  title: '历史对话 - AI超级智能体应用平台'
})

const route = useRoute()
const router = useRouter()

const filters = [
  { label: '全部', value: '' },
  { label: '恋爱大师', value: 'love' },
  { label: '超级智能体', value: 'super' }
]

const appType = ref(route.query.appType || '')
const histories = ref([])
const currentHistory = ref(null)
const loadingList = ref(false)
const loadingDetail = ref(false)
const selectedKey = ref('')

const currentTitle = computed(() => {
  const firstUserMessage = currentHistory.value?.messages?.find(message => message.role === 'user')
  return firstUserMessage?.content || '历史对话'
})

const loadHistories = async () => {
  loadingList.value = true
  currentHistory.value = null
  selectedKey.value = ''
  try {
    const { data } = await getConversationHistories(appType.value)
    histories.value = data || []
    if (histories.value.length > 0) {
      await selectConversation(histories.value[0])
    }
  } finally {
    loadingList.value = false
  }
}

const selectConversation = async (item) => {
  selectedKey.value = `${item.appType}_${item.chatId}`
  loadingDetail.value = true
  try {
    const { data } = await getConversationHistory(item.chatId, item.appType)
    currentHistory.value = data
  } finally {
    loadingDetail.value = false
  }
}

const changeFilter = async (value) => {
  appType.value = value
  await router.replace({ path: '/history', query: value ? { appType: value } : {} })
  await loadHistories()
}

const goBack = () => {
  router.push('/')
}

const appTypeLabel = (type) => {
  if (type === 'love') return '恋爱大师'
  if (type === 'super') return '超级智能体'
  return '未知应用'
}

const formatTime = (time) => {
  if (!time) return ''
  return new Date(time).toLocaleString('zh-CN', {
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit'
  })
}

onMounted(loadHistories)
</script>

<style scoped>
.history-page {
  display: grid;
  grid-template-rows: auto minmax(0, 1fr);
  min-height: 100vh;
  background: #f3f6fb;
}

.history-header {
  display: grid;
  grid-template-columns: 1fr auto 1fr;
  align-items: center;
  gap: 16px;
  padding: 16px 24px;
  background: #26324f;
  color: white;
}

.history-header h1 {
  margin: 0;
  font-size: 22px;
}

.back-button {
  justify-self: start;
  color: white;
  background: transparent;
  border: none;
  font-size: 16px;
}

.back-button::before {
  content: '←';
  margin-right: 8px;
}

.filter-tabs {
  justify-self: end;
  display: flex;
  gap: 8px;
}

.filter-tabs button {
  color: rgba(255, 255, 255, 0.82);
  background: rgba(255, 255, 255, 0.12);
  border: 1px solid rgba(255, 255, 255, 0.18);
  border-radius: 16px;
  padding: 6px 14px;
}

.filter-tabs button.active {
  color: #26324f;
  background: white;
}

.history-content {
  display: grid;
  grid-template-columns: minmax(280px, 360px) minmax(0, 1fr);
  gap: 16px;
  min-height: 0;
  padding: 16px;
}

.conversation-list,
.conversation-detail {
  min-height: 0;
  overflow: auto;
  background: white;
  border: 1px solid #e8edf5;
  border-radius: 8px;
}

.conversation-list {
  padding: 8px;
}

.conversation-item {
  width: 100%;
  display: block;
  padding: 14px;
  margin-bottom: 8px;
  text-align: left;
  background: #f8fafc;
  border: 1px solid transparent;
  border-radius: 8px;
}

.conversation-item.selected {
  background: #eef5ff;
  border-color: #79aef8;
}

.conversation-top,
.conversation-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.conversation-title {
  font-weight: 600;
  color: #1f2937;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.conversation-type {
  flex-shrink: 0;
  color: #2563eb;
  font-size: 12px;
}

.conversation-preview {
  margin: 8px 0;
  color: #64748b;
  font-size: 14px;
  line-height: 1.4;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.conversation-meta {
  color: #94a3b8;
  font-size: 12px;
}

.conversation-detail {
  display: flex;
  flex-direction: column;
}

.detail-header {
  padding: 18px 22px;
  border-bottom: 1px solid #e8edf5;
}

.detail-header h2 {
  margin: 0 0 6px;
  font-size: 20px;
  color: #1f2937;
}

.detail-header p {
  margin: 0;
  color: #64748b;
  font-size: 14px;
}

.message-list {
  flex: 1;
  overflow: auto;
  padding: 22px;
}

.history-message {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  margin-left: 0;
  margin-right: auto;
  margin-bottom: 18px;
  max-width: 86%;
}

.history-message.user {
  margin-left: auto;
  margin-right: 0;
  flex-direction: row-reverse;
}

.message-role {
  flex-shrink: 0;
  width: 36px;
  height: 36px;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  color: white;
  background: #64748b;
  font-weight: 600;
}

.history-message.user .message-role {
  background: #2563eb;
}

.message-bubble {
  padding: 12px 14px;
  border-radius: 8px;
  background: #f1f5f9;
  color: #1f2937;
  text-align: left;
  word-break: break-word;
}

.history-message.user .message-bubble {
  background: #2563eb;
  color: white;
}

.message-content {
  line-height: 1.6;
}

.message-content :deep(.markdown-content a) {
  color: inherit;
}

.message-time {
  margin-top: 8px;
  opacity: 0.65;
  font-size: 12px;
  text-align: left;
}

.empty-state {
  display: flex;
  min-height: 220px;
  align-items: center;
  justify-content: center;
  color: #94a3b8;
}

@media (max-width: 768px) {
  .history-header {
    grid-template-columns: 1fr;
  }

  .history-header h1,
  .filter-tabs,
  .back-button {
    justify-self: start;
  }

  .history-content {
    grid-template-columns: 1fr;
  }

  .conversation-list {
    max-height: 320px;
  }

  .history-message {
    max-width: 96%;
  }
}
</style>
