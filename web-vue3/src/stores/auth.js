import { defineStore } from 'pinia'
import { api, setToken } from '../api/http'

export const useAuthStore = defineStore('auth', {
  state: () => ({
    user: null,
    ready: false, // 是否已完成首次身份校验
    authConfig: {
      allow_public_registration: true,
      require_email_verification: false,
    },
  }),
  getters: {
    isLoggedIn: (state) => !!state.user,
    isAdmin: (state) => !!state.user?.is_admin,
    username: (state) => state.user?.username || '',
  },
  actions: {
    /** 拉取当前登录用户信息（失败视为未登录） */
    async fetchMe() {
      try {
        const data = await api.me()
        this.user = data.data
        return this.user
      } catch {
        this.user = null
        setToken('')
        return null
      }
    },
    async ensureReady() {
      if (this.ready) return this.user
      await this.fetchMe()
      this.ready = true
      return this.user
    },
    async loadAuthConfig() {
      try {
        const data = await api.authConfig()
        this.authConfig = { ...this.authConfig, ...(data.data || {}) }
      } catch {
        /* 保持默认配置 */
      }
      return this.authConfig
    },
    async login(username, password) {
      const data = await api.login(username, password)
      if (data?.token) setToken(data.token)
      await this.fetchMe()
      this.ready = true
      return data
    },
    async register(username, email, password) {
      const data = await api.register(username, email, password)
      if (data?.token) setToken(data.token)
      if (!data?.need_verify) {
        await this.fetchMe()
        this.ready = true
      }
      return data
    },
    async logout() {
      try {
        await api.logout()
      } catch {
        /* 忽略退出失败 */
      }
      setToken('')
      this.user = null
      this.ready = true
    },
  },
})
