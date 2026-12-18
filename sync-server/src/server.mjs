import { networkInterfaces } from 'node:os'
import { createSyncServer } from './app.mjs'
import { loadConfig } from './config.mjs'

try {
  const config = loadConfig()
  const { server, close } = createSyncServer(config)
  server.on('error', () => {
    console.error('Sync server could not listen. Check HOST and PORT.')
    process.exitCode = 1
    void close()
  })
  server.listen(config.port, config.host, () => {
    const { address, port } = server.address()
    const all = address === '0.0.0.0' || address === '::'
    const local = all ? '127.0.0.1' : address.includes(':') ? '[' + address + ']' : address
    console.log('AI Inbox Sync')
    console.log('Server URL   http://' + local + ':' + port)
    for (const iface of Object.values(networkInterfaces()).flat()) {
      if (iface.family === 'IPv4' && !iface.internal && (all || address === iface.address)) {
        console.log('LAN URL      http://' + iface.address + ':' + port)
      }
    }
  })
  process.once('SIGINT', close)
  process.once('SIGTERM', close)
} catch {
  console.error('Sync server startup failed. Check configuration and data directory permissions.')
  process.exitCode = 1
}
