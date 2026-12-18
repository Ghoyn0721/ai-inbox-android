import test from 'node:test'
import assert from 'node:assert/strict'
import { mkdtempSync, readFileSync, rmSync } from 'node:fs'
import { join } from 'node:path'
import { tmpdir } from 'node:os'
import { createSyncServer } from '../src/app.mjs'
import { verifyJwt } from '../src/crypto.mjs'

const credentials = {
  username: 'alice', password: 'test-only password', deviceName: 'Phone', platform: 'android',
}
const pc = { ...credentials, deviceName: 'PC', platform: 'windows' }
const message = {
  syncId: 'm', sourceType: 'WECHAT', chatType: 'DIRECT', sender: 'Teacher',
  receivedAtMillis: 5, updatedAtMillis: 10, originPlatform: 'android',
  priority: 'P1', confidence: 0.9, deadline: null, body: 'Submit assignment',
}
const todo = {
  syncId: 't', sourceMessageSyncId: 'm', title: 'Homework', priority: 'P1', status: 'OPEN',
  createdAtMillis: 5, updatedAtMillis: 10,
}
const briefing = {
  briefingDate: '2026-12-18', headline: 'Today', contentJson: '{"tasks":1}',
  plainText: 'Homework', fromAi: false, createdAtMillis: 5, updatedAtMillis: 10,
}
const rulesBundle = { settingsJson: '{"keywords":["homework"]}', updatedAtMillis: 10 }

async function fixture(t) {
  const dataDir = mkdtempSync(join(tmpdir(), 'ai-inbox-sync-'))
  const options = { dataDir, dbPath: join(dataDir, 'test.sqlite'), jwtSecret: '' }
  let app
  let base
  async function start() {
    app = createSyncServer(options)
    await new Promise((resolve, reject) => {
      app.server.once('error', reject)
      app.server.listen(0, '127.0.0.1', resolve)
    })
    base = 'http://127.0.0.1:' + app.server.address().port + '/api/v1'
  }
  t.after(async () => {
    await app?.close()
    rmSync(dataDir, { recursive: true, force: true })
  })
  await start()

  async function call(path, { token, body, headers, method, status = 200 } = {}) {
    const response = await fetch(base + path, {
      method: method ?? (body === undefined ? 'GET' : 'POST'),
      headers: {
        'Content-Type': 'application/json',
        ...(token && { Authorization: 'Bearer ' + token }), ...headers,
      },
      body: typeof body === 'string' ? body : JSON.stringify(body),
    })
    assert.equal(response.status, status, path + ' returned ' + response.status)
    assert.equal(response.headers.get('access-control-allow-origin'), '*')
    if (status === 204) return
    const result = await response.json()
    if (status >= 400) assert.deepEqual(Object.keys(result), ['error'])
    return result
  }

  const register = (body = credentials) => call('/auth/register', { body, status: 201 })
  const push = (session, batch, status) => call('/sync/push', {
    token: session.token, body: { deviceId: session.device.id, ...batch }, status,
  })
  const pull = (session, since = 0, limit = 200) =>
    call('/sync/pull?sinceSeq=' + since + '&limit=' + limit, { token: session.token })
  return {
    call, register, push, pull, dataDir, base, db: app.db,
    restart: async () => { await app.close(); await start() },
  }
}

test('health, preflight and SQLite configuration', async t => {
  const { call, db } = await fixture(t)
  const { serverTimeMillis, ...health } = await call('/health')
  assert.ok(Number.isSafeInteger(serverTimeMillis))
  assert.deepEqual(health, { ok: true, service: 'ai-inbox-sync', protocolVersion: 1 })
  await call('/sync/push', { method: 'OPTIONS', status: 204 })
  assert.equal(db.prepare('PRAGMA journal_mode').get().journal_mode, 'wal')
  assert.equal(db.prepare('PRAGMA foreign_keys').get().foreign_keys, 1)
})

test('accounts, device sessions, persistent signing key and revocation across restarts', async t => {
  const { call, register, db, dataDir, restart } = await fixture(t)
  const phone = await register()
  assert.equal(phone.user.username, credentials.username)
  assert.deepEqual(phone.device, { id: phone.device.id, name: 'Phone', platform: 'android' })
  assert.match(db.prepare('SELECT password_hash FROM users').get().password_hash, /^[a-f0-9]{32}:[a-f0-9]{128}$/)
  const secret = readFileSync(join(dataDir, '.jwt-secret'), 'utf8')
  assert.ok(/^[a-f0-9]{64}$/.test(secret))
  const claims = verifyJwt(phone.token, secret)
  assert.equal(claims.exp - claims.iat, 30 * 86400)
  assert.ok(claims.jti)
  await call('/auth/register', { body: credentials, status: 409 })
  await call('/auth/login', { body: { ...pc, password: 'wrong' }, status: 401 })
  const computer = await call('/auth/login', { body: pc })
  assert.deepEqual(computer.user, phone.user)
  assert.notEqual(computer.device.id, phone.device.id)
  const { token } = phone
  assert.deepEqual(await call('/auth/me', { token }), {
    user: phone.user, devices: [phone.device, computer.device],
  })
  await call('/auth/me', { status: 401 })
  await call('/auth/me', { token: token + 'x', status: 401 })
  assert.deepEqual(await call('/auth/logout', { method: 'POST', token }), { ok: true })
  await call('/auth/me', { token, status: 401 })
  await restart()
  await call('/sync/pull', { token, status: 401 })
  await call('/auth/me', { token: computer.token })
})

test('JWT expiration is enforced at the 30-day boundary', async t => {
  const { register, call } = await fixture(t)
  const { token } = await register()
  t.mock.timers.enable({ apis: ['Date'], now: Date.now() })
  t.mock.timers.tick(30 * 86400 * 1000)
  await call('/auth/me', { token, status: 401 })
})

test('bidirectional phone and PC sync, equal timestamps and stale retries', async t => {
  const { call, register, push, pull } = await fixture(t)
  const phone = await register()
  const computer = await call('/auth/login', { body: pc })
  const batch = { messages: [message], todos: [todo], briefings: [briefing], rulesBundle }
  const result = await push(phone, batch)
  assert.equal(result.ok, true)
  assert.deepEqual(result.accepted, { messages: 1, todos: 1, briefings: 1, rules: 1 })
  assert.equal(result.serverSeq, 4)
  const snapshot = await pull(computer)
  assert.deepEqual(snapshot.messages, [{ ...message, serverSeq: 1 }])
  assert.deepEqual(snapshot.todos, [{ ...todo, serverSeq: 2 }])
  assert.deepEqual(snapshot.briefings, [{ ...briefing, serverSeq: 3 }])
  assert.deepEqual(snapshot.rulesBundle, { ...rulesBundle, serverSeq: 4 })
  const done = { ...snapshot.todos[0], updatedAtMillis: 11, status: 'DONE' }
  assert.equal((await push(computer, { todos: [done] })).serverSeq, 5)
  const stale = await push(phone, { todos: [todo] })
  assert.equal(stale.ok, true)
  assert.equal(stale.accepted.todos, 0)
  assert.equal(stale.serverSeq, 5)
  const page = await pull(phone, 4)
  assert.deepEqual(page.todos, [{ ...done, serverSeq: 5 }])
  assert.ok(!Object.hasOwn(page, 'rulesBundle'))
  assert.equal(page.hasMore, false)
  const tie = await push(phone, { messages: [{ ...message, deleted: true, serverSeq: 900 }] })
  assert.equal(tie.serverSeq, 6)
  assert.deepEqual((await pull(computer, 5)).messages, [{ ...message, deleted: true, serverSeq: 6 }])
})

test('mixed pagination uses the last returned sequence, including gaps and empty pages', async t => {
  const { register, push, pull } = await fixture(t)
  const user = await register()
  await push(user, { messages: [message], todos: [todo], briefings: [briefing], rulesBundle })
  await push(user, { messages: [{ ...message, updatedAtMillis: 11 }] })
  const a = await pull(user, 0, 2)
  assert.equal(a.hasMore, true)
  assert.equal(a.serverSeq, 3)
  assert.equal(a.todos[0].serverSeq, 2)
  assert.equal(a.briefings[0].serverSeq, 3)
  const b = await pull(user, a.serverSeq, 2)
  assert.equal(b.hasMore, false)
  assert.equal(b.serverSeq, 5)
  assert.equal(b.rulesBundle.serverSeq, 4)
  assert.equal(b.messages[0].serverSeq, 5)
  const { serverTimeMillis, ...empty } = await pull(user, 99)
  assert.deepEqual(empty, { serverSeq: 5, hasMore: false, messages: [], todos: [], briefings: [] })
  const stale = await push(user, {
    messages: [message], briefings: [{ ...briefing, updatedAtMillis: 9 }],
    rulesBundle: { ...rulesBundle, updatedAtMillis: 9 },
  })
  assert.equal(stale.serverSeq, 5)
})

test('device binding and per-account isolation, including identical item IDs', async t => {
  const { register, push, pull, call } = await fixture(t)
  const a = await register()
  const b = await register({ ...credentials, username: 'bob' })
  await push(a, { deviceId: b.device.id, messages: [message] }, 403)
  await push(a, { messages: [message] })
  assert.equal((await pull(b)).serverSeq, 0)
  assert.equal((await call('/dashboard', { token: b.token })).importantCount, 0)
  assert.equal((await push(b, { messages: [{ ...message, body: 'other' }] })).serverSeq, 1)
  assert.equal((await pull(a)).messages[0].body, message.body)
})

test('dashboard counts all matching records but lists only 20 most recent important messages', async t => {
  const { register, push, call } = await fixture(t)
  const session = await register()
  const messages = Array.from({ length: 25 }, (_, i) => ({
    ...message, syncId: String(i), receivedAtMillis: i,
    deleted: i === 24, priority: i === 23 ? 'P3' : i < 10 ? 'P0' : 'P1',
  }))
  const todos = ['OPEN', 'SNOOZED', 'DONE', 'OPEN'].map((status, i) =>
    ({ ...todo, syncId: String(i), status, deleted: i === 3 }))
  await push(session, { messages, todos, briefings: [briefing, { ...briefing, briefingDate: '2026-12-17' }] })
  const d = await call('/dashboard', { token: session.token })
  assert.equal(d.urgentCount, 10)
  assert.equal(d.importantCount, 13)
  assert.equal(d.openTodoCount, 2)
  assert.deepEqual(d.activeTodos.map(item => item.status).sort(), ['OPEN', 'SNOOZED'])
  assert.equal(d.latestBriefing.briefingDate, briefing.briefingDate)
  assert.deepEqual(d.recentImportantMessages.map(m => m.receivedAtMillis),
    Array.from({ length: 20 }, (_, i) => 22 - i))
  assert.equal(d.serverSeq, 31)
})

test('concurrent webhook and sync writers share a single per-user counter', async t => {
  const { register, call, push, pull } = await fixture(t)
  const user = await register()
  const { webhookToken } = await call('/webhooks/token', { method: 'POST', token: user.token })
  await Promise.all(Array.from({ length: 16 }, (_, index) => index % 2 ?
    push(user, { messages: [{ ...message, syncId: String(index) }] }) :
    call('/ingest/webhook', { token: webhookToken, body: { text: 'Action', priority: 'P1' } })))
  const page = await pull(user)
  const seqs = [...page.messages, ...page.todos].map(item => item.serverSeq).sort((a, b) => a - b)
  assert.deepEqual(seqs, Array.from({ length: 24 }, (_, i) => i + 1))
  assert.equal(page.serverSeq, 24)
})

test('a failing write rolls back the entire transaction', async t => {
  const { register, push, pull, db } = await fixture(t)
  const session = await register()
  db.exec("CREATE TRIGGER fail BEFORE INSERT ON sync_todos BEGIN SELECT RAISE(ABORT, 'failure'); END")
  await push(session, { messages: [message], todos: [todo] }, 500)
  const page = await pull(session)
  assert.equal(page.serverSeq, 0)
  assert.deepEqual(page.messages, [])
  assert.equal((await push(session, { messages: [message] })).serverSeq, 1)
})

test('rejects credential markers and decoded secret keys without accepting sibling messages', async t => {
  const { register, push, pull } = await fixture(t)
  const user = await register()
  for (const marker of ['sk-', 'ghp_', 'github_pat_', 'AIza', 'BEARER ', 'api_key:',
    'password:', 'token:', '密码:', '密钥:', '密码：']) {
    const settingsJson = JSON.stringify({ nested: [marker + 'example'] })
    await push(user, { messages: [message], rulesBundle: { ...rulesBundle, settingsJson } }, 400)
  }
  for (const settingsJson of ['{"apiKey":"example"}', '{"\\u0074oken":"example"}', '{"x":"\\u0073k-example"}']) {
    await push(user, { rulesBundle: { ...rulesBundle, settingsJson } }, 400)
  }
  assert.equal((await pull(user)).serverSeq, 0)
})

test('strict model types, valid calendar dates, pagination and request byte limit', async t => {
  const { call, register, push } = await fixture(t)
  for (const fields of [{ password: 'short' }, { platform: 'ios' }, { username: ' ' }, { deviceName: null }]) {
    await call('/auth/register', { body: { ...credentials, ...fields }, status: 400 })
  }
  const user = await register()
  for (const batch of [
    { messages: {} }, { messages: [{ ...message, sourceType: 'INVALID' }] },
    { messages: [{ ...message, chatType: 'CHANNEL' }] }, { messages: [{ ...message, priority: 'P4' }] },
    { messages: [{ ...message, foo: 1 }] }, { messages: [{ ...message, actionRequired: 'true' }] },
    { messages: [{ ...message, updatedAtMillis: -1 }] }, { messages: [{ ...message, confidence: 2 }] },
    { todos: [{ ...todo, status: 'CLOSED' }] }, { briefings: [{ ...briefing, briefingDate: '2026-02-29' }] },
    { rulesBundle: { ...rulesBundle, settingsJson: 'broken' } },
  ]) await push(user, batch, 400)
  for (const query of ['limit=0', 'limit=2.5', 'sinceSeq=-1', 'sinceSeq=abc']) {
    await call('/sync/pull?' + query, { token: user.token, status: 400 })
  }
  await call('/sync/push', { token: user.token, body: '{', status: 400 })
  await push(user, { messages: [{ ...message, body: '文'.repeat(700000) }] }, 413)
})

test('sliding per-IP limit shares register and login attempts and expires', async t => {
  const { call } = await fixture(t)
  t.mock.timers.enable({ apis: ['Date'], now: Date.now() })
  for (let i = 0; i < 20; i++) {
    await call('/auth/login', { body: {}, status: 400, headers: { 'X-Forwarded-For': '10.0.0.' + i } })
    t.mock.timers.tick(1000)
  }
  await call('/auth/register', { body: {}, status: 429 })
  t.mock.timers.tick(40000)
  await call('/auth/register', { body: {}, status: 400 })
  await call('/auth/login', { body: {}, status: 429 })
})

test('webhook status, rotation and header authentication, provider events sync to dashboard', async t => {
  const { register, pull, base, db, call } = await fixture(t)
  const user = await register()
  const { token } = user
  const path = '/webhooks/token'
  const ingest = '/ingest/webhook'
  assert.deepEqual(await call(path, { token }), { configured: false, maskedPreview: null })
  const old = await call(path, { token, method: 'POST' })
  const current = await call(path, { token, method: 'POST' })
  assert.ok(current.webhookToken !== old.webhookToken)
  assert.equal(current.ingestUrl, base + ingest)
  assert.deepEqual(await call(path, { token }), { configured: true, maskedPreview: current.maskedPreview })
  assert.ok(!JSON.stringify(db.prepare('SELECT * FROM webhook_tokens').get()).includes(current.webhookToken))
  for (const invalid of [old.webhookToken, undefined, token]) {
    await call(ingest, { token: invalid, body: { text: 'blocked' }, status: 401 })
  }
  await call('/auth/me', { token: current.webhookToken, status: 401 })
  const headers = { 'X-Webhook-Token': current.webhookToken }
  const review = await call(ingest, {
    headers: { ...headers, 'X-GitHub-Event': 'pull_request_review' },
    body: {
      action: 'submitted', repository: { full_name: 'team/demo' }, sender: { login: 'reviewer' },
      pull_request: { number: 15, title: 'Fix bug' },
      review: { state: 'changes_requested', body: 'Please add a test', html_url: 'https://example.org/pr' },
    },
  })
  assert.equal(review.message.priority, 'P1')
  assert.equal(review.message.body, 'Please add a test')
  assert.equal(review.message.externalUrl, 'https://example.org/pr')
  assert.equal(review.todo.sourceMessageSyncId, review.message.syncId)
  assert.equal(review.todo.serverSeq, 2)
  const ding = await call(ingest, { headers, body: {
    msg: { msgtype: 'text', text: { content: 'Work request' } }, priority: 'P0', actionRequired: false,
  } })
  assert.equal(ding.message.body, 'Work request')
  assert.equal(ding.todo.status, 'OPEN')
  const relay = await call(ingest, { headers, body: {
    author: { username: 'Alice' }, channel_id: '1234', content: 'Please reply', actionRequired: true,
  } })
  assert.equal(relay.todo.priority, 'P2')
  const generic = await call(ingest, { token: current.webhookToken, body: { title: 'Note', body: 'Info' } })
  assert.equal(generic.todo, null)
  const page = await pull(user)
  assert.deepEqual(page.messages.map(m => m.sourceType), ['GITHUB', 'DINGTALK', 'DISCORD', 'CUSTOM'])
  assert.ok(page.messages.every(m => m.originPlatform === 'webhook'))
  assert.equal(page.todos.length, 3)
  assert.equal(page.serverSeq, 7)
  const dashboard = await call('/dashboard', { token })
  assert.equal(dashboard.urgentCount, 1)
  assert.equal(dashboard.importantCount, 1)
  assert.equal(dashboard.openTodoCount, 3)
  assert.equal(dashboard.serverSeq, 7)
})

test('GitHub event variants, outgoing DingTalk, Discord embeds, Feishu and Slack', async t => {
  const { register, call } = await fixture(t)
  const { token } = await register()
  const { webhookToken } = await call('/webhooks/token', { token, method: 'POST' })
  const send = (body, headers) => call('/ingest/webhook', { token: webhookToken, body, headers })
  for (const [event, payload] of Object.entries({
    ping: { zen: 'Hello' }, issues: { issue: { title: 'Bug' } },
    pull_request: { pull_request: { title: 'Feature' }, action: 'review_requested' },
    issue_comment: { issue: { title: 'Bug' }, comment: { body: 'Comment' } },
    release: { release: { tag_name: 'v1' } },
    check_run: { check_run: { name: 'Build', conclusion: 'failure' } },
    workflow_run: { workflow_run: { name: 'Tests', conclusion: 'failure' } },
  })) {
    const result = await send(payload, { 'X-GitHub-Event': event })
    assert.equal(result.message.sourceType, 'GITHUB')
    assert.equal(!!result.todo, ['check_run', 'workflow_run', 'pull_request'].includes(event))
  }
  for (const [type, payload] of [
    ['DINGTALK', { msgtype: 'text', text: { content: 'Hi' }, senderNick: 'Student' }],
    ['DISCORD', { embeds: [{ description: 'Hi' }] }],
    ['FEISHU', { event: { message: { content: '{"text":"Hi"}' } } }],
    ['SLACK', { type: 'event_callback', event: { text: 'Hi', user: 'U1' } }],
  ]) {
    const { message } = await send(payload)
    assert.equal(message.sourceType, type)
    assert.equal(message.body, 'Hi')
  }
  await call('/ingest/webhook', { token: webhookToken, body: {}, status: 400 })
})
