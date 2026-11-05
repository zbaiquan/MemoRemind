<script setup>
import { onMounted, reactive, ref } from 'vue'
import AppNavbar from '../components/AppNavbar.vue'
import AppModal from '../components/AppModal.vue'
import { api } from '../api/http'
import { useToastStore } from '../stores/toast'

const toast = useToastStore()

const users = ref([])
const loading = ref(false)

const createOpen = ref(false)
const creating = ref(false)
const createForm = reactive({
  username: '',
  email: '',
  password: '',
  is_admin: false,
})

async function loadUsers() {
  loading.value = true
  try {
    const data = await api.listUsers()
    users.value = data.data || []
  } catch (e) {
    toast.error(`加载用户列表失败：${e.message}`)
  } finally {
    loading.value = false
  }
}

onMounted(loadUsers)

async function toggleActive(user) {
  try {
    await api.toggleUserActive(user.id)
    toast.success(user.is_active ? '已禁用该用户' : '已启用该用户')
    loadUsers()
  } catch (e) {
    toast.error(`操作失败：${e.message}`)
  }
}

async function toggleAdmin(user) {
  try {
    await api.toggleUserAdmin(user.id)
    toast.success(user.is_admin ? '已取消管理员身份' : '已设为管理员')
    loadUsers()
  } catch (e) {
    toast.error(`操作失败：${e.message}`)
  }
}

async function resetPassword(user) {
  const pwd = window.prompt(`请输入「${user.username}」的新密码（至少 6 位）`)
  if (!pwd) return
  try {
    await api.resetUserPassword(user.id, pwd)
    toast.success('密码已重置')
  } catch (e) {
    toast.error(`重置失败：${e.message}`)
  }
}

async function deleteUser(user) {
  if (!window.confirm(`确定删除用户「${user.username}」吗？此操作不可恢复。`)) return
  try {
    await api.deleteUser(user.id)
    toast.success('已删除')
    loadUsers()
  } catch (e) {
    toast.error(`删除失败：${e.message}`)
  }
}

function openCreate() {
  createForm.username = ''
  createForm.email = ''
  createForm.password = ''
  createForm.is_admin = false
  createOpen.value = true
}

async function submitCreate() {
  if (!createForm.username || createForm.username.trim().length < 3) {
    toast.warning('用户名至少 3 位')
    return
  }
  if (!createForm.password || createForm.password.length < 6) {
    toast.warning('密码至少 6 位')
    return
  }

  creating.value = true
  try {
    await api.createUser({
      username: createForm.username.trim(),
      email: createForm.email.trim(),
      password: createForm.password,
      is_admin: createForm.is_admin,
    })
    toast.success('用户创建成功')
    createOpen.value = false
    loadUsers()
  } catch (e) {
    toast.error(`创建失败：${e.message}`)
  } finally {
    creating.value = false
  }
}
</script>

<template>
  <AppNavbar />

  <div class="container">
    <div class="page-header">
      <h1>用户管理</h1>
      <button type="button" class="btn btn-primary" @click="openCreate">+ 新建用户</button>
    </div>

    <div class="card">
      <div v-if="loading && !users.length" class="empty-state">
        <p>加载中...</p>
      </div>

      <div v-else-if="users.length" class="table-wrap">
        <table class="table">
          <thead>
            <tr>
              <th>ID</th>
              <th>用户名</th>
              <th>邮箱</th>
              <th>状态</th>
              <th>邮箱验证</th>
              <th>管理员</th>
              <th>注册时间</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="user in users" :key="user.id">
              <td>{{ user.id }}</td>
              <td>{{ user.username }}</td>
              <td>{{ user.email || '-' }}</td>
              <td>
                <span class="tag" :class="user.is_active ? 'tag-success' : 'tag-danger'">
                  {{ user.is_active ? '启用' : '禁用' }}
                </span>
              </td>
              <td>
                <span class="tag" :class="user.is_verified ? 'tag-success' : 'tag-warning'">
                  {{ user.is_verified ? '已验证' : '未验证' }}
                </span>
              </td>
              <td>
                <span v-if="user.is_admin" class="tag tag-primary">管理员</span>
                <span v-else class="muted">-</span>
              </td>
              <td>{{ user.created_at || '-' }}</td>
              <td>
                <div class="actions">
                  <button type="button" class="btn btn-sm" @click="toggleActive(user)">
                    {{ user.is_active ? '禁用' : '启用' }}
                  </button>
                  <button type="button" class="btn btn-sm" @click="toggleAdmin(user)">
                    {{ user.is_admin ? '取消管理员' : '设为管理员' }}
                  </button>
                  <button type="button" class="btn btn-sm" @click="resetPassword(user)">重置密码</button>
                  <button type="button" class="btn btn-sm btn-danger" @click="deleteUser(user)">
                    删除
                  </button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <div v-else class="empty-state">
        <p>暂无用户</p>
      </div>
    </div>

    <!-- 新建用户 -->
    <AppModal :open="createOpen" title="新建用户" @close="createOpen = false">
      <div class="form-group">
        <label>用户名</label>
        <input v-model="createForm.username" type="text" class="form-control" minlength="3" />
      </div>
      <div class="form-group">
        <label>邮箱</label>
        <input v-model="createForm.email" type="email" class="form-control" />
      </div>
      <div class="form-group">
        <label>初始密码</label>
        <input v-model="createForm.password" type="password" class="form-control" minlength="6" />
      </div>
      <div class="form-group">
        <label class="checkbox-label">
          <input v-model="createForm.is_admin" type="checkbox" />
          设为管理员
        </label>
      </div>

      <template #footer>
        <button type="button" class="btn btn-secondary" @click="createOpen = false">取消</button>
        <button type="button" class="btn btn-primary" :disabled="creating" @click="submitCreate">
          {{ creating ? '创建中...' : '创建' }}
        </button>
      </template>
    </AppModal>
  </div>
</template>
