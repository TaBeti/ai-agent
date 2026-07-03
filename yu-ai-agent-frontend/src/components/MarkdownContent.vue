<template>
  <div class="markdown-content" v-html="renderedHtml"></div>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  content: {
    type: String,
    default: ''
  }
})

const escapeHtml = (value) => {
  return String(value ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;')
}

const sanitizeHref = (href) => {
  const value = String(href || '').trim()
  if (/^(https?:|mailto:|\/|#)/i.test(value)) {
    return escapeHtml(value)
  }
  return '#'
}

const renderInline = (text) => {
  const codeSpans = []
  let html = escapeHtml(text).replace(/`([^`]+)`/g, (_, code) => {
    const token = `%%CODESPAN${codeSpans.length}%%`
    codeSpans.push(`<code>${code}</code>`)
    return token
  })

  html = html
    .replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>')
    .replace(/__([^_]+)__/g, '<strong>$1</strong>')
    .replace(/\*([^*\n]+)\*/g, '<em>$1</em>')
    .replace(/_([^_\n]+)_/g, '<em>$1</em>')
    .replace(/~~([^~]+)~~/g, '<del>$1</del>')
    .replace(/\[([^\]]+)\]\(([^)\s]+)\)/g, (_, label, href) => {
      return `<a href="${sanitizeHref(href)}" target="_blank" rel="noopener noreferrer">${label}</a>`
    })

  codeSpans.forEach((code, index) => {
    html = html.replace(`%%CODESPAN${index}%%`, code)
  })

  return html
}

const isTableSeparator = (line) => {
  return /^\s*\|?\s*:?-{3,}:?\s*(\|\s*:?-{3,}:?\s*)+\|?\s*$/.test(line)
}

const splitTableRow = (line) => {
  return line
    .trim()
    .replace(/^\|/, '')
    .replace(/\|$/, '')
    .split('|')
    .map(cell => cell.trim())
}

const renderTable = (lines) => {
  const header = splitTableRow(lines[0])
  const rows = lines.slice(2).map(splitTableRow)
  const thead = `<thead><tr>${header.map(cell => `<th>${renderInline(cell)}</th>`).join('')}</tr></thead>`
  const tbody = rows.length
    ? `<tbody>${rows.map(row => `<tr>${row.map(cell => `<td>${renderInline(cell)}</td>`).join('')}</tr>`).join('')}</tbody>`
    : ''
  return `<table>${thead}${tbody}</table>`
}

const renderMarkdown = (markdown) => {
  const lines = String(markdown || '').replace(/\r\n?/g, '\n').split('\n')
  const blocks = []
  let index = 0

  while (index < lines.length) {
    const line = lines[index]

    if (!line.trim()) {
      index += 1
      continue
    }

    const fenceMatch = line.match(/^```(\w+)?\s*$/)
    if (fenceMatch) {
      const language = fenceMatch[1] ? ` data-language="${escapeHtml(fenceMatch[1])}"` : ''
      const codeLines = []
      index += 1
      while (index < lines.length && !/^```\s*$/.test(lines[index])) {
        codeLines.push(lines[index])
        index += 1
      }
      if (index < lines.length) index += 1
      blocks.push(`<pre${language}><code>${escapeHtml(codeLines.join('\n'))}</code></pre>`)
      continue
    }

    const headingMatch = line.match(/^(#{1,6})\s+(.+)$/)
    if (headingMatch) {
      const level = headingMatch[1].length
      blocks.push(`<h${level}>${renderInline(headingMatch[2].trim())}</h${level}>`)
      index += 1
      continue
    }

    if (line.trim() === '---' || line.trim() === '***') {
      blocks.push('<hr>')
      index += 1
      continue
    }

    if (index + 1 < lines.length && line.includes('|') && isTableSeparator(lines[index + 1])) {
      const tableLines = [line, lines[index + 1]]
      index += 2
      while (index < lines.length && lines[index].includes('|') && lines[index].trim()) {
        tableLines.push(lines[index])
        index += 1
      }
      blocks.push(renderTable(tableLines))
      continue
    }

    if (/^\s*>\s?/.test(line)) {
      const quoteLines = []
      while (index < lines.length && /^\s*>\s?/.test(lines[index])) {
        quoteLines.push(lines[index].replace(/^\s*>\s?/, ''))
        index += 1
      }
      blocks.push(`<blockquote>${quoteLines.map(renderInline).join('<br>')}</blockquote>`)
      continue
    }

    if (/^\s*[-*+]\s+/.test(line)) {
      const items = []
      while (index < lines.length && /^\s*[-*+]\s+/.test(lines[index])) {
        items.push(lines[index].replace(/^\s*[-*+]\s+/, ''))
        index += 1
      }
      blocks.push(`<ul>${items.map(item => `<li>${renderInline(item)}</li>`).join('')}</ul>`)
      continue
    }

    if (/^\s*\d+[.)]\s+/.test(line)) {
      const items = []
      while (index < lines.length && /^\s*\d+[.)]\s+/.test(lines[index])) {
        items.push(lines[index].replace(/^\s*\d+[.)]\s+/, ''))
        index += 1
      }
      blocks.push(`<ol>${items.map(item => `<li>${renderInline(item)}</li>`).join('')}</ol>`)
      continue
    }

    const paragraphLines = [line]
    index += 1
    while (
      index < lines.length
      && lines[index].trim()
      && !/^```/.test(lines[index])
      && !/^(#{1,6})\s+/.test(lines[index])
      && !/^\s*[-*+]\s+/.test(lines[index])
      && !/^\s*\d+[.)]\s+/.test(lines[index])
      && !/^\s*>\s?/.test(lines[index])
      && !(index + 1 < lines.length && lines[index].includes('|') && isTableSeparator(lines[index + 1]))
    ) {
      paragraphLines.push(lines[index])
      index += 1
    }
    blocks.push(`<p>${paragraphLines.map(renderInline).join('<br>')}</p>`)
  }

  return blocks.join('')
}

const renderedHtml = computed(() => renderMarkdown(props.content))
</script>

<style scoped>
.markdown-content {
  color: inherit;
  line-height: inherit;
  overflow-wrap: anywhere;
}

.markdown-content :deep(*) {
  box-sizing: border-box;
}

.markdown-content :deep(h1),
.markdown-content :deep(h2),
.markdown-content :deep(h3),
.markdown-content :deep(h4),
.markdown-content :deep(h5),
.markdown-content :deep(h6) {
  margin: 0.4em 0 0.35em;
  color: inherit;
  font-weight: 700;
  line-height: 1.3;
}

.markdown-content :deep(h1) {
  font-size: 1.35em;
}

.markdown-content :deep(h2) {
  font-size: 1.22em;
}

.markdown-content :deep(h3) {
  font-size: 1.1em;
}

.markdown-content :deep(p) {
  margin: 0.35em 0;
}

.markdown-content :deep(p:first-child),
.markdown-content :deep(h1:first-child),
.markdown-content :deep(h2:first-child),
.markdown-content :deep(h3:first-child),
.markdown-content :deep(ul:first-child),
.markdown-content :deep(ol:first-child),
.markdown-content :deep(pre:first-child),
.markdown-content :deep(blockquote:first-child),
.markdown-content :deep(table:first-child) {
  margin-top: 0;
}

.markdown-content :deep(p:last-child),
.markdown-content :deep(ul:last-child),
.markdown-content :deep(ol:last-child),
.markdown-content :deep(pre:last-child),
.markdown-content :deep(blockquote:last-child),
.markdown-content :deep(table:last-child) {
  margin-bottom: 0;
}

.markdown-content :deep(ul),
.markdown-content :deep(ol) {
  margin: 0.45em 0;
  padding-left: 1.35em;
}

.markdown-content :deep(li) {
  margin: 0.18em 0;
}

.markdown-content :deep(blockquote) {
  margin: 0.55em 0;
  padding: 0.35em 0 0.35em 0.8em;
  border-left: 3px solid rgba(100, 116, 139, 0.38);
  color: inherit;
  opacity: 0.88;
}

.markdown-content :deep(pre) {
  max-width: 100%;
  margin: 0.65em 0;
  padding: 10px 12px;
  overflow-x: auto;
  border-radius: 8px;
  background: rgba(15, 23, 42, 0.9);
  color: #f8fafc;
  font-size: 0.9em;
  line-height: 1.55;
}

.markdown-content :deep(code) {
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, "Liberation Mono", monospace;
}

.markdown-content :deep(:not(pre) > code) {
  padding: 0.12em 0.35em;
  border-radius: 4px;
  background: rgba(100, 116, 139, 0.16);
  color: inherit;
  font-size: 0.92em;
}

.markdown-content :deep(a) {
  color: #2563eb;
  text-decoration: underline;
  text-underline-offset: 2px;
}

.markdown-content :deep(table) {
  display: block;
  max-width: 100%;
  margin: 0.65em 0;
  overflow-x: auto;
  border-collapse: collapse;
  font-size: 0.94em;
}

.markdown-content :deep(th),
.markdown-content :deep(td) {
  padding: 7px 9px;
  border: 1px solid rgba(148, 163, 184, 0.45);
  vertical-align: top;
}

.markdown-content :deep(th) {
  background: rgba(148, 163, 184, 0.16);
  font-weight: 700;
}

.markdown-content :deep(hr) {
  margin: 0.75em 0;
  border: none;
  border-top: 1px solid rgba(148, 163, 184, 0.45);
}
</style>
