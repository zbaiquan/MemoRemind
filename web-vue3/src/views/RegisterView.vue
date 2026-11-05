<script setup>
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '../stores/auth'
import { ApiError } from '../api/http'

const router = useRouter()
const auth = useAuthStore()

const form = reactive({
  username: '',
  email: '',
  password: '',
  password2: '',
})
const loading = ref(false)
const errorMsg = ref('')
const requireVerify = ref(false)
const allowRegistration = ref(true)

onMounted(async () => {
  await auth.loadAuthConfig()
  requireVerify.value = !!auth.authConfig.require_email_verification
  allowRegistration.value = !!auth.authConfig.allow_public_registration
  if (!allowRegistration.value) {
    errorMsg.value = '系统已关闭公开注册'
  }
})

async function handleSubmit() {
  if (loading.value) return
  errorMsg.value = ''

  if (form.password !== form.password2) {
    errorMsg.value = '两次输入的密码不一致'
    return
  }

  loading.value = true
  try {
    const data = await auth.register(form.username.trim(), form.email.trim(), form.password)
    if (data?.need_verify) {
      await router.push({ name: 'login', query: { notice: 'verify' } })
    } else {
      await router.push('/')
    }
  } catch (e) {
    errorMsg.value = e instanceof ApiError ? e.message : '注册失败，请稍后重试'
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
        <h1>用户注册</h1>
        <p>创建你的 AI 提醒账号</p>
      </div>

      <div v-if="errorMsg" class="login-error">{{ errorMsg }}</div>

      <form v-if="allowRegistration" @submit.prevent="handleSubmit">
        <div class="form-group">
          <label for="username">用户名</label>
          <input
            id="username"
            v-model="form.username"
            type="text"
            class="form-control"
            placeholder="3-50 个字符"
            required
            minlength="3"
            maxlength="50"
          />
        </div>
        <div class="form-group">
          <label for="email">邮箱</label>
          <input
            id="email"
            v-model="form.email"
            type="email"
            class="form-control"
            placeholder="请输入邮箱"
            required
          />
        </div>
        <div class="form-group">
          <label for="password">密码</label>
          <input
            id="password"
            v-model="form.password"
            type="password"
            class="form-control"
            placeholder="至少 6 位"
            required
            minlength="6"
          />
        </div>
        <div class="form-group">
          <label for="password2">确认密码</label>
          <input
            id="password2"
            v-model="form.password2"
            type="password"
            class="form-control"
            placeholder="再次输入密码"
            required
          />
        </div>
        <button type="submit" class="btn btn-primary login-btn" :disabled="loading">
          {{ loading ? '注册中...' : '注 册' }}
        </button>
      </form>

      <div class="login-footer">
        已有账号？<router-link to="/login">返回登录</router-link>
      </div>
      <p v-if="requireVerify" class="login-footer small-text">
        注册后需验证邮箱方可登录
      </p>
    </div>
  </div>
</template>
