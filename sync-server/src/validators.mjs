export class HttpError extends Error {
  constructor(status, message) {
    super(message)
    this.status = status
  }
}

export function requireValid(condition) {
  if (!condition) throw new HttpError(400, 'Invalid request')
}

export const isObject = value => value !== null && typeof value === 'object' && !Array.isArray(value)
const string = value => typeof value === 'string'
const name = max => value => string(value) && value.trim().length > 0 &&
  value.length <= max && !/[\u0000-\u001f]/.test(value)
const id = name(256)
const number = value => Number.isSafeInteger(value) && value >= 0
const boolean = value => typeof value === 'boolean'
const oneOf = (...values) => value => values.includes(value)
export const source = oneOf('WECHAT', 'WECOM', 'QQ', 'DINGTALK', 'DISCORD', 'GITHUB',
  'QQ_MAIL', 'GMAIL', 'FEISHU', 'SLACK', 'OUTLOOK', 'CUSTOM', 'SELF_TEST', 'UNKNOWN')
export const priority = oneOf('P0', 'P1', 'P2', 'P3')
const optional = check => value => value == null || check(value)
const text = optional(string)
const metadata = { updatedAtMillis: number, serverSeq: optional(number) }

function schema(fields) {
  return value => isObject(value) &&
    Object.keys(value).every(key => Object.hasOwn(fields, key)) &&
    Object.entries(fields).every(([key, check]) => check(value[key]))
}

const auth = schema({
  username: name(64), deviceName: name(128), platform: oneOf('android', 'windows', 'web'),
  password: value => string(value) && value.length > 0 && value.length <= 256,
})

export function validateAuth(value, register) {
  requireValid(auth(value) && (!register || value.password.length >= 8))
  return { ...value, username: value.username.trim(), deviceName: value.deviceName.trim() }
}

const message = schema({
  ...metadata, syncId: id, sourceType: source, chatType: oneOf('DIRECT', 'GROUP', 'UNKNOWN'),
  conversationLabel: text, groupName: text, sender: text, body: text, receivedAtMillis: number,
  priority: optional(priority), analysisStatus: text, summary: text, reason: text,
  actionRequired: optional(boolean), suggestedAction: text, deadline: text,
  confidence: optional(value => Number.isFinite(value) && value >= 0 && value <= 1),
  externalUrl: text, originPlatform: oneOf('android', 'windows', 'webhook'), deleted: optional(boolean),
})

const todo = schema({
  ...metadata, syncId: id, sourceMessageSyncId: optional(id), title: name(4096), priority,
  status: oneOf('OPEN', 'SNOOZED', 'DONE'), deadlineText: text, deadlineAtMillis: optional(number),
  snoozedUntilMillis: optional(number), isManual: optional(boolean), createdAtMillis: number,
  deleted: optional(boolean),
})

function date(value) {
  if (!string(value) || !/^\d{4}-\d{2}-\d{2}$/.test(value)) return false
  const parsed = new Date(value)
  return Number.isFinite(parsed.getTime()) && parsed.toISOString().startsWith(value)
}

function json(value) {
  if (!string(value)) return false
  try {
    const parsed = JSON.parse(value)
    return isObject(parsed) || Array.isArray(parsed)
  } catch {
    return false
  }
}

const briefing = schema({
  ...metadata, briefingDate: date, headline: string, contentJson: json, plainText: string,
  fromAi: boolean, createdAtMillis: number,
})

const credential = /sk-|ghp_|github_pat_|AIza|bearer\s|(?:api[_ -]?key|password|token|密码|密钥)["']?\s*[:：]/i
function safeSettings(value) {
  if (!json(value) || credential.test(value)) return false
  // Also inspect decoded keys and values, including JSON Unicode escapes.
  const pending = [JSON.parse(value)]
  while (pending.length) {
    const item = pending.pop()
    if (string(item) && credential.test(item)) return false
    if (item && typeof item === 'object') {
      for (const [key, field] of Object.entries(item)) {
        if (credential.test(key + ':')) return false
        pending.push(field)
      }
    }
  }
  return true
}

const arrayOf = check => value => Array.isArray(value) && value.every(check)
const push = schema({
  deviceId: id, messages: optional(arrayOf(message)), todos: optional(arrayOf(todo)),
  briefings: optional(arrayOf(briefing)),
  rulesBundle: optional(schema({ ...metadata, settingsJson: safeSettings })),
})

export function validatePush(value) {
  requireValid(push(value))
  return value
}

export function pagination(params) {
  const since = params.get('sinceSeq') ?? '0'
  const limit = params.get('limit') ?? '200'
  requireValid(/^\d+$/.test(since) && number(Number(since)) &&
    /^\d+$/.test(limit) && Number(limit) >= 1 && Number(limit) <= 1000)
  return [Number(since), Number(limit)]
}
