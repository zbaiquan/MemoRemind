import { fileURLToPath, URL } from 'node:url'
import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'

// 后端地址：默认指向本地 FastAPI 服务，可用 VITE_BACKEND_URL 覆盖
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '')
  const backend = env.VITE_BACKEND_URL || 'http://127.0.0.1:8000'

  // 需要透传给后端的路径（页面路由 + API + 认证接口）
  // /auth/* 通过 rewrite 映射到后端的 /login、/register、/logout、/verify-email，
  // 避免与前端自身的 /login、/register 路由冲突。
  const proxy = {
    '/api': { target: backend, changeOrigin: true },
    '/auth/login': { target: backend, changeOrigin: true, rewrite: (p) => p.replace(/^\/auth/, '') },
    '/auth/register': { target: backend, changeOrigin: true, rewrite: (p) => p.replace(/^\/auth/, '') },
    '/auth/logout': { target: backend, changeOrigin: true, rewrite: (p) => p.replace(/^\/auth/, '') },
    '/auth/verify-email': { target: backend, changeOrigin: true, rewrite: (p) => p.replace(/^\/auth/, '') },
  }

  return {
    plugins: [vue()],
    resolve: {
      alias: {
        '@': fileURLToPath(new URL('./src', import.meta.url)),
      },
    },
    server: {
      host: '0.0.0.0',
      port: Number(env.VITE_PORT || 5173),
      proxy,
    },
    build: {
      outDir: 'dist',
      sourcemap: false,
    },
  }
})
