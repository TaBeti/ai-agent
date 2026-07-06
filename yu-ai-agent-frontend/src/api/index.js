import axios from 'axios'

// 根据环境变量设置 API 基础 URL
const API_BASE_URL = '/api' // 开发和生产环境都使用相对路径,通过Vite代理转发

// 创建axios实例
const request = axios.create({
  baseURL: API_BASE_URL,
  timeout: 60000
})

// 封装SSE连接
export const connectSSE = (url, params, onMessage, onError) => {
  // 构建带参数的URL
  const queryString = Object.keys(params)
    .map(key => `${encodeURIComponent(key)}=${encodeURIComponent(params[key])}`)
    .join('&')
  
  const fullUrl = `${API_BASE_URL}${url}?${queryString}`
  
  // 创建EventSource
  const eventSource = new EventSource(fullUrl)
  
  eventSource.onmessage = event => {
    let data = event.data
    
    // 检查是否是特殊标记
    if (data === '[DONE]') {
      if (onMessage) onMessage('[DONE]')
    } else {
      // 处理普通消息
      if (onMessage) onMessage(data)
    }
  }
  
  eventSource.onerror = error => {
    if (onError) onError(error)
    eventSource.close()
  }
  
  // 返回eventSource实例，以便后续可以关闭连接
  return eventSource
}

// AI恋爱大师聊天
export const chatWithLoveApp = (message, chatId) => {
  return connectSSE('/ai/love_app/chat/sse', { message, chatId })
}

// AI超级智能体聊天
export const chatWithManus = (message, chatId, deepThinking = false, skillId = '') => {
  return connectSSE('/ai/manus/chat', {
    message,
    chatId,
    deepThinking,
    ...(skillId ? { skillId } : {})
  })
}

// 恢复 AI 超级智能体任务
export const resumeManusRun = (runId, deepThinking = false) => {
  return connectSSE(`/ai/agent/runs/${encodeURIComponent(runId)}/resume`, { deepThinking })
}

// 查询最近未完成的 Agent 任务
export const getLatestAgentRun = (appType = 'super', chatId = '') => {
  return request.get('/ai/agent/runs/latest', {
    params: { appType, chatId }
  })
}

// 查询可用 Skill 列表
export const getSkills = () => {
  return request.get('/ai/skills')
}

// 查询历史对话列表
export const getConversationHistories = (appType = '') => {
  return request.get('/ai/history/list', {
    params: appType ? { appType } : {}
  })
}

// 查询历史对话详情
export const getConversationHistory = (chatId, appType = '') => {
  return request.get(`/ai/history/${encodeURIComponent(chatId)}`, {
    params: appType ? { appType } : {}
  })
}

export default {
  chatWithLoveApp,
  chatWithManus,
  resumeManusRun,
  getLatestAgentRun,
  getSkills,
  getConversationHistories,
  getConversationHistory
} 
