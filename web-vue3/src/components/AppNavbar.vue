<script setup>
import { useRouter } from 'vue-router'
import { useAuthStore } from '../stores/auth'

const router = useRouter()
const auth = useAuthStore()

const links = [
  { name: 'home', label: '首页', to: '/' },
  { name: 'reminders', label: '提醒任务', to: '/reminders' },
  { name: 'timeline', label: '时间线', to: '/timeline' },
  { name: 'my-settings', label: '个人设置', to: '/my/settings' },
]

const adminLinks = [
  { name: 'settings', label: '平台设置', to: '/settings' },
  { name: 'admin-users', label: '用户管理', to: '/admin/users' },
]

async function handleLogout() {
  await auth.logout()
  router.push({ name: 'login' })
}
</script>

<template>
  <nav class="navbar">
    <div class="navbar-brand">
      <span class="icon">⏰</span>
      <span>AI 提醒系统</span>
    </div>

    <ul class="navbar-menu">
      <li v-for="item in links" :key="item.name">
        <router-link :to="item.to" :class="{ active: $route.name === item.name }">
          {{ item.label }}
        </router-link>
      </li>
      <li v-for="item in adminLinks" v-if="auth.isAdmin" :key="item.name">
        <router-link :to="item.to" :class="{ active: $route.name === item.name }">
          {{ item.label }}
        </router-link>
      </li>
    </ul>

    <div class="navbar-user">
      <span v-if="auth.username" class="navbar-username">{{ auth.username }}</span>
      <button type="button" class="logout-btn" @click="handleLogout">退出</button>
    </div>
  </nav>
</template>
