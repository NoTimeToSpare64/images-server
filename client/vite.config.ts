import { createHash, timingSafeEqual } from 'node:crypto'
import { fileURLToPath, URL } from 'node:url'

import { defineConfig, type Plugin, type ProxyOptions } from 'vite'
import vue from '@vitejs/plugin-vue'
import vueDevTools from 'vite-plugin-vue-devtools'
import vuetify from 'vite-plugin-vuetify'

// Where the Spring Boot API runs. Can be overridden: API_TARGET=http://localhost:9090 npm run dev
const apiTarget = process.env.API_TARGET ?? 'http://localhost:8080'

// Development only: LAN_PASSWORD=... npm run dev makes the dev server reachable on the local
// network (e.g. from a phone), behind the browser's password prompt. Without it, only this computer.
const lanPassword = process.env.LAN_PASSWORD || undefined

/**
 * Asks every device except this computer for the LAN password (HTTP Basic, any username).
 * Only for `vite` (dev server), never part of a build.
 */
function lanPasswordProtection(password: string): Plugin {
  const digest = (value: string) => createHash('sha256').update(value).digest()
  const expected = digest(password)
  const isThisComputer = (address?: string) =>
    address === '127.0.0.1' || address === '::1' || address === '::ffff:127.0.0.1'
  const hasPassword = (header?: string) => {
    if (!header?.startsWith('Basic ')) return false
    const credentials = Buffer.from(header.slice(6), 'base64').toString()
    return timingSafeEqual(digest(credentials.slice(credentials.indexOf(':') + 1)), expected)
  }
  return {
    name: 'lan-password-protection',
    apply: 'serve',
    // runs before Vite's own middleware (pages, modules and the /api proxy)
    configureServer(server) {
      server.middlewares.use((req, res, next) => {
        if (isThisComputer(req.socket.remoteAddress) || hasPassword(req.headers.authorization)) {
          return next()
        }
        res.statusCode = 401
        res.setHeader(
          'WWW-Authenticate',
          'Basic realm="Image Server (development)", charset="UTF-8"',
        )
        res.end('Password required')
      })
    },
  }
}

const toApi: ProxyOptions = {
  target: apiTarget,
  // The browser sends the LAN password with every request; the API would read it as an
  // (invalid) admin login, so it is removed before forwarding.
  configure: lanPassword
    ? (proxy) => proxy.on('proxyReq', (proxyReq) => proxyReq.removeHeader('authorization'))
    : undefined,
}

// https://vite.dev/config/
export default defineConfig({
  // vuetify: imports only the Vuetify components that are used (smaller build)
  plugins: [
    vue(),
    vuetify({ autoImport: true }),
    vueDevTools(),
    lanPassword ? lanPasswordProtection(lanPassword) : undefined,
  ],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  server: {
    port: 5173,
    // on the local network only when protected by LAN_PASSWORD
    host: lanPassword ? true : undefined,
    // Forward all /api requests to the server: no CORS needed, and the image
    // URLs returned by the API (http://localhost:5173/api/...) work directly.
    // Footer links: health check and API docs (Swagger UI) come from the server too.
    proxy: {
      '/api': toApi,
      '/actuator': toApi,
      '/swagger-ui.html': toApi,
      '/swagger-ui': toApi,
      '/v3/api-docs': toApi,
    },
  },
  build: {
    rolldownOptions: {
      output: {
        // Vendor code in a few stable chunks: they only change when a dependency is updated,
        // so browsers keep them cached across app releases. Vuetify components are left out
        // of the vuetify group on purpose: they stay with the (lazy) page or dialog that uses them.
        codeSplitting: {
          groups: [
            {
              name: 'vue',
              test: /node_modules[\\/](@vue|vue|vue-router|pinia)[\\/]/,
              priority: 30,
            },
            {
              name: 'tanstack',
              test: /node_modules[\\/]@tanstack[\\/]/,
              priority: 20,
            },
            {
              name: 'vuetify',
              test: /node_modules[\\/]vuetify[\\/](?!lib[\\/]components[\\/])/,
              priority: 10,
            },
          ],
        },
      },
    },
  },
})
