<script setup>
import { onMounted, reactive, ref } from 'vue'
import AppNavbar from '../components/AppNavbar.vue'
import { api } from '../api/http'
import { useToastStore } from '../stores/toast'

const toast = useToastStore()

const LLM_PROVIDERS = [
  { value: 'doubao', label: '豆包 (火山引擎)' },
  { value: 'qwen', label: '通义千问 (阿里云)' },
  { value: 'openai', label: 'OpenAI 兼容' },
]

const WEBHOOK_TYPES = [
  { value: 'dingtalk', label: '钉钉机器人' },
  { value: 'feishu', label: '飞书机器人' },
  { value: 'custom', label: '自定义' },
]

const llm = reactive({
  llm_provider: 'doubao',
  llm_model: '',
  llm_api_key: '',
  llm_api_url: '',
  llm_timeout: 30,
})

const webhook = reactive({
  webhook_type: 'dingtalk',
  webhook_max_retries: 3,
  webhook_url: '',
  webhook_secret: '',
  webhook_keywords: '',
  webhook_retry_interval: 60,
})

const registration = reactive({
  allow_public_registration: true,
  require_email_verification: false,
})

const smtp = reactive({
  smtp_host: '',
  smtp_port: 465,
  smtp_user: '',
  smtp_password: '',
  smtp_from: '',
  smtp_use_ssl: '1',
})

const appUpdate = reactive({
  app_latest_version: '',
  app_min_support_version: '',
  app_update_title: '',
  app_update_content: '',
  app_update_url: '',
  app_force_update: false,
})

const hasLlmKey = ref(false)
const hasWebhookSecret = ref(false)
const hasSmtpPassword = ref(false)

const saving = ref('')
const testing = ref('')

onMounted(async () => {
  try {
    const data = await api.getPlatformConfig()
    const c = data.data || {}

    llm.llm_provider = c.llm_provider || 'doubao'
    llm.llm_model = c.llm_model || ''
    llm.llm_api_url = c.llm_api_url || ''
    llm.llm_timeout = c.llm_timeout || 30
    hasLlmKey.value = !!c.llm_api_key

    webhook.webhook_type = c.webhook_type || 'dingtalk'
    webhook.webhook_url = c.webhook_url || ''
    webhook.webhook_keywords = c.webhook_keywords || ''
    webhook.webhook_max_retries = c.webhook_max_retries || 3
    webhook.webhook_retry_interval = c.webhook_retry_interval || 60
    hasWebhookSecret.value = !!c.webhook_secret

    registration.allow_public_registration = c.allow_public_registration === '1'
    registration.require_email_verification = c.require_email_verification === '1'

    smtp.smtp_host = c.smtp_host || ''
    smtp.smtp_port = c.smtp_port || 465
    smtp.smtp_user = c.smtp_user || ''
    smtp.smtp_from = c.smtp_from || ''
    smtp.smtp_use_ssl = c.smtp_use_ssl === '0' ? '0' : '1'
    hasSmtpPassword.value = !!c.smtp_password

    appUpdate.app_latest_version = c.app_latest_version || ''
    appUpdate.app_min_support_version = c.app_min_support_version || ''
    appUpdate.app_update_title = c.app_update_title || ''
    appUpdate.app_update_content = c.app_update_content || ''
    appUpdate.app_update_url = c.app_update_url || ''
    appUpdate.app_force_update = c.app_force_update === '1'
  } catch (e) {
    toast.error(`加载平台配置失败：${e.message}`)
  }
})

/** 组装平台配置表单：_scope=platform；复选框按「先 0 后 1」追加，保证后端取到最后一个值 */
function platformForm(entries) {
  const fd = new FormData()
  fd.append('_scope', 'platform')
  Object.entries(entries).forEach(([k, v]) => fd.append(k, v))
  return fd
}

async function save(name, fd, successText = '配置保存成功') {
  saving.value = name
  try {
    const data = await api.saveConfig(fd)
    if (data.success) {
      toast.success(successText)
    } else {
      toast.error(`保存失败：${data.error || '未知错误'}`)
    }
  } catch (e) {
    toast.error(`保存失败：${e.message}`)
  } finally {
    saving.value = ''
  }
}

function saveLlm() {
  const fd = platformForm({
    llm_provider: llm.llm_provider,
    llm_model: llm.llm_model,
    llm_api_url: llm.llm_api_url,
    llm_timeout: llm.llm_timeout,
  })
  if (llm.llm_api_key) fd.append('llm_api_key', llm.llm_api_key)
  save('llm', fd, '大模型配置保存成功').then(() => {
    llm.llm_api_key = ''
  })
}

function saveWebhook() {
  const fd = platformForm({
    webhook_type: webhook.webhook_type,
    webhook_url: webhook.webhook_url,
    webhook_keywords: webhook.webhook_keywords,
    webhook_max_retries: webhook.webhook_max_retries,
    webhook_retry_interval: webhook.webhook_retry_interval,
  })
  if (webhook.webhook_secret) fd.append('webhook_secret', webhook.webhook_secret)
  save('webhook', fd, 'WebHook 配置保存成功').then(() => {
    webhook.webhook_secret = ''
  })
}

function saveRegistration() {
  const fd = platformForm({
    allow_public_registration: registration.allow_public_registration ? '1' : '0',
    require_email_verification: registration.require_email_verification ? '1' : '0',
  })
  save('registration', fd)
}

function saveSmtp() {
  const fd = platformForm({
    smtp_host: smtp.smtp_host,
    smtp_port: smtp.smtp_port,
    smtp_user: smtp.smtp_user,
    smtp_from: smtp.smtp_from,
    smtp_use_ssl: smtp.smtp_use_ssl,
  })
  if (smtp.smtp_password) fd.append('smtp_password', smtp.smtp_password)
  save('smtp', fd, 'SMTP 配置保存成功').then(() => {
    smtp.smtp_password = ''
  })
}

function saveAppUpdate() {
  const fd = platformForm({
    app_latest_version: appUpdate.app_latest_version,
    app_min_support_version: appUpdate.app_min_support_version,
    app_update_title: appUpdate.app_update_title,
    app_update_content: appUpdate.app_update_content,
    app_update_url: appUpdate.app_update_url,
    app_force_update: appUpdate.app_force_update ? '1' : '0',
  })
  save('appUpdate', fd, 'App 更新策略保存成功')
}

async function testWebhook() {
  testing.value = 'webhook'
  try {
    const data = await api.testWebhook()
    if (data.success) toast.success('测试推送成功！请检查机器人是否收到消息')
    else toast.error(`测试失败：${data.error || '未知错误'}`)
  } catch (e) {
    toast.error(`测试失败：${e.message}`)
  } finally {
    testing.value = ''
  }
}

async function testSmtp() {
  testing.value = 'smtp'
  try {
    const data = await api.testSmtp()
    if (data.success) toast.success('测试邮件已发送，请查收')
    else toast.error(`发送失败：${data.error || '未知错误'}`)
  } catch (e) {
    toast.error(`发送失败：${e.message}`)
  } finally {
    testing.value = ''
  }
}
</script>

<template>
  <AppNavbar />

  <div class="container">
    <!-- 大模型 API -->
    <div class="card">
      <div class="card-title"><span class="icon">🤖</span> 大模型 API 配置</div>
      <p class="card-desc">
        配置大模型 API 用于 AI 解析自然语言提醒和时间线记录。支持豆包、通义千问等 OpenAI 兼容格式。
      </p>

      <div class="form-row">
        <div class="form-group">
          <label>大模型提供商</label>
          <select v-model="llm.llm_provider" class="form-control">
            <option v-for="opt in LLM_PROVIDERS" :key="opt.value" :value="opt.value">
              {{ opt.label }}
            </option>
          </select>
        </div>
        <div class="form-group">
          <label>模型名称</label>
          <input v-model="llm.llm_model" type="text" class="form-control" placeholder="如：doubao-pro-32k" />
        </div>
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
        <label>API 地址</label>
        <input
          v-model="llm.llm_api_url"
          type="text"
          class="form-control"
          placeholder="如：https://ark.cn-beijing.volces.com/api/v3/chat/completions"
        />
      </div>

      <div class="form-group">
        <label>请求超时时间（秒）</label>
        <input v-model.number="llm.llm_timeout" type="number" class="form-control" min="5" max="120" />
      </div>

      <div class="btn-row">
        <button type="button" class="btn btn-primary" :disabled="saving === 'llm'" @click="saveLlm">
          {{ saving === 'llm' ? '保存中...' : '保存大模型配置' }}
        </button>
      </div>
    </div>

    <!-- WebHook -->
    <div class="card">
      <div class="card-title"><span class="icon">🔔</span> WebHook 推送配置</div>
      <p class="card-desc">
        配置 WebHook 地址用于推送提醒消息。支持钉钉机器人、飞书机器人、自定义 WebHook。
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
          <label>最大重试次数</label>
          <input
            v-model.number="webhook.webhook_max_retries"
            type="number"
            class="form-control"
            min="0"
            max="10"
          />
        </div>
      </div>

      <div class="form-group">
        <label>WebHook 地址</label>
        <input v-model="webhook.webhook_url" type="text" class="form-control" placeholder="请输入 WebHook URL" />
      </div>

      <div class="form-row">
        <div class="form-group">
          <label>签名校验密钥（选填）</label>
          <input
            v-model="webhook.webhook_secret"
            type="password"
            class="form-control"
            :placeholder="hasWebhookSecret ? '已配置，留空不修改' : '钉钉/飞书机器人的签名密钥'"
          />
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
        <label>重试间隔（秒）</label>
        <input
          v-model.number="webhook.webhook_retry_interval"
          type="number"
          class="form-control"
          min="10"
          max="3600"
        />
      </div>

      <div class="btn-row">
        <button
          type="button"
          class="btn btn-secondary"
          :disabled="testing === 'webhook'"
          @click="testWebhook"
        >
          {{ testing === 'webhook' ? '测试中...' : '测试推送' }}
        </button>
        <button
          type="button"
          class="btn btn-primary"
          :disabled="saving === 'webhook'"
          @click="saveWebhook"
        >
          {{ saving === 'webhook' ? '保存中...' : '保存 WebHook 配置' }}
        </button>
      </div>
    </div>

    <!-- 注册与用户 -->
    <div class="card">
      <div class="card-title"><span class="icon">👥</span> 注册与用户</div>
      <p class="card-desc">
        控制是否允许访客自行注册账号，以及注册后是否必须验证邮箱才能登录。
      </p>

      <div class="form-group">
        <label class="checkbox-label">
          <input v-model="registration.allow_public_registration" type="checkbox" />
          允许公开注册
        </label>
      </div>

      <div class="form-group">
        <label class="checkbox-label">
          <input v-model="registration.require_email_verification" type="checkbox" />
          注册后必须验证邮箱才能登录
        </label>
      </div>

      <div class="btn-row">
        <button
          type="button"
          class="btn btn-primary"
          :disabled="saving === 'registration'"
          @click="saveRegistration"
        >
          {{ saving === 'registration' ? '保存中...' : '保存' }}
        </button>
      </div>
    </div>

    <!-- SMTP -->
    <div class="card">
      <div class="card-title"><span class="icon">✉️</span> SMTP 邮件配置</div>
      <p class="card-desc">
        配置 SMTP 服务器用于发送邮箱验证邮件。未配置时邮件将以开发模式输出到日志，不会真实发送。
      </p>

      <div class="form-row">
        <div class="form-group">
          <label>SMTP 服务器</label>
          <input v-model="smtp.smtp_host" type="text" class="form-control" placeholder="如：smtp.163.com" />
        </div>
        <div class="form-group">
          <label>端口</label>
          <input v-model.number="smtp.smtp_port" type="number" class="form-control" placeholder="465" />
        </div>
      </div>

      <div class="form-row">
        <div class="form-group">
          <label>发件邮箱</label>
          <input v-model="smtp.smtp_user" type="email" class="form-control" placeholder="your@163.com" />
        </div>
        <div class="form-group">
          <label>授权码 / 密码</label>
          <input
            v-model="smtp.smtp_password"
            type="password"
            class="form-control"
            :placeholder="hasSmtpPassword ? '已配置，留空不修改' : '请输入授权码'"
          />
        </div>
      </div>

      <div class="form-row">
        <div class="form-group">
          <label>发件人显示</label>
          <input v-model="smtp.smtp_from" type="text" class="form-control" placeholder="AI 提醒系统" />
        </div>
        <div class="form-group">
          <label>加密方式</label>
          <select v-model="smtp.smtp_use_ssl" class="form-control">
            <option value="1">SSL (465)</option>
            <option value="0">STARTTLS (587)</option>
          </select>
        </div>
      </div>

      <div class="btn-row">
        <button type="button" class="btn btn-secondary" :disabled="testing === 'smtp'" @click="testSmtp">
          {{ testing === 'smtp' ? '发送中...' : '发送测试邮件' }}
        </button>
        <button type="button" class="btn btn-primary" :disabled="saving === 'smtp'" @click="saveSmtp">
          {{ saving === 'smtp' ? '保存中...' : '保存 SMTP 配置' }}
        </button>
      </div>
    </div>

    <!-- App 更新策略 -->
    <div class="card">
      <div class="card-title"><span class="icon">⬆️</span> App 更新策略</div>
      <p class="card-desc">
        控制安卓客户端的更新提醒与强制更新。全部留空即「不做任何强制」，只有显式填写「最低支持版本」
        并勾选强制开关后才会强制更新。客户端冷启动读取，接口不可用时静默跳过。
      </p>

      <div class="form-row">
        <div class="form-group">
          <label>最新版本号</label>
          <input
            v-model="appUpdate.app_latest_version"
            type="text"
            class="form-control"
            placeholder="留空则客户端读 GitHub Release"
          />
        </div>
        <div class="form-group">
          <label>最低支持版本</label>
          <input
            v-model="appUpdate.app_min_support_version"
            type="text"
            class="form-control"
            placeholder="留空=不强制，如 1.0.5"
          />
        </div>
      </div>

      <div class="form-group">
        <label>更新标题</label>
        <input
          v-model="appUpdate.app_update_title"
          type="text"
          class="form-control"
          placeholder="留空则用 GitHub Release 名称"
        />
      </div>

      <div class="form-group">
        <label>更新说明</label>
        <textarea
          v-model="appUpdate.app_update_content"
          class="form-control"
          rows="3"
          placeholder="留空则用 GitHub Release 正文"
        ></textarea>
      </div>

      <div class="form-group">
        <label>APK 下载地址</label>
        <input
          v-model="appUpdate.app_update_url"
          type="text"
          class="form-control"
          placeholder="留空则用 GitHub Release 的 APK 资产"
        />
      </div>

      <div class="form-group">
        <label class="checkbox-label">
          <input v-model="appUpdate.app_force_update" type="checkbox" />
          启用强制更新（低于「最低支持版本」的客户端必须更新后才能继续使用）
        </label>
      </div>

      <div class="btn-row">
        <button
          type="button"
          class="btn btn-primary"
          :disabled="saving === 'appUpdate'"
          @click="saveAppUpdate"
        >
          {{ saving === 'appUpdate' ? '保存中...' : '保存' }}
        </button>
      </div>
    </div>

    <!-- 配置说明 -->
    <div class="card">
      <div class="card-title"><span class="icon">ℹ️</span> 配置说明</div>
      <div style="font-size: 13px; color: #666; line-height: 1.8;">
        <p><strong>豆包 API 获取方式：</strong></p>
        <ol style="padding-left: 20px; margin-bottom: 12px;">
          <li>
            登录火山引擎方舟平台：
            <a href="https://console.volcengine.com/ark" target="_blank" rel="noreferrer">
              https://console.volcengine.com/ark
            </a>
          </li>
          <li>创建推理接入点，获取 API Key 和接入点 ID</li>
          <li>API 地址格式：<code>https://ark.cn-beijing.volces.com/api/v3/chat/completions</code></li>
          <li>模型名称填写接入点 ID，如：<code>doubao-pro-32k</code></li>
        </ol>
        <p><strong>钉钉机器人配置：</strong></p>
        <ol style="padding-left: 20px;">
          <li>钉钉群设置 → 智能群助手 → 添加机器人 → 自定义机器人</li>
          <li>安全设置建议选择"加签"或"自定义关键词"（关键词包含"提醒"即可）</li>
          <li>复制 WebHook 地址填入上方</li>
        </ol>
      </div>
    </div>
  </div>
</template>
