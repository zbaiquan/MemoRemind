<script setup>
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import AppNavbar from '../components/AppNavbar.vue'
import { api } from '../api/http'
import { useToastStore } from '../stores/toast'
import { toLocalInput, fromLocalInput } from '../utils/datetime'

const router = useRouter()
const toast = useToastStore()

const activeTab = ref('reminder')

// ---------- 提醒 ----------
const reminderInput = ref('')
const reminderParsing = ref(false)
const reminderSubmitting = ref(false)
const showReminderResult = ref(false)
const parsedTasks = ref([])

// ---------- 时间线 ----------
const timelineInput = ref('')
const timelineParsing = ref(false)
const timelineSubmitting = ref(false)
const showTimelineResult = ref(false)
const parsedEvents = ref([])

const CATEGORY_OPTIONS = [
  { value: 'general', label: '通用' },
  { value: 'health', label: '健康' },
  { value: 'work', label: '工作' },
  { value: 'life', label: '生活' },
]

function switchTab(tab) {
  activeTab.value = tab
}

function updateTask(idx, field, value) {
  const task = parsedTasks.value[idx]
  if (!task) return
  if (field === 'main_remind_time' || field === 'pre_remind_time') {
    task[field] = value ? fromLocalInput(value) : null
  } else {
    task[field] = value
  }
}

function removeTask(idx) {
  parsedTasks.value.splice(idx, 1)
}

function updateEvent(idx, field, value) {
  const ev = parsedEvents.value[idx]
  if (!ev) return
  if (field === 'event_time') {
    ev[field] = fromLocalInput(value)
  } else {
    ev[field] = value
  }
}

function removeEvent(idx) {
  parsedEvents.value.splice(idx, 1)
}

async function parseReminder() {
  const text = reminderInput.value.trim()
  if (!text) {
    toast.warning('请输入提醒内容')
    return
  }
  reminderParsing.value = true
  try {
    const data = await api.parseReminder(text)
    if (data.success) {
      parsedTasks.value = (data.data && data.data.tasks) || []
      showReminderResult.value = true
      toast.success(`解析成功，共提取 ${parsedTasks.value.length} 条提醒`)
    } else {
      toast.error(`解析失败：${data.error || '未知错误'}`)
    }
  } catch (e) {
    toast.error(`解析失败：${e.message}`)
  } finally {
    reminderParsing.value = false
  }
}

function resetReminder() {
  parsedTasks.value = []
  showReminderResult.value = false
  reminderInput.value = ''
}

async function submitReminders() {
  if (!parsedTasks.value.length) {
    toast.warning('没有可创建的提醒')
    return
  }
  for (let i = 0; i < parsedTasks.value.length; i += 1) {
    const t = parsedTasks.value[i]
    if (!t.title || !t.title.trim()) {
      toast.warning(`第 ${i + 1} 条提醒缺少标题`)
      return
    }
    if (!t.main_remind_time) {
      toast.warning(`第 ${i + 1} 条提醒缺少主提醒时间`)
      return
    }
  }

  reminderSubmitting.value = true
  try {
    const data = await api.createRemindersBatch(parsedTasks.value, reminderInput.value)
    if (data.success) {
      toast.success(`成功创建 ${data.count} 条提醒！`)
      setTimeout(() => router.push('/reminders'), 800)
    } else {
      toast.error(`创建失败：${data.error || '未知错误'}`)
    }
  } catch (e) {
    toast.error(`创建失败：${e.message}`)
  } finally {
    reminderSubmitting.value = false
  }
}

async function parseTimeline() {
  const text = timelineInput.value.trim()
  if (!text) {
    toast.warning('请输入记录内容')
    return
  }
  timelineParsing.value = true
  try {
    const data = await api.parseTimeline(text)
    if (data.success) {
      parsedEvents.value = (data.data && data.data.events) || []
      showTimelineResult.value = true
      toast.success(`解析成功，共提取 ${parsedEvents.value.length} 条事件`)
    } else {
      toast.error(`解析失败：${data.error || '未知错误'}`)
    }
  } catch (e) {
    toast.error(`解析失败：${e.message}`)
  } finally {
    timelineParsing.value = false
  }
}

async function submitTimeline() {
  if (!parsedEvents.value.length) {
    toast.warning('没有可保存的事件')
    return
  }

  timelineSubmitting.value = true
  try {
    const data = await api.createTimelineBatch(parsedEvents.value, timelineInput.value)
    if (data.success) {
      toast.success(`成功保存 ${data.count} 条记录！`)
      setTimeout(() => router.push('/timeline'), 800)
    } else {
      toast.error(`保存失败：${data.error || '未知错误'}`)
    }
  } catch (e) {
    toast.error(`保存失败：${e.message}`)
  } finally {
    timelineSubmitting.value = false
  }
}
</script>

<template>
  <AppNavbar />

  <div class="container">
    <div class="card">
      <div class="btn-row btn-row-left" style="margin-bottom: 20px;">
        <button
          type="button"
          class="btn"
          :class="activeTab === 'reminder' ? 'btn-primary' : 'btn-secondary'"
          @click="switchTab('reminder')"
        >
          ⏰ 创建提醒
        </button>
        <button
          type="button"
          class="btn"
          :class="activeTab === 'timeline' ? 'btn-primary' : 'btn-secondary'"
          @click="switchTab('timeline')"
        >
          📝 时间线记事
        </button>
      </div>

      <!-- 提醒录入 -->
      <div v-show="activeTab === 'reminder'">
        <div class="card-title"><span class="icon">💬</span> 智能提醒录入</div>
        <p class="card-desc">
          用自然语言描述你的提醒，AI 会自动提取时间、地点、材料等信息。
          例如：“下个月1号提醒我签注居住证，地点XX，带上身份证，提前3天提醒”
        </p>

        <div class="form-group">
          <textarea
            v-model="reminderInput"
            class="form-control"
            rows="4"
            placeholder="请输入提醒内容，例如：&#10;明天下午3点提醒我开会，会议室A，带上笔记本&#10;下个月1号提醒我交电费，提前1天提醒"
          ></textarea>
        </div>

        <button type="button" class="btn btn-primary" :disabled="reminderParsing" @click="parseReminder">
          <span v-if="reminderParsing" class="spinner"></span>
          {{ reminderParsing ? '解析中...' : '✨ AI 智能解析' }}
        </button>

        <div v-if="showReminderResult" class="parse-result">
          <h3>📋 解析结果（可修改，共 {{ parsedTasks.length }} 条）</h3>

          <div v-if="!parsedTasks.length" class="empty-state">
            <p>未提取到提醒</p>
          </div>

          <div v-for="(task, idx) in parsedTasks" :key="idx" class="parse-item">
            <div class="parse-item-header">
              <span class="parse-item-title">提醒 {{ idx + 1 }}</span>
              <button type="button" class="btn btn-sm btn-danger" @click="removeTask(idx)">删除</button>
            </div>

            <div class="form-group">
              <label>任务标题</label>
              <input
                type="text"
                class="form-control"
                :value="task.title || ''"
                @change="updateTask(idx, 'title', $event.target.value)"
              />
            </div>

            <div class="form-row">
              <div class="form-group">
                <label>主提醒时间</label>
                <input
                  type="datetime-local"
                  class="form-control"
                  :value="toLocalInput(task.main_remind_time)"
                  @change="updateTask(idx, 'main_remind_time', $event.target.value)"
                />
              </div>
              <div class="form-group">
                <label>前置提醒时间</label>
                <input
                  type="datetime-local"
                  class="form-control"
                  :value="toLocalInput(task.pre_remind_time)"
                  @change="updateTask(idx, 'pre_remind_time', $event.target.value)"
                />
              </div>
            </div>

            <div class="form-row">
              <div class="form-group">
                <label>地点</label>
                <input
                  type="text"
                  class="form-control"
                  :value="task.location || ''"
                  @change="updateTask(idx, 'location', $event.target.value)"
                />
              </div>
              <div class="form-group">
                <label>所需材料</label>
                <input
                  type="text"
                  class="form-control"
                  :value="task.materials || ''"
                  @change="updateTask(idx, 'materials', $event.target.value)"
                />
              </div>
            </div>

            <div class="form-group">
              <label>备注</label>
              <textarea
                class="form-control"
                rows="2"
                :value="task.remark || ''"
                @change="updateTask(idx, 'remark', $event.target.value)"
              ></textarea>
            </div>
          </div>

          <div class="btn-row">
            <button type="button" class="btn btn-secondary" @click="resetReminder">重置</button>
            <button
              type="button"
              class="btn btn-primary"
              :disabled="reminderSubmitting"
              @click="submitReminders"
            >
              {{ reminderSubmitting ? '创建中...' : '✅ 确认创建全部' }}
            </button>
          </div>
        </div>
      </div>

      <!-- 时间线录入 -->
      <div v-show="activeTab === 'timeline'">
        <div class="card-title"><span class="icon">📝</span> 智能时间线记事</div>
        <p class="card-desc">
          用自然语言记录事件，AI 会自动提取时间、事件、关键指标等信息。
          例如：“凌晨2点孩子体温38.5度，3点喂美林，4点复测38.8度”
        </p>

        <div class="form-group">
          <textarea
            v-model="timelineInput"
            class="form-control"
            rows="4"
            placeholder="请输入记录内容，例如：&#10;今天早上8点起床，体重70.5kg&#10;凌晨2点孩子体温38.5度，3点喂美林"
          ></textarea>
        </div>

        <button type="button" class="btn btn-primary" :disabled="timelineParsing" @click="parseTimeline">
          <span v-if="timelineParsing" class="spinner"></span>
          {{ timelineParsing ? '解析中...' : '✨ AI 智能解析' }}
        </button>

        <div v-if="showTimelineResult" class="parse-result">
          <h3>📋 解析结果（可修改）</h3>

          <div v-if="!parsedEvents.length" class="empty-state">
            <p>未提取到事件</p>
          </div>

          <div v-for="(event, idx) in parsedEvents" :key="idx" class="parse-item">
            <div class="parse-item-header">
              <span class="parse-item-title">事件 {{ idx + 1 }}</span>
              <button type="button" class="btn btn-sm btn-danger" @click="removeEvent(idx)">删除</button>
            </div>

            <div class="form-row">
              <div class="form-group">
                <label>事件时间</label>
                <input
                  type="datetime-local"
                  class="form-control"
                  :value="toLocalInput(event.event_time)"
                  @change="updateEvent(idx, 'event_time', $event.target.value)"
                />
              </div>
              <div class="form-group">
                <label>分类</label>
                <select
                  class="form-control"
                  :value="event.category || 'general'"
                  @change="updateEvent(idx, 'category', $event.target.value)"
                >
                  <option v-for="opt in CATEGORY_OPTIONS" :key="opt.value" :value="opt.value">
                    {{ opt.label }}
                  </option>
                </select>
              </div>
            </div>

            <div class="form-group">
              <label>事件描述</label>
              <input
                type="text"
                class="form-control"
                :value="event.event_description || ''"
                @change="updateEvent(idx, 'event_description', $event.target.value)"
              />
            </div>

            <div class="form-group">
              <label>关键指标</label>
              <input
                type="text"
                class="form-control"
                :value="event.key_metrics || ''"
                placeholder="如：体温38.5度, 血压120/80"
                @change="updateEvent(idx, 'key_metrics', $event.target.value)"
              />
            </div>
          </div>

          <div class="btn-row">
            <button
              type="button"
              class="btn btn-primary"
              :disabled="timelineSubmitting"
              @click="submitTimeline"
            >
              {{ timelineSubmitting ? '保存中...' : '✅ 确认保存' }}
            </button>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>
