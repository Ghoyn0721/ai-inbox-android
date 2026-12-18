import { createServer } from 'node:http'
import { loadConfig } from './config.mjs'
import { generateWebhookToken, hashToken, maskToken, signJwt, verifyJwt } from './crypto.mjs'
import { authenticate, dashboard, openDatabase, pull, push, sessionUser } from './db.mjs'
import { HttpError, pagination, validateAuth, validatePush } from './validators.mjs'
import { normalizeWebhook } from './webhooks.mjs'

const maxBody = 2 * 1024 * 1024

async function readJson(req) {
  const chunks = []
  let size = 0
  if (Number(req.headers['content-length']) > maxBody) throw new HttpError(413, 'Body too large')
  for await (const chunk of req.iterator({ destroyOnReturn: false })) {
    size += chunk.length
    if (size > maxBody) throw new HttpError(413, 'Body too large')
    chunks.push(chunk)
  }
  if (!size) return undefined
  try {
    return JSON.parse(new TextDecoder('utf-8', { fatal: true }).decode(Buffer.concat(chunks)))
  } catch {
    throw new HttpError(400, 'Invalid JSON')
  }
}

function authLimiter() {
  const addresses = new Map()
  let cleanupAt = 0
  return ip => {
    const now = Date.now()
    const cutoff = now - 60000
    if (now >= cleanupAt) {
      for (const [key, times] of addresses) {
        if (times.at(-1) <= cutoff) addresses.delete(key)
      }
      cleanupAt = now + 60000
    }
    const times = (addresses.get(ip) ?? []).filter(time => time > cutoff)
    if (times.length >= 20) throw new HttpError(429, 'Too many authentication attempts')
    times.push(now)
    addresses.set(ip, times)
  }
}

function ingestUrl(req) {
  const protocol = req.headers['x-forwarded-proto'] === 'https' ? 'https' : 'http'
  const host = req.headers.host
  if (!host || !/^(?:[\w.-]+|\[[\da-f:]+\])(?::\d{1,5})?$/i.test(host)) {
    throw new HttpError(400, 'Invalid host')
  }
  return protocol + '://' + host + '/api/v1/ingest/webhook'
}

function ingest(db, req, bearer, body) {
  const token = req.headers['x-webhook-token'] ?? bearer
  const owner = db.prepare('SELECT user_id FROM webhook_tokens WHERE token_hash=?').get(hashToken(token))
  if (!owner) throw new HttpError(401, 'Unauthorized')
  const { message, todo } = normalizeWebhook(body, req.headers['x-github-event'])
  const batch = validatePush({ deviceId: 'webhook', messages: [message], todos: todo ? [todo] : [] })
  const { serverSeq, serverTimeMillis } = push(db, owner.user_id, batch)
  message.serverSeq = todo ? serverSeq - 1 : serverSeq
  if (todo) todo.serverSeq = serverSeq
  return { ok: true, message, todo, serverSeq, serverTimeMillis }
}

export function createSyncServer(options = {}) {
  const { dbPath, jwtSecret } = loadConfig(options)
  const db = openDatabase(dbPath)
  const checkLimit = authLimiter()

  async function route(req, res) {
    let url
    try {
      url = new URL(req.url, 'http://localhost')
    } catch {
      throw new HttpError(400, 'Invalid request URL')
    }
    if (!url.pathname.startsWith('/api/v1/')) throw new HttpError(404, 'Not found')
    const endpoint = req.method + ' ' + url.pathname.slice('/api/v1'.length)
    if (endpoint === 'GET /health') {
      return { ok: true, service: 'ai-inbox-sync', protocolVersion: 1, serverTimeMillis: Date.now() }
    }
    const register = endpoint === 'POST /auth/register'
    if (register || endpoint === 'POST /auth/login') {
      checkLimit(req.socket.remoteAddress)
      const { user, device } = authenticate(db, validateAuth(await readJson(req), register), register)
      const token = signJwt(user.id, device.id, jwtSecret)
      if (register) res.statusCode = 201
      return { token, user, device, serverTimeMillis: Date.now() }
    }

    const bearer = /^Bearer ([^\s]+)$/i.exec(req.headers.authorization)?.[1] ?? ''
    const body = req.method === 'POST' ? await readJson(req) : undefined
    if (endpoint === 'POST /ingest/webhook') return ingest(db, req, bearer, body)
    const claims = verifyJwt(bearer, jwtSecret)
    const user = sessionUser(db, claims)
    switch (endpoint) {
      case 'GET /auth/me': {
        const devices = db.prepare('SELECT id,name,platform FROM devices WHERE user_id=?').all(user.id)
        return { user, devices }
      }
      case 'POST /auth/logout':
        db.prepare('INSERT INTO revoked_tokens VALUES (?,?,?)').run(claims.jti, user.id, claims.exp)
        return { ok: true }
      case 'POST /sync/push':
        validatePush(body)
        if (body.deviceId !== claims.deviceId) throw new HttpError(403, 'Device mismatch')
        return push(db, user.id, body)
      case 'GET /sync/pull':
        return pull(db, user.id, ...pagination(url.searchParams))
      case 'GET /dashboard':
        return dashboard(db, user.id)
      case 'GET /webhooks/token': {
        const row = db.prepare('SELECT masked_preview FROM webhook_tokens WHERE user_id=?').get(user.id)
        return { configured: !!row, maskedPreview: row?.masked_preview ?? null }
      }
      case 'POST /webhooks/token': {
        const url = ingestUrl(req)
        const webhookToken = generateWebhookToken()
        const maskedPreview = maskToken(webhookToken)
        db.prepare(`INSERT INTO webhook_tokens VALUES (?,?,?)
          ON CONFLICT(user_id) DO UPDATE SET
            token_hash=excluded.token_hash, masked_preview=excluded.masked_preview`)
          .run(user.id, hashToken(webhookToken), maskedPreview)
        return { webhookToken, maskedPreview, ingestUrl: url }
      }
      default:
        throw new HttpError(404, 'Not found')
    }
  }

  const server = createServer(async (req, res) => {
    res.setHeader('Access-Control-Allow-Origin', '*')
    res.setHeader('Access-Control-Allow-Methods', 'GET, POST, OPTIONS')
    res.setHeader('Access-Control-Allow-Headers', 'Authorization, Content-Type, X-Webhook-Token, X-GitHub-Event')
    res.setHeader('Cache-Control', 'no-store')
    if (req.method === 'OPTIONS') {
      res.writeHead(204).end()
      return
    }
    res.setHeader('Content-Type', 'application/json; charset=utf-8')
    try {
      const data = await route(req, res)
      res.end(JSON.stringify(data))
    } catch (error) {
      req.resume()
      const known = error instanceof HttpError
      res.statusCode = known ? error.status : 500
      if (res.statusCode === 413) res.setHeader('Connection', 'close')
      res.end(JSON.stringify({ error: known ? error.message : 'Internal server error' }))
    }
  })

  let closing
  function close() {
    closing ??= new Promise(resolve => server.close(() => {
      db.close()
      resolve()
    }))
    return closing
  }
  return { server, db, close }
}
