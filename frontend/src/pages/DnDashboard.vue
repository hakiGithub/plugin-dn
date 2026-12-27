<template>
  <div class="dn-page">
    <DnPageHeader title="概览" description="龙之谷数据库连接状态、账号/角色规模与存储过程能力可用性">
      <template #actions>
        <el-button size="small" :loading="loading" :disabled="!instanceId" @click="loadDashboard">刷新</el-button>
        <el-button size="small" type="primary" :loading="testing" :disabled="!instanceId" @click="testConnection">
          测试连接
        </el-button>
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

    <el-alert
      v-if="loadError"
      type="error"
      :closable="false"
      show-icon
      :title="`加载仪表盘失败：${loadError}`"
      class="notice"
    />

    <el-alert
      v-if="notConfigured"
      type="info"
      :closable="false"
      show-icon
      title="尚未配置数据库连接档案"
      class="notice"
    >
      <template #default>
        当前实例还没有保存连接档案，请先到
        <router-link class="link" to="/accounts">账号管理</router-link>
        填写数据库地址、端口、账号与密码并保存。
      </template>
    </el-alert>
    <el-alert
      v-else-if="dashboard && !dashboard.connected && !loadError"
      type="warning"
      :closable="false"
      show-icon
      title="数据库连接失败"
      class="notice"
    >
      <template #default>
        无法连接游戏数据库，请检查
        <router-link class="link" to="/accounts">账号管理</router-link>
        中的连接档案配置以及 SQL Server 是否可达。
      </template>
    </el-alert>
    <el-alert
      v-if="testResult"
      :type="testResult.connected ? 'success' : 'warning'"
      :closable="false"
      show-icon
      :title="`测试连接：${testResult.connected ? '连接成功' : '连接失败'}`"
      :description="testResult.message"
      class="notice"
    />

    <!-- 关键指标 -->
    <div class="stat-grid">
      <el-card shadow="never" class="stat-card">
        <div class="stat-label">连接状态</div>
        <div class="stat-value">
          <span class="status-dot" :class="dashboard?.connected ? 'running' : 'error'"></span>
          {{ dashboard ? (dashboard.connected ? '已连接' : '未连接') : '—' }}
        </div>
        <div class="stat-sub one-line" :title="dashboard?.dbVersion || ''">
          {{ dashboard?.dbVersion ? dashboard.dbVersion : '数据库版本：—' }}
        </div>
      </el-card>

      <el-card shadow="never" class="stat-card">
        <div class="stat-label">账号数</div>
        <div class="stat-value">{{ formatCount(dashboard?.accountCount) }}</div>
        <div class="stat-sub">DNMembership.dbo.Accounts</div>
      </el-card>

      <el-card shadow="never" class="stat-card">
        <div class="stat-label">角色数</div>
        <div class="stat-value">{{ formatCount(dashboard?.characterCount) }}</div>
        <div class="stat-sub">DNWorld.dbo.Characters（未删除）</div>
      </el-card>

      <el-card shadow="never" class="stat-card">
        <div class="stat-label">在线角色</div>
        <div class="stat-value">
          <el-tag type="warning" size="small" effect="dark">待实测</el-tag>
        </div>
        <div class="stat-sub">在线列表通道待实测确认（调研 R1）</div>
      </el-card>
    </div>

    <!-- 能力可用性 -->
    <el-card shadow="never" class="block-card">
      <template #header>
        <div class="card-head">
          <div>
            <span class="section-kicker">CAPABILITIES</span>
            <h3>能力可用性</h3>
          </div>
          <div class="head-actions">
            <el-tag v-if="dashboard?.probeFailed" type="warning" size="small">探测失败 · 已乐观放行</el-tag>
            <el-tag v-else type="info" size="small">存储过程探测</el-tag>
          </div>
        </div>
      </template>

      <p class="page-hint">
        探测方式：只读查询各库 <code>sys.objects</code> 中白名单存储过程是否存在；探测失败时不隐藏功能（乐观放行），
        以真实调用的业务错误为准。在线列表 / 踢下线通道尚未实测确认（调研 R1），固定标记为「待实测」。
      </p>

      <el-table :data="capabilityRows" size="small" v-loading="loading" row-key="proc">
        <el-table-column prop="name" label="能力（存储过程）" min-width="250">
          <template #default="{ row }">
            <span class="mono">{{ row.name }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="proc" label="过程全名" min-width="340">
          <template #default="{ row }">
            <span class="mono muted">{{ row.proc }}</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="150">
          <template #default="{ row }">
            <el-tooltip v-if="row.pending" content="待实测确认（调研 R1）" placement="top">
              <el-tag type="warning" size="small">待实测</el-tag>
            </el-tooltip>
            <el-tag v-else :type="row.available ? 'success' : 'danger'" size="small">
              {{ row.available ? '可用' : '不可用' }}
            </el-tag>
          </template>
        </el-table-column>
      </el-table>

      <el-alert
        v-if="auxErrors.length"
        type="warning"
        :closable="false"
        show-icon
        title="部分指标查询异常（不影响其它卡片）"
        class="aux-alert"
      >
        <template #default>
          <div v-for="(item, i) in auxErrors" :key="i" class="aux-error">{{ item }}</div>
        </template>
      </el-alert>
    </el-card>

    <!-- 在线 / 踢人：显式占位，按钮禁用 -->
    <el-card shadow="never" class="block-card">
      <template #header>
        <div class="card-head">
          <div>
            <span class="section-kicker">ONLINE / KICK</span>
            <h3>在线列表与踢下线</h3>
          </div>
          <el-tag type="warning" size="small">待实测</el-tag>
        </div>
      </template>
      <p class="page-hint">
        在线列表（<code>GET /online</code>）与踢下线（<code>POST /kick</code>）当前恒返回业务码
        <code>50101</code>：过程签名未导出、库内也没有可靠的会话终止过程，需实机验证后再开放（调研 R1）。
        本版本不提供实际调用，相关按钮保持禁用。
      </p>
      <div class="disabled-actions">
        <el-tooltip content="待实测确认（调研 R1）" placement="top">
          <span><el-button size="small" disabled>刷新在线列表</el-button></span>
        </el-tooltip>
        <el-tooltip content="待实测确认（调研 R1）" placement="top">
          <span><el-button size="small" type="warning" disabled>踢下线</el-button></span>
        </el-tooltip>
        <span class="muted small-text">在线能力：{{ dashboard?.onlineSupported ? '已支持' : '未开放（onlineSupported=false）' }}</span>
      </div>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import DnPageHeader from '@/components/DnPageHeader.vue'
import { getDashboard, testProfile, formatDnError } from '@/api/dn'
import type { DnDashboard, DnTestResult } from '@/api/dn'
import { useInstanceId } from '@/composables/useInstance'

interface CapabilityRow {
  name: string
  proc: string
  available: boolean
  pending?: boolean
}

const instanceId = useInstanceId()

const loading = ref(false)
const testing = ref(false)
const loadError = ref('')
const dashboard = ref<DnDashboard | null>(null)
const testResult = ref<DnTestResult | null>(null)

const notConfigured = computed<boolean>(() => {
  const d = dashboard.value
  return Boolean(d && !d.connected && (d.message || '').includes('尚未配置'))
})

/** 真实探测结果 + 两项固定「待实测」的在线/踢人能力（调研 R1） */
const capabilityRows = computed<CapabilityRow[]>(() => {
  const rows: CapabilityRow[] = (dashboard.value?.capabilities ?? []).map((c) => ({
    name: c.name,
    proc: c.proc,
    available: c.available
  }))
  rows.push(
    { name: '在线列表（online）', proc: 'GET /instances/{instanceId}/online', available: false, pending: true },
    { name: '踢下线（kick）', proc: 'POST /instances/{instanceId}/kick', available: false, pending: true }
  )
  return rows
})

const auxErrors = computed<string[]>(() => {
  const d = dashboard.value
  if (!d) return []
  const list: string[] = []
  if (d.dbVersionError) list.push(`数据库版本：${d.dbVersionError}`)
  if (d.accountCountError) list.push(`账号数：${d.accountCountError}`)
  if (d.characterCountError) list.push(`角色数：${d.characterCountError}`)
  if (d.capabilitiesError) list.push(`能力探测：${d.capabilitiesError}`)
  if (d.message && !notConfigured.value) list.push(`提示：${d.message}`)
  return list
})

function formatCount(value: number | null | undefined): string {
  return value === null || value === undefined ? '—' : String(value)
}

async function loadDashboard(): Promise<void> {
  if (!instanceId.value) return
  loading.value = true
  loadError.value = ''
  try {
    dashboard.value = await getDashboard(instanceId.value)
  } catch (e) {
    loadError.value = formatDnError(e)
  } finally {
    loading.value = false
  }
}

async function testConnection(): Promise<void> {
  if (!instanceId.value) return
  testing.value = true
  try {
    const res = await testProfile(instanceId.value)
    testResult.value = res
    if (res.connected) {
      ElMessage.success(res.message || '连接成功')
    } else {
      ElMessage.warning(res.message || '连接失败')
    }
    await loadDashboard()
  } catch (e) {
    ElMessage.error(`测试连接失败：${formatDnError(e)}`)
  } finally {
    testing.value = false
  }
}

watch(
  instanceId,
  (id) => {
    testResult.value = null
    loadError.value = ''
    if (id) {
      void loadDashboard()
    } else {
      dashboard.value = null
    }
  },
  { immediate: true }
)
</script>

<style scoped>
.stat-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(210px, 1fr));
  gap: 12px;
  margin-bottom: 14px;
}

.stat-card {
  border-radius: 6px;
}

.stat-card :deep(.el-card__body) {
  padding: 14px 16px;
}

.stat-label {
  margin-bottom: 8px;
  color: var(--platform-text-secondary);
  font-size: 12px;
}

.stat-value {
  display: flex;
  align-items: center;
  gap: 6px;
  min-height: 30px;
  color: var(--platform-text-primary);
  font-size: 22px;
  font-weight: 600;
  line-height: 1.25;
}

.stat-sub {
  margin-top: 8px;
  color: var(--platform-text-secondary);
  font-size: 12px;
  line-height: 1.5;
}

.stat-sub.one-line {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.aux-alert {
  margin-top: 12px;
}

.aux-error {
  font-size: 12px;
  line-height: 1.6;
  word-break: break-all;
}

.small-text {
  font-size: 12px;
}

.link {
  color: var(--platform-cyan);
  text-decoration: underline;
  text-underline-offset: 2px;
}
</style>
