<script setup>
import { onMounted, reactive, ref } from 'vue'
import AppNavbar from '../components/AppNavbar.vue'
import AppModal from '../components/AppModal.vue'
import PaginationBar from '../components/PaginationBar.vue'
import { api } from '../api/http'
import { useToastStore } from '../stores/toast'
import { toLocalInput, fromLocalInput, formatDisplay } from '../utils/datetime'

const toast = useToastStore()

const PAGE_SIZE = 50

const records = ref([])
const total = ref(0)
const page = ref(1)
const category = ref('')
const loading = ref(false)

const CATEGORY_OPTIONS = [
  { value: '', label: '全部分类' },
  { value: 'general', label: '通用' },
  { value: 'health', label: '健康' },
  { value: 'work', label: '工作' },
  { value: 'life', label: '生活' },
]

const CATEGORY_TEXT = {
  general: '通用',
  health: '健康',
  work: '工作',
  life: '生活',
}

const editOpen = ref(false)
const editSaving = ref(false)
const editForm = reactive({
  id: null,
  event_time: '',
  event_description: '',
  key_metrics: '',
  category: 'general',
})

async function loadRecords() {
  loading.value = true
  try {
    const data = await api.listTimeline({
      category: category.value,
      page: page.value,
      page_size: PAGE_SIZE,
    })
    records.value = data.data?.items || []
    total.value = data.data?.total || 0
  } catch (e) {
    toast.error(`加载失败：${e.message}`)
  } finally {
    loading.value = false
  }
}

onMounted(loadRecords)

function onFilterChange(value) {
  category.value = value
  page.value = 1
  loadRecords()
}

function onPageChange(value) {
  page.value = value
  loadRecords()
}

function metricTags(metrics) {
  if (!metrics) return []
  return String(metrics)
    .split(',')
    .map((m) => m.trim())
    .filter(Boolean)
}

async function openEdit(recordId) {
  try {
    const data = await api.getTimeline(recordId)
    const r = data.data
    editForm.id = r.id
    editForm.event_time = toLocalInput(r.event_time)
    editForm.event_description = r.event_description || ''
    editForm.key_metrics = r.key_metrics || ''
    editForm.category = r.category || 'general'
    editOpen.value = true
  } catch (e) {
    toast.error(`加载详情失败：${e.message}`)
  }
}

async function saveEdit() {
  if (!editForm.event_time) {
    toast.warning('事件时间不能为空')
    return
  }
  if (!editForm.event_description.trim()) {
    toast.warning('事件描述不能为空')
    return
  }

  editSaving.value = true
  try {
    await api.updateTimeline(editForm.id, {
      event_time: fromLocalInput(editForm.event_time),
      event_description: editForm.event_description.trim(),
      key_metrics: editForm.key_metrics,
      category: editForm.category,
    })
    toast.success('更新成功')
    editOpen.value = false
    loadRecords()
  } catch (e) {
    toast.error(`更新失败：${e.message}`)
  } finally {
    editSaving.value = false
  }
}

async function deleteRecord(recordId) {
  if (!window.confirm('确定要删除这条记录吗？此操作不可恢复。')) return
  try {
    await api.deleteTimeline(recordId)
    toast.success('已删除')
    loadRecords()
  } catch (e) {
    toast.error(`删除失败：${e.message}`)
  }
}
</script>

<template>
  <AppNavbar />

  <div class="container">
    <div class="card">
      <div class="card-title"><span class="icon">📅</span> 时间线记事</div>

      <div class="filter-bar">
        <select :value="category" @change="onFilterChange($event.target.value)">
          <option v-for="opt in CATEGORY_OPTIONS" :key="opt.value" :value="opt.value">
            {{ opt.label }}
          </option>
        </select>
        <span class="filter-count">共 {{ total }} 条记录</span>
        <router-link to="/" class="btn btn-primary btn-sm spacer">+ 新增记录</router-link>
      </div>

      <div v-if="loading && !records.length" class="empty-state">
        <p>加载中...</p>
      </div>

      <template v-else-if="records.length">
        <div class="timeline">
          <div
            v-for="record in records"
            :key="record.id"
            class="timeline-item"
            :class="record.category"
          >
            <div class="timeline-category">
              {{ CATEGORY_TEXT[record.category] || '通用' }}
            </div>
            <div class="timeline-time">{{ formatDisplay(record.event_time) }}</div>
            <div class="timeline-content">{{ record.event_description }}</div>

            <div v-if="record.key_metrics" class="timeline-metrics">
              <span v-for="m in metricTags(record.key_metrics)" :key="m" class="timeline-metric-tag">
                {{ m }}
              </span>
            </div>

            <div class="timeline-actions">
              <button type="button" class="btn btn-sm btn-secondary" @click="openEdit(record.id)">
                编辑
              </button>
              <button type="button" class="btn btn-sm btn-danger" @click="deleteRecord(record.id)">
                删除
              </button>
            </div>
          </div>
        </div>

        <PaginationBar :page="page" :page-size="PAGE_SIZE" :total="total" @update:page="onPageChange" />
      </template>

      <div v-else class="empty-state">
        <div class="icon">📝</div>
        <p>暂无时间线记录</p>
        <router-link to="/" class="btn btn-primary btn-sm">创建第一条记录</router-link>
      </div>
    </div>

    <!-- 编辑记录 -->
    <AppModal :open="editOpen" title="编辑时间线记录" @close="editOpen = false">
      <div class="form-row">
        <div class="form-group">
          <label>事件时间</label>
          <input v-model="editForm.event_time" type="datetime-local" class="form-control" />
        </div>
        <div class="form-group">
          <label>分类</label>
          <select v-model="editForm.category" class="form-control">
            <option v-for="opt in CATEGORY_OPTIONS.slice(1)" :key="opt.value" :value="opt.value">
              {{ opt.label }}
            </option>
          </select>
        </div>
      </div>
      <div class="form-group">
        <label>事件描述</label>
        <input v-model="editForm.event_description" type="text" class="form-control" />
      </div>
      <div class="form-group">
        <label>关键指标</label>
        <input
          v-model="editForm.key_metrics"
          type="text"
          class="form-control"
          placeholder="如：体温38.5度, 血压120/80"
        />
      </div>

      <template #footer>
        <button type="button" class="btn btn-secondary" @click="editOpen = false">取消</button>
        <button type="button" class="btn btn-primary" :disabled="editSaving" @click="saveEdit">
          {{ editSaving ? '保存中...' : '保存' }}
        </button>
      </template>
    </AppModal>
  </div>
</template>
