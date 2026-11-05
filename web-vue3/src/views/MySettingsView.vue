<script setup>
import { onMounted, reactive, ref } from 'vue'
import AppNavbar from '../components/AppNavbar.vue'
import { api } from '../api/http'
import { useToastStore } from '../stores/toast'

const toast = useToastStore()

const webhook = reactive({
  webhook_type: 'dingtalk',
  webhook_keywords: '',
  webhook_url: '',
  webhook_secret: '',
})
const llm = reactive({
  llm_api_url: '',
  llm_api_key: '',
  llm_model: '',
})

const hasWebhookSecret = ref(false)
const hasLlmKey = ref(false)
const savingWebhook = ref(false)
const savingLlm = ref(false)
const testing = ref(false)

const WEBHOOK_TYPES = [
  { value: 'dingtalk', label: '钉钉机器人' },
  { value: 'feishu', label: '飞书机器人' },
  { value: 'custom', label: '自定义' },
]

onMounted(async () => {
  try {
    const data = await api.getMyConfig()
    const c = data.data || {}
    webhook.webhook_type = c.webhook_type || 'dingtalk'
    webhook.webhook_keywords = c.webhook_keywords || ''
    webhook.webhook_url = c.webhook_url || ''
    llm.llm_api_url = c.llm_api_url || ''
    llm.llm_model = c.llm_model || ''
    hasWebhookSecret.value = !!c.webhook_url && c.webhook_secret !== ''
    hasLlmKey.value = !!c.has_llm
  } catch (e) {
    toast.error(`加载个人配置失败：${e.message}`)
  }
})

async function saveWebhook() {
  savingWebhook.value = true
  try {
    const fd = new FormData()
    fd.append('webhook_type', webhook.webhook_type)
    fd.append('webhook_keywords', webhook.webhook_keywords)
    fd.append('webhook_url', webhook.webhook_url)
    if (webhook.webhook_secret) fd.append('webhook_secret', webhook.webhook_secret)
    const data = await api.saveConfig(fd)
    if (data.success) {
      toast.success('保存成功')
      webhook.webhook_secret = ''
    } else {
      toast.error(`保存失败：${data.error || '未知错误'}`)
    }
  } catch (e) {
    toast.error(`保存失败：${e.message}`)
  } finally {
    savingWebhook.value = false
  }
}

async function saveLlm() {
  savingLlm.value = true
  try {
    const fd = new FormData()
    fd.append('llm_api_url', llm.llm_api_url)
    if (llm.llm_api_key) fd.append('llm_api_key', llm.llm_api_key)
    fd.append('llm_model', llm.llm_model)
    const data = await api.saveConfig(fd)
    if (data.success) {
      toast.success('保存成功')
      llm.llm_api_key = ''
    } else {
      toast.error(`保存失败：${data.error || '未知错误'}`)
    }
  } catch (e) {
    toast.error(`保存失败：${e.message}`)
  } finally {
    savingLlm.value = false
  }
}

async function testWebhook() {
  testing.value = true
  try {
    const data = await api.testWebhook()
    if (data.success) toast.success('测试推送成功')
    else toast.error(`测试失败：${data.error || '未知错误'}`)
  } catch (e) {
    toast.error(`测试失败：${e.message}`)
  } finally {
    testing.value = false
  }
}
</script>

<template>
  <AppNavbar />

  <div class="container">
    <div class="card">
      <div class="card-title"><span class="icon">🔔</span> 我的 WebHook 推送</div>
      <p class="card-desc">
        提醒消息将推送到你填写的 WebHook 地址。支持钉钉、飞书机器人。
      </p>

      <div class="form-row">
        <div class="form-group">
          <label>WebHook 类型</label>
          <select v-model="webhook.webhook_type" class="form-control">
            <option v-for="opt in WEBHOOK_TYPES" :key="opt.value" :value="opt.value">
              {{ opt.label }}
            </option>
          </select>
        </div>
        <div class="form-group">
          <label>自定义关键词（选填）</label>
          <input
            v-model="webhook.webhook_keywords"
            type="text"
            class="form-control"
            placeholder="多个用逗号分隔，如：提醒,通知"
          />
        </div>
      </div>

      <div class="form-group">
        <label>WebHook 地址</label>
        <input
          v-model="webhook.webhook_url"
          type="text"
          class="form-control"
          placeholder="请输入你的 WebHook URL"
        />
      </div>

      <div class="form-group">
        <label>签名密钥（选填）</label>
        <input
          v-model="webhook.webhook_secret"
          type="password"
          class="form-control"
          :placeholder="hasWebhookSecret ? '已配置，留空不修改' : '钉钉/飞书机器人的签名密钥'"
        />
      </div>

      <div class="btn-row">
        <button type="button" class="btn btn-secondary" :disabled="testing" @click="testWebhook">
          {{ testing ? '测试中...' : '测试推送' }}
        </button>
        <button type="button" class="btn btn-primary" :disabled="savingWebhook" @click="saveWebhook">
          {{ savingWebhook ? '保存中...' : '保存' }}
        </button>
      </div>
    </div>

    <div class="card">
      <div class="card-title"><span class="icon">🤖</span> 我的大模型 API（选填）</div>
      <p class="card-desc">
        填写后使用你自己的大模型解析提醒/时间线；留空则使用平台默认模型。
      </p>

      <div class="form-group">
        <label>API 地址</label>
        <input
          v-model="llm.llm_api_url"
          type="text"
          class="form-control"
          placeholder="如：https://ark.cn-beijing.volces.com/api/v3/chat/completions"
        />
      </div>
      <div class="form-group">
        <label>API Key</label>
        <input
          v-model="llm.llm_api_key"
          type="password"
          class="form-control"
          :placeholder="hasLlmKey ? '已配置，留空不修改' : '请输入 API Key'"
        />
      </div>
      <div class="form-group">
        <label>模型名称</label>
        <input
          v-model="llm.llm_model"
          type="text"
          class="form-control"
          placeholder="如：doubao-pro-32k"
        />
      </div>

      <div class="btn-row">
        <button type="button" class="btn btn-primary" :disabled="savingLlm" @click="saveLlm">
          {{ savingLlm ? '保存中...' : '保存' }}
        </button>
      </div>
    </div>
  </div>
</template>
