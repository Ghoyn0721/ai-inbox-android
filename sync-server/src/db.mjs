import { DatabaseSync } from 'node:sqlite'
import { randomUUID } from 'node:crypto'
import { hashPassword, verifyPassword } from './crypto.mjs'
import { HttpError } from './validators.mjs'

const kinds = ['messages', 'todos', 'briefings', 'rules']

export function openDatabase(path) {
  const db = new DatabaseSync(path)
  db.exec(`
    PRAGMA busy_timeout = 5000;
    PRAGMA journal_mode = WAL;
    PRAGMA foreign_keys = ON;
    CREATE TABLE IF NOT EXISTS users (
      id TEXT PRIMARY KEY, username TEXT UNIQUE NOT NULL, password_hash TEXT NOT NULL
    ) STRICT;
    CREATE TABLE IF NOT EXISTS devices (
      id TEXT PRIMARY KEY, user_id TEXT NOT NULL REFERENCES users ON DELETE CASCADE,
      name TEXT NOT NULL, platform TEXT NOT NULL
    ) STRICT;
    CREATE INDEX IF NOT EXISTS device_owner ON devices(user_id);
    CREATE TABLE IF NOT EXISTS revoked_tokens (
      jti TEXT PRIMARY KEY, user_id TEXT NOT NULL REFERENCES users ON DELETE CASCADE,
      expires_at INTEGER NOT NULL
    ) STRICT;
    CREATE TABLE IF NOT EXISTS webhook_tokens (
      user_id TEXT PRIMARY KEY REFERENCES users ON DELETE CASCADE,
      token_hash TEXT UNIQUE NOT NULL, masked_preview TEXT NOT NULL
    ) STRICT;
    CREATE TABLE IF NOT EXISTS user_seq (
      user_id TEXT PRIMARY KEY REFERENCES users ON DELETE CASCADE,
      server_seq INTEGER NOT NULL DEFAULT 0
    ) STRICT;
  `)
  for (const kind of kinds) {
    db.exec(`CREATE TABLE IF NOT EXISTS sync_${kind} (
      user_id TEXT NOT NULL REFERENCES users ON DELETE CASCADE,
      item_key TEXT NOT NULL, updated_at INTEGER NOT NULL, server_seq INTEGER NOT NULL,
      payload TEXT NOT NULL CHECK(json_valid(payload)),
      PRIMARY KEY (user_id, item_key), UNIQUE (user_id, server_seq)
    ) STRICT;`)
  }
  return db
}

function transaction(db, action, begin = 'BEGIN IMMEDIATE') {
  db.exec(begin)
  try {
    const result = action()
    db.exec('COMMIT')
    return result
  } catch (error) {
    db.exec('ROLLBACK')
    throw error
  }
}

export function authenticate(db, { username, password, deviceName, platform }, register) {
  let user
  if (register) {
    user = { id: randomUUID(), username }
  } else {
    const row = db.prepare('SELECT * FROM users WHERE username=?').get(username)
    if (!verifyPassword(password, row?.password_hash)) throw new HttpError(401, 'Invalid credentials')
    user = { id: row.id, username }
  }
  const passwordHash = register ? hashPassword(password) : null
  const device = { id: randomUUID(), name: deviceName, platform }
  return transaction(db, () => {
    if (register) {
      const result = db.prepare('INSERT INTO users VALUES (?,?,?) ON CONFLICT(username) DO NOTHING')
        .run(user.id, username, passwordHash)
      if (!result.changes) throw new HttpError(409, 'Username already registered')
      db.prepare('INSERT INTO user_seq(user_id) VALUES (?)').run(user.id)
    }
    db.prepare('INSERT INTO devices VALUES (?,?,?,?)').run(device.id, user.id, deviceName, platform)
    db.prepare('DELETE FROM revoked_tokens WHERE expires_at <= unixepoch()').run()
    return { user, device }
  })
}

export function sessionUser(db, claims) {
  const user = claims && db.prepare(`
    SELECT u.id, u.username FROM users u JOIN devices d ON d.user_id = u.id
    WHERE u.id=? AND d.id=? AND NOT EXISTS (SELECT 1 FROM revoked_tokens WHERE jti=?)
  `).get(claims.sub, claims.deviceId, claims.jti)
  if (!user) throw new HttpError(401, 'Unauthorized')
  return user
}

function currentSeq(db, userId) {
  return db.prepare('SELECT server_seq FROM user_seq WHERE user_id=?').get(userId).server_seq
}

// All writers hold the SQLite write lock before comparing timestamps. A stale
// update affects zero rows, so the next accepted update can use the same number.
export function push(db, userId, batch) {
  return transaction(db, () => {
    let serverSeq = currentSeq(db, userId)
    const accepted = {}
    for (const kind of kinds) {
      const rows = kind === 'rules' ? [batch.rulesBundle].filter(Boolean) : batch[kind] ?? []
      accepted[kind] = 0
      if (!rows.length) continue
      const upsert = db.prepare(`
        INSERT INTO sync_${kind}(user_id, item_key, updated_at, server_seq, payload)
        VALUES (?,?,?,?,?)
        ON CONFLICT(user_id, item_key) DO UPDATE SET
          updated_at=excluded.updated_at, server_seq=excluded.server_seq, payload=excluded.payload
        WHERE excluded.updated_at >= updated_at
      `)
      for (const row of rows) {
        const key = row.syncId ?? row.briefingDate ?? 'settings'
        const next = serverSeq + 1
        const result = upsert.run(userId, key, row.updatedAtMillis, next,
          JSON.stringify({ ...row, serverSeq: next }))
        if (result.changes) {
          accepted[kind]++
          serverSeq = next
        }
      }
    }
    db.prepare('UPDATE user_seq SET server_seq=? WHERE user_id=?').run(serverSeq, userId)
    return { ok: true, accepted, serverSeq, serverTimeMillis: Date.now() }
  })
}

const changes = kinds.map(kind => `
  SELECT '${kind}' AS kind, server_seq, payload FROM sync_${kind}
  WHERE user_id=$user AND server_seq>$since
`).join(' UNION ALL ')

export function pull(db, userId, sinceSeq, limit) {
  return transaction(db, () => {
    const rows = db.prepare(changes + ' ORDER BY server_seq LIMIT $count')
      .all({ $user: userId, $since: sinceSeq, $count: limit + 1 })
    const hasMore = rows.length > limit
    if (hasMore) rows.pop()
    const result = {
      serverSeq: rows.at(-1)?.server_seq ?? currentSeq(db, userId),
      hasMore, serverTimeMillis: Date.now(), messages: [], todos: [], briefings: [],
    }
    for (const { kind, payload } of rows) {
      if (kind === 'rules') result.rulesBundle = JSON.parse(payload)
      else result[kind].push(JSON.parse(payload))
    }
    return result
  }, 'BEGIN')
}

export function dashboard(db, userId) {
  return transaction(db, () => {
    const important = `FROM sync_messages WHERE user_id=? AND NOT coalesce(payload->>'deleted',0)
      AND payload->>'priority' IN ('P0','P1')`
    const counts = db.prepare(`SELECT count(*) FILTER (WHERE payload->>'priority'='P0') AS urgentCount,
      count(*) FILTER (WHERE payload->>'priority'='P1') AS importantCount ${important}`).get(userId)
    const recent = db.prepare(`SELECT payload ${important}
      ORDER BY payload->>'receivedAtMillis' DESC, server_seq DESC LIMIT 20`).all(userId)
    const active = db.prepare(`SELECT payload FROM sync_todos WHERE user_id=?
      AND NOT coalesce(payload->>'deleted',0) AND payload->>'status' IN ('OPEN','SNOOZED')
      ORDER BY updated_at DESC, server_seq DESC`).all(userId)
    const latest = db.prepare(`SELECT payload FROM sync_briefings WHERE user_id=?
      ORDER BY item_key DESC LIMIT 1`).get(userId)
    return {
      ...counts, openTodoCount: active.length, latestBriefing: latest ? JSON.parse(latest.payload) : null,
      recentImportantMessages: recent.map(row => JSON.parse(row.payload)),
      activeTodos: active.map(row => JSON.parse(row.payload)),
      serverSeq: currentSeq(db, userId), serverTimeMillis: Date.now(),
    }
  }, 'BEGIN')
}
