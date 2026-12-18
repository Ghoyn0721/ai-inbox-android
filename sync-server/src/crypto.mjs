import {
  createHash, createHmac, randomBytes, randomUUID, scryptSync, timingSafeEqual,
} from 'node:crypto'

export function hashPassword(password) {
  const salt = randomBytes(16)
  return salt.toString('hex') + ':' + scryptSync(password, salt, 64).toString('hex')
}

export function verifyPassword(password, stored) {
  // Perform the same expensive derivation even for an unknown username.
  const [salt, hash] = stored?.split(':') ?? ['', '']
  const actual = scryptSync(password, Buffer.from(salt, 'hex'), 64)
  const expected = Buffer.from(hash, 'hex')
  return actual.length === expected.length && timingSafeEqual(actual, expected)
}

const encode = value => Buffer.from(JSON.stringify(value)).toString('base64url')
const header = encode({ alg: 'HS256', typ: 'JWT' })
const signature = (input, secret) => createHmac('sha256', secret).update(input).digest('base64url')

export function signJwt(userId, deviceId, secret) {
  const iat = Math.floor(Date.now() / 1000)
  const claims = { sub: userId, deviceId, jti: randomUUID(), iat, exp: iat + 30 * 86400 }
  const input = header + '.' + encode(claims)
  return input + '.' + signature(input, secret)
}

export function verifyJwt(token, secret) {
  const parts = token.split('.')
  if (parts.length !== 3 || parts[0] !== header) return null
  const expected = Buffer.from(signature(header + '.' + parts[1], secret))
  const supplied = Buffer.from(parts[2])
  if (supplied.length !== expected.length || !timingSafeEqual(supplied, expected)) return null
  try {
    const claims = JSON.parse(Buffer.from(parts[1], 'base64url').toString('utf8'))
    const now = Math.floor(Date.now() / 1000)
    if (![claims.sub, claims.deviceId, claims.jti].every(id => typeof id === 'string' && id)) return null
    if (!Number.isSafeInteger(claims.iat) || claims.iat > now ||
        !Number.isSafeInteger(claims.exp) || claims.exp <= now) return null
    return claims
  } catch {
    return null
  }
}

export const generateWebhookToken = () => randomBytes(32).toString('base64url')
export const hashToken = token => createHash('sha256').update(token).digest('hex')
export const maskToken = token => token.slice(0, 4) + '…' + token.slice(-4)
