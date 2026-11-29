import { fileURLToPath, URL } from 'node:url'

import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import vueDevTools from 'vite-plugin-vue-devtools'
import vuetify from 'vite-plugin-vuetify'

// Where the Spring Boot API runs. Can be overridden: API_TARGET=http://localhost:9090 npm run dev
const apiTarget = process.env.API_TARGET ?? 'http://localhost:8080'

// https://vite.dev/config/
export default defineConfig({
  // vuetify: imports only the Vuetify components that are used (smaller build)
  plugins: [vue(), vuetify({ autoImport: true }), vueDevTools()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  server: {
    port: 5173,
    // Forward all /api requests to the server: no CORS needed, and the image
    // URLs returned by the API (http://localhost:5173/api/...) work directly.
    // Footer links: health check and API docs (Swagger UI) come from the server too.
    proxy: {
      '/api': { target: apiTarget },
      '/actuator': { target: apiTarget },
      '/swagger-ui.html': { target: apiTarget },
      '/swagger-ui': { target: apiTarget },
      '/v3/api-docs': { target: apiTarget },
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
