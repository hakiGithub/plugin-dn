<template>
  <div class="dn-page">
    <DnPageHeader
      title="邮件发放"
      description="向一个或多个角色发送系统邮件：金币 + 最多 5 组物品附件（存储过程 P_SendDOLISMail）"
    >
      <template #actions>
        <el-button size="small" :disabled="sending" @click="resetForm">重置表单</el-button>
      </template>
    </DnPageHeader>

    <el-alert
      v-if="!instanceId"
      type="warning"
      :closable="false"
      show-icon
      title="未选择实例（开发模式可用 ?instanceId=1 指定）"
      class="notice"
    />

    <el-card shadow="never" class="block-card">
      <template #header>
        <div class="card-head">
          <div>
            <span class="section-kicker">SEND MAIL</span>
            <h3>发送邮件</h3>
          </div>
          <div class="head-actions">
            <el-tag type="warning" size="small">高危写操作 · 二次确认</el-tag>
          </div>
        </div>
      </template>

      <el-form label-position="top" @submit.prevent>
        <el-form-item label="接收角色 ID" required>
          <el-input
            v-model="form.characterIdsText"
            type="textarea"
            :rows="2"
            placeholder="例如：1,2 或 [1,2]（支持逗号、空格、换行分隔）"
            class="mono-input"
          />
          <div class="form-hint">
            填写目标角色的 <code>CharacterID</code>；至少 1 个、最多 500 个（后端自动去重）。前端解析后以数字数组提交，
            同时兼容 <code>"1,2"</code> 与 <code>[1,2]</code> 两种入参形式。角色不存在或已删除返回业务码 <code>10401</code>。
          </div>
        </el-form-item>

        <el-row :gutter="16">
          <el-col :xs="24" :sm="12" :lg="8">
            <el-form-item label="金币">
              <el-input-number
                v-model="form.coin"
                :min="0"
                :max="2147483647"
                :precision="0"
                :step="100"
                :controls="false"
                placeholder="金币数量（非负整数）"
                style="width: 100%"
              />
              <div class="form-hint">随邮件附带的金币数量；与物品附件不能同时为空。</div>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12" :lg="8">
            <el-form-item label="发件人名称（可选）">
              <el-input v-model="form.senderName" maxlength="50" show-word-limit placeholder="默认「GM」，最长 50 字" />
            </el-form-item>
          </el-col>
        </el-row>

        <el-form-item label="邮件标题（可选）">
          <el-input v-model="form.subject" maxlength="50" show-word-limit placeholder="默认「GM 邮件」，最长 50 字" />
        </el-form-item>

        <el-form-item label="邮件正文（可选）">
          <el-input
            v-model="form.content"
            type="textarea"
            :rows="3"
            maxlength="300"
            show-word-limit
            placeholder="默认「请查收」，最长 300 字"
          />
        </el-form-item>

        <el-divider content-position="left">物品附件（最多 5 组）</el-divider>

        <div class="items-head">
          <span class="muted items-tip">
            每组填写物品 ID（itemId）与数量（count）。数量填 <code>0</code> 的组会被跳过、不会传给存储过程（过程对 0 数量返回 103407）；
            有效组最多 5 组，单组数量上限 32767。
          </span>
          <el-button size="small" :disabled="items.length >= 5 || sending" @click="addItem">
            添加物品（{{ items.length }}/5）
          </el-button>
        </div>

        <div v-if="items.length === 0" class="empty-tip">尚未添加物品附件（可只发金币；也可添加最多 5 组物品）</div>

        <div v-for="(row, idx) in items" :key="idx" class="item-row">
          <span class="item-index">第 {{ idx + 1 }} 组</span>
          <el-input-number
            v-model="row.itemId"
            :min="1"
            :max="2147483647"
            :precision="0"
            :controls="false"
            placeholder="物品 ID（itemId）"
            class="item-id"
          />
          <el-input-number
            v-model="row.count"
            :min="0"
            :max="32767"
            :precision="0"
            :controls="false"
            placeholder="数量（count，0=跳过）"
            class="item-count"
          />
          <el-button size="small" link type="danger" :disabled="sending" @click="removeItem(idx)">移除</el-button>
        </div>

        <div class="submit-bar">
          <el-button type="primary" :loading="sending" :disabled="!instanceId" @click="submit">发送邮件</el-button>
          <el-button :disabled="sending" @click="resetForm">重置</el-button>
          <span class="muted submit-tip">发送前会弹出二次确认，确认后才会调用接口。</span>
        </div>
      </el-form>

      <el-alert
        v-if="submitError"
        type="error"
        :closable="false"
        show-icon
        :title="`发送失败：${submitError}`"
        class="result-alert"
      />
    </el-card>

    <!-- 发送结果 -->
    <el-card v-if="result" shadow="never" class="block-card">
      <template #header>
        <div class="card-head">
          <div>
            <span class="section-kicker">RESULT</span>
            <h3>发送结果</h3>
          </div>
          <el-tag type="success" size="small">returnCode = {{ result.returnCode }}</el-tag>
        </div>
      </template>
      <el-descriptions :column="2" border size="small">
        <el-descriptions-item label="返回消息">{{ result.message }}</el-descriptions-item>
        <el-descriptions-item label="返回码">{{ result.returnCode }}</el-descriptions-item>
        <el-descriptions-item label="实际接收角色 ID">{{ result.characterIds.length ? result.characterIds.join(', ') : '—' }}</el-descriptions-item>
        <el-descriptions-item label="有效物品组数">{{ result.itemGroupCount }}</el-descriptions-item>
        <el-descriptions-item label="金币">{{ result.coin }}</el-descriptions-item>
      </el-descriptions>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import DnPageHeader from '@/components/DnPageHeader.vue'
import { formatDnError, sendMail } from '@/api/dn'
import type { DnMailItem, DnMailResult } from '@/api/dn'
import { useInstanceId } from '@/composables/useInstance'

interface MailItemRow {
  itemId?: number | null
  count?: number | null
}

const MAX_ITEMS = 5
const MAX_ITEM_COUNT = 32767
const MAX_RECEIVERS = 500

const instanceId = useInstanceId()

const form = reactive<{
  characterIdsText: string
  coin: number | null | undefined
  subject: string
  content: string
  senderName: string
}>({
  characterIdsText: '',
  coin: 0,
  subject: '',
  content: '',
  senderName: ''
})

const items = ref<MailItemRow[]>([{ itemId: undefined, count: undefined }])
const sending = ref(false)
const submitError = ref('')
const result = ref<DnMailResult | null>(null)

/** 解析接收角色 ID：兼容 "1,2"、"[1,2]"、换行/中文逗号；非法返回 null */
function parseCharacterIds(text: string): number[] | null {
  const cleaned = text.replace(/[[\]【】]/g, ' ').trim()
  if (!cleaned) return []
  const parts = cleaned.split(/[\s,，、;；]+/).filter(Boolean)
  const ids: number[] = []
  for (const part of parts) {
    if (!/^\d+$/.test(part)) return null
    const n = Number(part)
    if (!Number.isSafeInteger(n) || n <= 0) return null
    ids.push(n)
  }
  return ids
}

function addItem(): void {
  if (items.value.length >= MAX_ITEMS) {
    ElMessage.warning(`最多只能添加 ${MAX_ITEMS} 组物品附件`)
    return
  }
  items.value.push({ itemId: undefined, count: undefined })
}

function removeItem(index: number): void {
  items.value.splice(index, 1)
}

function resetForm(): void {
  form.characterIdsText = ''
  form.coin = 0
  form.subject = ''
  form.content = ''
  form.senderName = ''
  items.value = [{ itemId: undefined, count: undefined }]
  submitError.value = ''
  result.value = null
}

/** 校验并构造有效物品组（count=0 或整行为空 → 跳过） */
function collectItems(): DnMailItem[] | null {
  const payloadItems: DnMailItem[] = []
  for (let i = 0; i < items.value.length; i++) {
    const row = items.value[i]
    const hasItem = row.itemId !== undefined && row.itemId !== null
    const hasCount = row.count !== undefined && row.count !== null
    if (!hasItem && !hasCount) continue
    if (hasItem && !hasCount) {
      ElMessage.warning(`第 ${i + 1} 组物品缺少数量（count）；数量填 0 表示跳过该组`)
      return null
    }
    const count = Number(row.count)
    if (!Number.isFinite(count) || count < 0) {
      ElMessage.warning(`第 ${i + 1} 组物品数量不能为负数`)
      return null
    }
    if (Math.trunc(count) !== count) {
      ElMessage.warning(`第 ${i + 1} 组物品数量须为整数`)
      return null
    }
    if (count === 0) continue // 后端语义：count=0 的组跳过，不传给过程（传 0 会 103407）
    if (count > MAX_ITEM_COUNT) {
      ElMessage.warning(`第 ${i + 1} 组物品数量不能超过 ${MAX_ITEM_COUNT}`)
      return null
    }
    const itemId = hasItem ? Number(row.itemId) : 0
    if (!hasItem || !Number.isFinite(itemId) || itemId <= 0 || Math.trunc(itemId) !== itemId) {
      ElMessage.warning(`第 ${i + 1} 组物品缺少有效的物品 ID`)
      return null
    }
    if (itemId > 2147483647) {
      ElMessage.warning(`第 ${i + 1} 组物品 ID 超出范围`)
      return null
    }
    payloadItems.push({ itemId, count })
  }
  if (payloadItems.length > MAX_ITEMS) {
    ElMessage.warning(`最多只能添加 ${MAX_ITEMS} 组物品附件`)
    return null
  }
  return payloadItems
}

async function submit(): Promise<void> {
  const id = instanceId.value
  if (!id) return
  submitError.value = ''
  result.value = null

  const ids = parseCharacterIds(form.characterIdsText)
  if (ids === null) {
    ElMessage.warning('接收角色 ID 格式非法：请输入正整数，多个用逗号分隔，例如 1,2 或 [1,2]')
    return
  }
  if (ids.length === 0) {
    ElMessage.warning('请至少填写一个接收角色 ID')
    return
  }
  if (ids.length > MAX_RECEIVERS) {
    ElMessage.warning(`一次最多发送 ${MAX_RECEIVERS} 个角色`)
    return
  }

  let coin = 0
  if (form.coin !== undefined && form.coin !== null) {
    if (!Number.isFinite(form.coin) || form.coin < 0) {
      ElMessage.warning('金币数量须为非负整数')
      return
    }
    if (Math.trunc(form.coin) !== form.coin) {
      ElMessage.warning('金币数量须为整数')
      return
    }
    coin = form.coin
  }

  const payloadItems = collectItems()
  if (payloadItems === null) return
  if (coin === 0 && payloadItems.length === 0) {
    ElMessage.warning('金币与物品不能同时为空，至少填写一项')
    return
  }

  const itemSummary = payloadItems.length
    ? payloadItems.map((it) => `物品 ${it.itemId} × ${it.count}`).join('；')
    : '无物品附件'
  let confirmed = false
  try {
    await ElMessageBox.confirm(
      `确认发送邮件？接收角色：${ids.join(', ')}；金币：${coin}；${itemSummary}。`,
      '确认发送邮件',
      { confirmButtonText: '确认发送', cancelButtonText: '取消', type: 'warning' }
    )
    confirmed = true
  } catch {
    confirmed = false
  }
  if (!confirmed) return

  sending.value = true
  try {
    const payload = {
      characterIds: ids,
      coin,
      items: payloadItems,
      subject: form.subject.trim() || undefined,
      content: form.content.trim() || undefined,
      senderName: form.senderName.trim() || undefined
    }
    const res = await sendMail(id, payload)
    result.value = res
    ElMessage.success(res.message || '邮件已发送')
  } catch (e) {
    submitError.value = formatDnError(e)
    ElMessage.error(`发送失败：${submitError.value}`)
  } finally {
    sending.value = false
  }
}
</script>

<style scoped>
.mono-input :deep(.el-textarea__inner) {
  font-family: var(--el-font-family-mono);
}

.form-hint code,
.items-tip code {
  font-family: var(--el-font-family-mono);
  color: var(--platform-text-regular);
}

.items-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 10px;
}

.items-tip {
  flex: 1;
  min-width: 240px;
  font-size: 12px;
  line-height: 1.7;
}

.item-row {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  padding: 8px 10px;
  margin-bottom: 8px;
  border: 1px solid var(--platform-line);
  border-radius: 5px;
  background: var(--platform-surface-2);
}

.item-index {
  width: 58px;
  flex-shrink: 0;
  color: var(--platform-text-secondary);
  font-size: 12px;
}

.item-id {
  width: 220px;
}

.item-count {
  width: 200px;
}

.submit-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-top: 16px;
}

.submit-tip {
  font-size: 12px;
}

.result-alert {
  margin-top: 14px;
}
</style>
