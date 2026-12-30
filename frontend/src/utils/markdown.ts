/**
 * 轻量 Markdown 渲染（无第三方依赖）：先整体 HTML 转义，再按白名单生成标签，
 * 链接只允许 http(s)；不使用 v-html 渲染任何未转义的模型输出，避免 XSS。
 */
function escapeHtml(input: string): string {
  return input
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;')
}

function renderInline(raw: string): string {
  let text = escapeHtml(raw)
  const inlineTokens: string[] = []
  text = text.replace(/`([^`]+)`/g, (_match, code: string) => {
    inlineTokens.push(`<code>${code}</code>`)
    return `\u0000INLINE${inlineTokens.length - 1}\u0000`
  })
  text = text.replace(/\[([^\]]+)\]\((https?:\/\/[^\s)]+)\)/g,
    '<a href="$2" target="_blank" rel="noopener noreferrer">$1</a>')
  text = text.replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>')
  text = text.replace(/\n/g, '<br>')
  text = text.replace(/\u0000INLINE(\d+)\u0000/g, (_m, i: string) => inlineTokens[Number(i)] || '')
  return text
}

export function renderMarkdown(source: string | null | undefined): string {
  if (!source) return ''
  let text = source.replace(/\r\n/g, '\n')
  const blocks: string[] = []
  text = text.replace(/```[^\n]*\n([\s\S]*?)```/g, (_match, code: string) => {
    blocks.push(`<pre class="ai-code"><code>${escapeHtml(code.replace(/\n$/, ''))}</code></pre>`)
    return `\n\u0000BLOCK${blocks.length - 1}\u0000\n`
  })

  const lines = text.split('\n')
  const html: string[] = []
  let paragraph: string[] = []
  let listType: 'ul' | 'ol' | null = null

  const flushParagraph = () => {
    if (!paragraph.length) return
    html.push(`<p>${renderInline(paragraph.join('\n'))}</p>`)
    paragraph = []
  }
  const closeList = () => {
    if (!listType) return
    html.push(`</${listType}>`)
    listType = null
  }
  const flushAll = () => {
    flushParagraph()
    closeList()
  }

  for (const rawLine of lines) {
    const line = rawLine.trimEnd()
    const blockMatch = /^\u0000BLOCK(\d+)\u0000$/.exec(line.trim())
    if (blockMatch) {
      flushAll()
      html.push(blocks[Number(blockMatch[1])] || '')
      continue
    }
    if (!line.trim()) {
      flushAll()
      continue
    }
    const heading = /^(#{1,4})\s+(.+)$/.exec(line)
    if (heading) {
      flushAll()
      const level = Math.min(4, Math.max(2, heading[1].length + 1))
      html.push(`<h${level}>${renderInline(heading[2].trim())}</h${level}>`)
      continue
    }
    const quote = /^>\s?(.*)$/.exec(line)
    if (quote) {
      flushParagraph()
      closeList()
      html.push(`<blockquote>${renderInline(quote[1])}</blockquote>`)
      continue
    }
    const ul = /^[-*]\s+(.+)$/.exec(line)
    const ol = /^\d+[.)]\s+(.+)$/.exec(line)
    if (ul || ol) {
      flushParagraph()
      const desired: 'ul' | 'ol' = ul ? 'ul' : 'ol'
      if (listType !== desired) {
        closeList()
        html.push(`<${desired}>`)
        listType = desired
      }
      html.push(`<li>${renderInline((ul ? ul[1] : ol![1]).trim())}</li>`)
      continue
    }
    closeList()
    paragraph.push(line)
  }
  flushAll()
  return html.join('\n')
}
