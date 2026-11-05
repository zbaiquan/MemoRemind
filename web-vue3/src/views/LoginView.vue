<script setup>
import { onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '../stores/auth'
import { ApiError } from '../api/http'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const form = reactive({ username: '', password: '' })
const loading = ref(false)
const errorMsg = ref('')
const successMsg = ref('')

onMounted(async () => {
  await auth.loadAuthConfig()
  if (route.query.verified === '1') {
    successMsg.value = '邮箱验证成功，请登录'
  }
  if (route.query.notice === 'verify') {
    successMsg.value = '注册成功，请查收验证邮件完成邮箱验证后再登录'
  }
  const err = route.query.error
  if (err === 'unverified') errorMsg.value = '请先完成邮箱验证后再登录'
  else if (err === 'closed') errorMsg.value = '系统已关闭公开注册'
  else if (err === 'verify_expired') errorMsg.value = '验证链接无效或已过期'
})

async function handleSubmit() {
  if (loading.value) return
  errorMsg.value = ''
  if (!form.username.trim() || !form.password) {
    errorMsg.value = '请输入用户名和密码'
    return
  }
  loading.value = true
  try {
    await auth.login(form.username.trim(), form.password)
    router.push(route.query.redirect || '/')
  } catch (e) {
    errorMsg.value = e instanceof ApiError ? e.message : '登录失败，请稍后重试'
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="login-wrapper">
    <div class="login-card">
      <div class="login-header">
        <div class="logo">⏰</div>
        <h1>AI 提醒系统</h1>
        <p>智能定时提醒 · 结构化时间线记事</p>
      </div>

      <div v-if="successMsg" class="login-success">{{ successMsg }}</div>
      <div v-if="errorMsg" class="login-error">{{ errorMsg }}</div>

      <form @submit.prevent="handleSubmit">
        <div class="form-group">
          <label for="username">用户名</label>
          <input
            id="username"
            v-model="form.username"
            type="text"
            class="form-control"
            placeholder="请输入用户名"
            required
            autofocus
          />
        </div>
        <div class="form-group">
          <label for="password">密码</label>
          <input
            id="password"
            v-model="form.password"
            type="password"
            class="form-control"
            placeholder="请输入密码"
            required
          />
        </div>
        <button type="submit" class="btn btn-primary login-btn" :disabled="loading">
          {{ loading ? '登录中...' : '登 录' }}
        </button>
      </form>

      <div v-if="auth.authConfig.allow_public_registration" class="login-footer">
        还没有账号？<router-link to="/register">立即注册</router-link>
      </div>
    </div>
  </div>
</template>
