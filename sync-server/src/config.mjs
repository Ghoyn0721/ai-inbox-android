import { randomBytes } from 'node:crypto'
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs'
import { dirname, join, resolve } from 'node:path'

function persistentSecret(dataDir) {
  mkdirSync(dataDir, { recursive: true, mode: 0o700 })
  const path = join(dataDir, '.jwt-secret')
  try {
    writeFileSync(path, randomBytes(32).toString('hex'), { flag: 'wx', mode: 0o600 })
  } catch (error) {
    if (error.code !== 'EEXIST') throw error
  }
  const key = readFileSync(path, 'utf8').trim()
  if (!/^[a-f0-9]{64}$/i.test(key)) throw new Error('Invalid JWT secret file')
  return key
}

export function loadConfig(options = {}) {
  const host = options.host ?? process.env.HOST ?? '0.0.0.0'
  const port = Number(options.port ?? process.env.PORT ?? 8787)
  if (!Number.isInteger(port) || port < 0 || port > 65535) throw new Error('Invalid port')
  const dataDir = resolve(options.dataDir ?? process.env.DATA_DIR ?? './data')
  const dbPath = options.dbPath ?? process.env.DB_PATH ?? join(dataDir, 'sync.sqlite')
  if (dbPath !== ':memory:') mkdirSync(dirname(dbPath), { recursive: true, mode: 0o700 })
  const jwtSecret = (options.jwtSecret ?? process.env.JWT_SECRET) || persistentSecret(dataDir)
  return { host, port, dataDir, dbPath, jwtSecret }
}
