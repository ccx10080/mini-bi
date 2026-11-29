import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { resolve } from 'path'

export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: {
      '@': resolve(__dirname, 'src')
    }
  },
  server: {
    port: 5173,
    proxy: {
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: true
      }
    }
  },
  build: {
    // 直接构建到 mini-bi-server 静态资源目录，保持单 JAR 一键交付
    outDir: '../mini-bi-server/src/main/resources/static',
    emptyOutDir: true,
    chunkSizeWarningLimit: 1200,
    rollupOptions: {
      output: {
        manualChunks(id) {
          if (id.includes('@visactor')) return 'vendor-vtable'
          if (id.includes('echarts') || id.includes('zrender')) return 'vendor-echarts'
          if (id.includes('@arco-design')) return 'vendor-arco'
          if (id.includes('node_modules')) return 'vendor-core'
        }
      }
    }
  }
})
