import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'
import { resolve } from 'node:path'
import { readEquipmentProvenance, writeEquipmentProvenanceMetadata } from './build/git-provenance.ts'

// Optional isolated-stack override; default keeps the documented local backend port.
const apiTarget = process.env.VITE_API_PROXY_TARGET ?? 'http://127.0.0.1:8085'

// Equipment is available only in the exact local branch and only when the
// backend reports the same HEAD SHA through the build header. The marker is
// regenerated in node_modules (never committed) so a stale ON cannot survive.
const equipmentProvenance = readEquipmentProvenance(__dirname)
writeEquipmentProvenanceMetadata(
  resolve(__dirname, 'node_modules/.cache/supercare-equipment-provenance.json'),
  equipmentProvenance,
)

export default defineConfig({
  resolve: {
    alias: { '@': resolve(__dirname, 'src') },
  },
  plugins: [tailwindcss(), react()],
  define: {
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
    testTimeout: 30000,
    include: ['src/**/*.{test,spec}.{ts,tsx}', 'build/**/*.test.ts'],
  },
} as any)
