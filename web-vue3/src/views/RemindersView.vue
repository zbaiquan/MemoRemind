<script setup>
import { onMounted, reactive, ref } from 'vue'
import AppNavbar from '../components/AppNavbar.vue'
import AppModal from '../components/AppModal.vue'
import PaginationBar from '../components/PaginationBar.vue'
import { api } from '../api/http'
import { useToastStore } from '../stores/toast'
import { toLocalInput, fromLocalInput, formatDisplay, formatShort } from '../utils/datetime'

const toast = useToastStore()

const PAGE_SIZE = 20

const tasks = ref([])
const total = ref(0)
const page = ref(1)
const status = ref('')
const loading = ref(false)

const STATUS_OPTIONS = [
  { value: '', label: '全部状态' },
  { value: 'pending', label: '待执行' },
  { value: 'completed', label: '已完成' },
  { value: 'cancelled', label: '已取消' },
  { value: 'failed', label: '执行失败' },
]

const STATUS_TEXT = {
  pending: '待执行',
  completed: '已完成',
  cancelled: '已取消',
  failed: '执行失败',
}

const editOpen = ref(false)
const editSaving = ref(false)
const editForm = reactive({
  id: null,
  title: '',
  main_remind_time: '',
  pre_remind_time: '',
  location: '',
  materials: '',
  remark: '',
})

const logsOpen = ref(false)
const logs = ref([])
const logsLoading = ref(false)

async function loadTasks() {
  loading.value = true
  try {
    const data = await api.listReminders({
      status: status.value,
      page: page.value,
      page_size: PAGE_SIZE,
    })
    tasks.value = data.data?.items || []
    total.value = data.data?.total || 0
  } catch (e) {
    toast.error(`加载失败：${e.message}`)
  } finally {
    loading.value = false
  }
}

onMounted(loadTasks)

function onFilterChange(value) {
  status.value = value
  page.value = 1
  loadTasks()
}

function onPageChange(value) {
  page.value = value
  loadTasks()
}

async function openEdit(taskId) {
  try {
    const data = await api.getReminder(taskId)
    const t = data.data
    editForm.id = t.id
    editForm.title = t.title || ''
    editForm.main_remind_time = toLocalInput(t.main_remind_time)
    editForm.pre_remind_time = toLocalInput(t.pre_remind_time)
    editForm.location = t.location || ''
    editForm.materials = t.materials || ''
    editForm.remark = t.remark || ''
    editOpen.value = true
  } catch (e) {
    toast.error(`加载详情失败：${e.message}`)
  }
}

async function saveEdit() {
  if (!editForm.title.trim()) {
    toast.warning('任务标题不能为空')
    return
  }
  if (!editForm.main_remind_time) {
    toast.warning('主提醒时间不能为空')
    return
  }

  editSaving.value = true
  try {
    await api.updateReminder(editForm.id, {
      title: editForm.title.trim(),
      main_remind_time: fromLocalInput(editForm.main_remind_time),
      pre_remind_time: editForm.pre_remind_time ? fromLocalInput(editForm.pre_remind_time) : '',
      location: editForm.location,
      materials: editForm.materials,
      remark: editForm.remark,
    })
    toast.success('更新成功')
    editOpen.value = false
    loadTasks()
  } catch (e) {
    toast.error(`更新失败：${e.message}`)
  } finally {
    editSaving.value = false
  }
}

async function cancelTask(taskId) {
  if (!window.confirm('确定要取消此提醒任务吗？')) return
  try {
    await api.cancelReminder(taskId)
    toast.success('已取消')
    loadTasks()
  } catch (e) {
    toast.error(`操作失败：${e.message}`)
  }
}

async function deleteTask(taskId) {
  if (!window.confirm('确定要删除此提醒任务吗？此操作不可恢复。')) return
  try {
    await api.deleteReminder(taskId)
    toast.success('已删除')
    loadTasks()
  } catch (e) {
    toast.error(`删除失败：${e.message}`)
  }
}

async function viewLogs(taskId) {
  logsOpen.value = true
  logsLoading.value = true
  logs.value = []
  try {
    const data = await api.reminderLogs(taskId)
    logs.value = data.data || []
  } catch (e) {
    toast.error(`日志加载失败：${e.message}`)
  } finally {
    logsLoading.value = false
  }
}
</script>

<template>
  <AppNavbar />

  <div class="container">
    <div class="card">
      <div class="card-title"><span class="icon">📋</span> 提醒任务管理</div>

      <div class="filter-bar">
        <select :value="status" @change="onFilterChange($event.target.value)">
          <option v-for="opt in STATUS_OPTIONS" :key="opt.value" :value="opt.value">
            {{ opt.label }}
          </option>
        </select>
        <span class="filter-count">共 {{ total }} 条任务</span>
        <router-link to="/" class="btn btn-primary btn-sm spacer">+ 新建提醒</router-link>
      </div>

      <div v-if="loading && !tasks.length" class="empty-state">
        <p>加载中...</p>
      </div>

      <template v-else-if="tasks.length">
        <div class="table-wrap">
          <table class="table">
            <thead>
              <tr>
                <th>任务标题</th>
                <th>主提醒时间</th>
                <th>前置提醒</th>
                <th>地点</th>
                <th>状态</th>
                <th style="width: 220px;">操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="task in tasks" :key="task.id">
                <td>
                  <div style="font-weight: 500;">{{ task.title }}</div>
                  <div v-if="task.remark" class="muted small-text">
                    {{ task.remark.length > 50 ? `${task.remark.slice(0, 50)}...` : task.remark }}
                  </div>
                </td>
                <td>{{ formatDisplay(task.main_remind_time) }}</td>
                <td>
                  <span v-if="task.pre_remind_time">{{ formatShort(task.pre_remind_time) }}</span>
                  <span v-else class="muted">-</span>
                </td>
                <td>{{ task.location || '-' }}</td>
                <td>
                  <span class="badge" :class="`badge-${task.status}`">
                    {{ STATUS_TEXT[task.status] || task.status }}
                  </span>
                </td>
                <td>
                  <div class="actions">
                    <button type="button" class="btn btn-sm btn-secondary" @click="viewLogs(task.id)">
                      日志
                    </button>
                    <template v-if="task.status === 'pending'">
                      <button type="button" class="btn btn-sm btn-warning" @click="openEdit(task.id)">
                        编辑
                      </button>
                      <button type="button" class="btn btn-sm btn-danger" @click="cancelTask(task.id)">
                        取消
                      </button>
                    </template>
                    <button type="button" class="btn btn-sm btn-danger" @click="deleteTask(task.id)">
                      删除
                    </button>
                  </div>
                </td>
              </tr>
            </tbody>
          </table>
        </div>

        <PaginationBar :page="page" :page-size="PAGE_SIZE" :total="total" @update:page="onPageChange" />
      </template>

      <div v-else class="empty-state">
        <div class="icon">📭</div>
        <p>暂无提醒任务</p>
        <router-link to="/" class="btn btn-primary btn-sm">创建第一个提醒</router-link>
      </div>
    </div>

    <!-- 编辑任务 -->
    <AppModal :open="editOpen" title="编辑提醒任务" @close="editOpen = false">
      <div class="form-group">
        <label>任务标题</label>
        <input v-model="editForm.title" type="text" class="form-control" />
      </div>
      <div class="form-row">
        <div class="form-group">
          <label>主提醒时间</label>
          <input v-model="editForm.main_remind_time" type="datetime-local" class="form-control" />
        </div>
        <div class="form-group">
          <label>前置提醒时间</label>
          <input v-model="editForm.pre_remind_time" type="datetime-local" class="form-control" />
        </div>
      </div>
      <div class="form-row">
        <div class="form-group">
          <label>地点</label>
          <input v-model="editForm.location" type="text" class="form-control" />
        </div>
        <div class="form-group">
          <label>所需材料</label>
          <input v-model="editForm.materials" type="text" class="form-control" />
        </div>
      </div>
      <div class="form-group">
        <label>备注</label>
        <textarea v-model="editForm.remark" class="form-control" rows="2"></textarea>
      </div>

      <template #footer>
        <button type="button" class="btn btn-secondary" @click="editOpen = false">取消</button>
        <button type="button" class="btn btn-primary" :disabled="editSaving" @click="saveEdit">
          {{ editSaving ? '保存中...' : '保存' }}
        </button>
      </template>
    </AppModal>

    <!-- 推送日志 -->
    <AppModal :open="logsOpen" title="推送日志" @close="logsOpen = false">
      <div v-if="logsLoading" class="empty-state">
        <p>加载中...</p>
      </div>

      <template v-else-if="logs.length">
        <div class="table-wrap">
          <table class="table">
            <thead>
              <tr>
                <th>类型</th>
                <th>时间</th>
                <th>状态</th>
                <th>重试</th>
              </tr>
            </thead>
            <tbody>
              <template v-for="log in logs" :key="log.id">
                <tr>
                  <td>{{ log.remind_type === 'main' ? '主提醒' : '前置提醒' }}</td>
                  <td>{{ log.push_time }}</td>
                  <td>
                    <span class="badge" :class="`badge-${log.status}`">
                      {{ log.status === 'success' ? '成功' : '失败' }}
                    </span>
                  </td>
                  <td>{{ log.retry_count }} 次</td>
                </tr>
                <tr v-if="log.error_message">
                  <td colspan="4" style="color: #dc2626; font-size: 12px;">
                    错误：{{ log.error_message }}
                  </td>
                </tr>
              </template>
            </tbody>
          </table>
        </div>
      </template>

      <div v-else class="empty-state">
        <p>暂无推送日志</p>
      </div>

      <template #footer>
        <button type="button" class="btn btn-secondary" @click="logsOpen = false">关闭</button>
      </template>
    </AppModal>
  </div>
</template>
