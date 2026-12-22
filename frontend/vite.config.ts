import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'
import { resolve } from 'node:path'
import { equipmentDevScript, readEquipmentProvenance, writeEquipmentProvenanceMetadata } from './build/git-provenance.ts'

// Optional isolated-stack override; default keeps the documented local backend port.
const apiTarget = process.env.VITE_API_PROXY_TARGET ?? 'http://127.0.0.1:8085'

// Equipment uses the Git SHA regardless of branch. The client sends
// this SHA in the build header for the backend to verify. The marker is
// regenerated in node_modules (never committed) so a stale ON cannot survive.
const equipmentProvenance = readEquipmentProvenance(__dirname)
writeEquipmentProvenanceMetadata(
  resolve(__dirname, 'node_modules/.cache/supercare-equipment-provenance.json'),
  equipmentProvenance,
)

export default defineConfig(({ command, isPreview }) => {
  const dev = command === 'serve' && !isPreview && !process.env.VITEST
  return {
    resolve: {
      alias: { '@': resolve(__dirname, 'src') },
    },
    plugins: [tailwindcss(), react(), dev && {
      name: 'equipment-dev-provenance',
      transformIndexHtml() {
        return [{ tag: 'script', children: equipmentDevScript(__dirname), injectTo: 'head-prepend' }]
      },
    }],
    define: dev ? {} : {
      __EQUIPMENT_ENABLED__: JSON.stringify(equipmentProvenance.enabled),
      __EQUIPMENT_BUILD_SHA__: JSON.stringify(equipmentProvenance.sha),
    },
    server: {
      host: '0.0.0.0',
      proxy: {
        '/api': {
          target: apiTarget,
          changeOrigin: true,
        },
      },
    },
    preview: {
      host: '0.0.0.0',
      proxy: {
        '/api': {
          target: apiTarget,
          changeOrigin: true,
        },
      },
    },
    test: {
      globals: true,
      environment: 'jsdom',
      setupFiles: './src/test/setup.ts',
      css: false,
      // Bound concurrent jsdom instances on high-core, memory-limited hosts.
      pool: 'threads',
      maxWorkers: 3,
      minWorkers: 1,
      testTimeout: 30000,
      include: ['src/**/*.{test,spec}.{ts,tsx}', 'build/**/*.test.ts'],
    },
  } as any
})
