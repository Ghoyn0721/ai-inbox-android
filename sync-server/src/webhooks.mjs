import { randomUUID } from 'node:crypto'
import { isObject, priority, source, requireValid } from './validators.mjs'

const first = (...values) => values.find(value => typeof value === 'string' && value.trim())?.trim()

function github(p, event) {
  const items = {
    issues: p.issue, pull_request: p.pull_request, pull_request_review: p.pull_request,
    issue_comment: p.issue, check_run: p.check_run, workflow_run: p.workflow_run,
    release: p.release, ping: p,
  }
  requireValid(Object.hasOwn(items, event) && isObject(items[event]))
  const item = items[event]
  const detail = p.review ?? p.comment
  const state = first(detail?.state, item.conclusion, p.action)
  const failed = ['failure', 'timed_out', 'action_required'].includes(item.conclusion)
  const actionable = failed || event === 'pull_request_review' ||
    ['review_requested', 'assigned', 'opened', 'reopened'].includes(p.action)
  const number = Number.isInteger(item.number) ? '#' + item.number : ''
  const title = first(item.title, item.display_title, item.name, item.tag_name)
  return {
    sourceType: 'GITHUB', conversationLabel: first(p.repository?.full_name, 'GitHub'),
    sender: first(p.sender?.login, detail?.user?.login, item.user?.login),
    summary: [event, state, number, title].filter(Boolean).join(' '),
    body: first(detail?.body, item.body, item.output?.summary, p.zen, title),
    externalUrl: first(detail?.html_url, item.html_url, p.repository?.html_url),
    priority: actionable ? 'P1' : 'P2', actionRequired: actionable,
  }
}

function dingTalk(p) {
  const msg = p.msg ?? p
  const card = msg.actionCard ?? msg.action_card ?? msg.link ?? msg.markdown ?? msg.oa?.body
  return {
    sourceType: 'DINGTALK', sender: first(p.senderNick, p.senderStaffId, p.senderId),
    conversationLabel: first(p.conversationTitle, p.chatName, 'DingTalk'),
    chatType: p.conversationType === '1' ? 'DIRECT' : p.conversationType === '2' ? 'GROUP' : undefined,
    summary: first(card?.title), body: first(msg.text?.content, card?.text, card?.content, msg.content),
    externalUrl: first(card?.messageUrl, card?.singleURL, msg.oa?.message_url),
  }
}

function discord(p) {
  const embed = p.embeds?.[0]
  return {
    sourceType: 'DISCORD', sender: first(p.author?.global_name, p.author?.username, p.username),
    conversationLabel: first(p.channel?.name, p.channel_name, p.channel_id, 'Discord'),
    body: first(p.content, embed?.description), summary: first(embed?.title),
    externalUrl: first(p.jump_url, embed?.url),
  }
}

function feishu(p) {
  const event = p.event ?? p
  const message = event.message ?? event
  let content = message.content
  if (typeof content === 'string') {
    try { content = JSON.parse(content) } catch { /* Plain text relay */ }
  }
  return {
    sourceType: 'FEISHU', sender: first(event.sender?.sender_id?.open_id, event.open_id),
    conversationLabel: first(message.chat_id, 'Feishu'),
    chatType: message.chat_type === 'p2p' ? 'DIRECT' : message.chat_type === 'group' ? 'GROUP' : undefined,
    body: first(content?.text, content, event.text), summary: first(content?.title),
  }
}

function slack(p) {
  const event = p.event ?? p
  return {
    sourceType: 'SLACK', sender: first(event.user, p.user_name, p.username),
    conversationLabel: first(event.channel, p.channel_name, 'Slack'),
    body: first(event.text, event.attachments?.[0]?.text), externalUrl: first(event.permalink),
  }
}

function extract(p, githubEvent) {
  if (githubEvent) return github(p, githubEvent)
  const hint = first(p.sourceType, p.source, p.platform, p.provider)?.toUpperCase()
  if (hint === 'DINGTALK' || p.msgtype || p.msg?.msgtype || p.senderNick) return dingTalk(p)
  if (hint === 'FEISHU' || p.msg_type || p.header?.event_type || p.event?.message?.content) return feishu(p)
  if (hint === 'SLACK' || p.type === 'event_callback' || p.team_id ||
      (p.channel && p.text) || p.event?.text) return slack(p)
  if (hint === 'DISCORD' || p.embeds || p.channel_id || (p.content && (p.author || p.username))) {
    return discord(p)
  }
  return { sourceType: source(hint) ? hint : 'CUSTOM' }
}

export function normalizeWebhook(payload, githubEvent) {
  requireValid(isObject(payload))
  const p = payload
  const data = extract(p, githubEvent)
  const now = Date.now()
  if (p.priority != null) requireValid(priority(p.priority))
  if (p.actionRequired != null) requireValid(typeof p.actionRequired === 'boolean')
  const summary = first(p.summary, data.summary, p.title)
  const body = first(data.body, p.body, p.text, p.text?.content, p.content, p.message, p.description)
  requireValid(summary || body)
  const message = {
    syncId: randomUUID(), originPlatform: 'webhook', sourceType: data.sourceType,
    chatType: data.chatType ?? p.chatType ?? 'UNKNOWN',
    conversationLabel: first(p.conversationLabel, data.conversationLabel, p.channel, p.title),
    groupName: first(p.groupName), sender: first(data.sender, p.sender, p.author, p.username),
    body, summary, priority: p.priority ?? data.priority ?? 'P2',
    actionRequired: p.actionRequired ?? data.actionRequired ?? false,
    suggestedAction: first(p.suggestedAction), deadline: first(p.deadline),
    externalUrl: first(data.externalUrl, p.externalUrl, p.url, p.link),
    receivedAtMillis: now, updatedAtMillis: now,
  }
  let todo = null
  if (message.actionRequired || ['P0', 'P1'].includes(message.priority)) {
    todo = {
      syncId: randomUUID(), sourceMessageSyncId: message.syncId, isManual: false,
      title: (message.suggestedAction ?? summary ?? body).replace(/[\u0000-\u001f]/g, ' ').slice(0, 256),
      priority: message.priority, status: 'OPEN', deadlineText: message.deadline,
      createdAtMillis: now, updatedAtMillis: now,
    }
  }
  return { message, todo }
}
