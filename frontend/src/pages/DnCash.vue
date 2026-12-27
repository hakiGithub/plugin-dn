<template>
  <div class="dn-page">
    <DnPageHeader
      title="点券管理"
      description="查询与设置账号点券余额（P_GetCashBalance / P_ModCashBalance）；设置的是绝对值，将覆盖当前余额"
    />

    <el-alert
      v-if="!instanceId"
      type="warning"
      :closable="false"
      show-icon
      title="未选择实例（开发模式可用 ?instanceId=1 指定）"
      class="notice"
    />

    <!-- 操作对象 -->
    <el-card shadow="never" class="block-card">
      <template #header>
        <div class="card-head">
          <div>
            <span class="section-kicker">ACCOUNT</span>
            <h3>账号</h3>
          </div>
          <div class="head-actions">
            <span class="muted small-text">先填写账号名，再查询余额或设置点券</span>
          </div>
        </div>
      </template>
      <div class="toolbar account-toolbar">
        <el-input
          v-model="accountName"
          size="small"
          placeholder="账号名（6~18 位字母、数字或下划线）"
          clearable
          maxlength="18"
          style="width: 300px"
          @keyup.enter="queryBalance"
        />
        <el-button size="small" type="primary" :loading="loadingBalance" :disabled="!instanceId" @click="queryBalance">
          查询余额
        </el-button>
        <span class="muted small-text">查询：GET /cash/{accountName}；点券余额只能通过存储过程读取（Accounts 表没有 cash 列）。</span>
      </div>
    </el-card>

    <div class="cash-grid">
      <!-- 当前余额 -->
      <el-card shadow="never" class="block-card cash-card">
        <template #header>
          <div class="card-head">
            <div>
              <span class="section-kicker">CASH BALANCE</span>
              <h3>当前余额</h3>
            </div>
            <div class="head-actions">
              <el-tag v-if="balance !== null" type="success" size="small">已读取</el-tag>
              <el-tag v-else type="info" size="small">未查询</el-tag>
            </div>
          </div>
        </template>
        <div class="balance-panel">
          <div class="balance-label">当前余额</div>
          <div class="balance-value" :class="{ empty: balance === null }">{{ balanceDisplay }}</div>
          <div class="balance-account">
            账号：<span class="mono">{{ balanceAccount || '—' }}</span>
          </div>
        </div>
        <p class="page-hint balance-hint">
          读取过程：<code>P_GetCashBalance</code>（OUTPUT 参数）。账号不存在时返回业务错误 <code>10606</code>，
          <strong>不会</strong>把「查无此人」误显示为 0 余额；查询失败时请以错误提示为准。
        </p>
      </el-card>

      <!-- 设置点券 -->
      <el-card shadow="never" class="block-card cash-card">
        <template #header>
          <div class="card-head">
            <div>
              <span class="section-kicker">CASH UPDATE</span>
              <h3>设置点券</h3>
            </div>
            <div class="head-actions">
              <el-tag type="warning" size="small">绝对值 · 二次确认</el-tag>
            </div>
          </div>
        </template>
        <div class="set-row">
          <span class="set-label">目标余额</span>
          <el-input-number
            v-model="targetBalance"
            :min="0"
            :max="2147483647"
            :precision="0"
            :step="100"
            :controls="false"
            placeholder="非负整数（绝对值）"
            class="set-input"
          />
          <el-button type="primary" :loading="saving" :disabled="!instanceId" @click="submitSet">设置点券</el-button>
        </div>
        <p class="page-hint set-hint">
          写入过程：<code>P_ModCashBalance</code>，参数为<strong>目标余额绝对值</strong>而非增量，将直接覆盖当前余额。
          请先确认账号与当前余额；账号不存在返回 <code>10602 / 10606</code>，余额为负数会被拒绝（<code>10001</code>）。
        </p>
        <p class="page-hint set-hint">
          当前操作账号：<span class="mono">{{ accountName.trim() || '（请在上方填写账号名）' }}</span>
        </p>
      </el-card>
    </div>

    <el-alert
      v-if="lastSet"
      type="success"
      :closable="false"
      show-icon
      :title="`点券设置成功：${lastSet.message}`"
      :description="`账号 ${lastSet.accountName} 的余额已更新为 ${lastSet.balance}`"
      class="notice result-alert"
    />
    <el-alert
      v-if="lastError"
      type="error"
      :closable="false"
      show-icon
      :title="`操作失败：${lastError}`"
      class="notice result-alert"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import DnPageHeader from '@/components/DnPageHeader.vue'
import { formatDnError, getCash, setCash } from '@/api/dn'
import type { DnSetCashResult } from '@/api/dn'
import { useInstanceId } from '@/composables/useInstance'

const ACCOUNT_NAME_RE = /^[A-Za-z0-9_]{6,18}$/

const instanceId = useInstanceId()

const accountName = ref('')
const balance = ref<number | null>(null)
const balanceAccount = ref('')
const targetBalance = ref<number | null | undefined>(undefined)
const loadingBalance = ref(false)
const saving = ref(false)
const lastError = ref('')
const lastSet = ref<DnSetCashResult | null>(null)

const balanceDisplay = computed<string>(() =>
  balance.value === null ? '—' : balance.value.toLocaleString('zh-CN')
)

function validateAccountInput(): string | null {
  const name = accountName.value.trim()
  if (!name) {
    ElMessage.warning('请输入账号名')
    return null
  }
  if (!ACCOUNT_NAME_RE.test(name)) {
    ElMessage.warning('账号名须为 6~18 位字母、数字或下划线')
    return null
  }
  return name
}

async function queryBalance(): Promise<void> {
  const id = instanceId.value
  if (!id) return
  const name = validateAccountInput()
  if (!name) return
  loadingBalance.value = true
  lastError.value = ''
  try {
    const res = await getCash(id, name)
    balance.value = res.balance
    balanceAccount.value = res.accountName || name
    targetBalance.value = res.balance
  } catch (e) {
    balance.value = null
    balanceAccount.value = ''
    lastError.value = formatDnError(e)
    ElMessage.error(`查询余额失败：${lastError.value}`)
  } finally {
    loadingBalance.value = false
  }
}

async function submitSet(): Promise<void> {
  const id = instanceId.value
  if (!id) return
  const name = validateAccountInput()
  if (!name) return
  const raw = targetBalance.value
  if (raw === undefined || raw === null) {
    ElMessage.warning('请输入要设置的点券余额')
    return
  }
  if (!Number.isFinite(raw) || raw < 0) {
    ElMessage.warning('点券余额须为非负整数')
    return
  }
  if (!Number.isInteger(raw)) {
    ElMessage.warning('点券余额须为整数')
    return
  }

  let confirmed = false
  try {
    await ElMessageBox.confirm(
      `确认将账号「${name}」的点券余额设置为 ${raw}？设置的是绝对值（不是增量），将直接覆盖当前余额；建议先查询确认当前余额。`,
      '确认设置点券',
      { confirmButtonText: '确认设置', cancelButtonText: '取消', type: 'warning' }
    )
    confirmed = true
  } catch {
    confirmed = false
  }
  if (!confirmed) return

  saving.value = true
  lastError.value = ''
  try {
    const res = await setCash(id, name, raw)
    lastSet.value = res
    balance.value = res.balance
    balanceAccount.value = res.accountName || name
    targetBalance.value = res.balance
    ElMessage.success(res.message || `点券已更新为 ${res.balance}`)
  } catch (e) {
    lastError.value = formatDnError(e)
    ElMessage.error(`设置点券失败：${lastError.value}`)
  } finally {
    saving.value = false
  }
}

watch(
  instanceId,
  (id) => {
    if (!id) {
      balance.value = null
      balanceAccount.value = ''
      targetBalance.value = undefined
      lastError.value = ''
      lastSet.value = null
    }
  },
  { immediate: true }
)
</script>

<style scoped>
.account-toolbar {
  margin-bottom: 0;
}

.cash-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(320px, 1fr));
  gap: 14px;
  margin-bottom: 0;
}

.cash-card {
  margin-bottom: 14px;
}

.balance-panel {
  padding: 14px 16px;
  margin-bottom: 12px;
  border: 1px solid var(--platform-line);
  border-radius: 6px;
  background: var(--platform-surface-2);
}

.balance-label {
  color: var(--platform-text-secondary);
  font-size: 12px;
}

.balance-value {
  margin: 6px 0;
  color: var(--platform-cyan);
  font-family: var(--el-font-family-mono);
  font-size: 34px;
  font-weight: 600;
  line-height: 1.25;
  word-break: break-all;
}

.balance-value.empty {
  color: var(--platform-text-muted);
}

.balance-account {
  color: var(--platform-text-secondary);
  font-size: 12px;
}

.balance-hint,
.set-hint {
  margin-bottom: 8px;
}

.set-row {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 12px;
}

.set-label {
  color: var(--platform-text-regular);
  font-size: 13px;
}

.set-input {
  width: 220px;
}

.small-text {
  font-size: 12px;
}

.result-alert {
  margin-bottom: 12px;
}
</style>
