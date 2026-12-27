<template>
  <div class="dn-page">
    <DnPageHeader
      title="日志查询"
      description="按日查询 DNServerLog 通用日志日表（CommonLogs），支持日期、关键字与分页；仅支持 type=common"
    >
      <template #actions>
        <el-button size="small" :loading="loading" :disabled="!instanceId" @click="loadLogs">刷新</el-button>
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
            <span class="section-kicker">SERVER LOGS</span>
            <h3>通用日志查询</h3>
          </div>
          <div class="head-actions">
            <el-tag type="info" size="small">type = common</el-tag>
            <el-tag type="warning" size="small">仅支持通用日志</el-tag>
          </div>
        </div>
      </template>

      <div class="toolbar">
        <span class="field-label">日志日期</span>
        <el-input
          v-model="filter.date"
          size="small"
          placeholder="YYYYMMDD"
          maxlength="8"
          clearable
          style="width: 150px"
          @keyup.enter="search"
        >
          <template #prefix>
            <el-icon><Calendar /></el-icon>
          </template>
        </el-input>
        <el-button size="small" :disabled="loading" @click="useToday">今天</el-button>

        <span class="field-label">关键字</span>
        <el-input
          v-model="filter.keyword"
          size="small"
          placeholder="按 LogText 关键字模糊搜索"
          clearable
          style="width: 240px"
          @keyup.enter="search"
        >
          <template #prefix>
            <el-icon><Search /></el-icon>
          </template>
        </el-input>

        <el-button size="small" type="primary" :loading="loading" :disabled="!instanceId" @click="search">
          搜索
        </el-button>
        <el-button size="small" :disabled="loading" @click="reset">重置</el-button>

        <div class="toolbar-right">
          <span class="muted total-text">共 {{ total }} 条</span>
        </div>
      </div>

      <p class="page-hint">
        仅支持通用日志：<code>type=common</code>，查询 <code>DNServerLog.dbo.CommonLogs&lt;YYYYMMDD&gt;</code>；
        <code>ping</code> / <code>speedhack</code> 等其它日志类型当前未开放（后端会返回 <code>10001</code>）。
        日期格式 <code>YYYYMMDD</code>（如 <code>20261226</code>），留空按今天；关键字对 <code>LogText</code> 做参数化 LIKE 模糊匹配；
        对应日期的日志表不存在时返回空页。日志时间为数据库返回值，按浏览器本地时区展示。
      </p>

      <el-alert
        v-if="loadError"
        type="error"
        :closable="false"
        show-icon
        :title="`查询日志失败：${loadError}`"
        class="notice"
      />

      <el-table :data="records" size="small" v-loading="loading" empty-text="该日期暂无通用日志（日表未创建或无匹配记录）">
        <el-table-column label="日志时间" width="170">
          <template #default="{ row }">{{ formatLogDate(row.logDate) }}</template>
        </el-table-column>
        <el-table-column label="日志类型" width="95">
          <template #default="{ row }">{{ valueOrDash(row.logType) }}</template>
        </el-table-column>
        <el-table-column label="服务器类型" width="105">
          <template #default="{ row }">{{ valueOrDash(row.serverType) }}</template>
        </el-table-column>
        <el-table-column label="世界 ID" width="90">
          <template #default="{ row }">{{ valueOrDash(row.worldId) }}</template>
        </el-table-column>
        <el-table-column label="账号 ID" width="95">
          <template #default="{ row }">{{ valueOrDash(row.accountId) }}</template>
        </el-table-column>
        <el-table-column label="角色 ID" width="100">
          <template #default="{ row }">{{ valueOrDash(row.characterId) }}</template>
        </el-table-column>
        <el-table-column label="会话 ID" width="140" show-overflow-tooltip>
          <template #default="{ row }">
            <span class="mono">{{ valueOrDash(row.sessionId) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="日志内容" min-width="380" show-overflow-tooltip>
          <template #default="{ row }">
            <span class="log-text">{{ row.logText || '—' }}</span>
          </template>
        </el-table-column>
      </el-table>

      <el-pagination
        class="pager"
        layout="total, sizes, prev, pager, next, jumper"
        :total="total"
        :current-page="filter.page"
        :page-size="filter.size"
        :page-sizes="[10, 20, 50, 100]"
        :disabled="!instanceId"
        @current-change="onPageChange"
        @size-change="onSizeChange"
      />
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { Calendar, Search } from '@element-plus/icons-vue'
import dayjs from 'dayjs'
import DnPageHeader from '@/components/DnPageHeader.vue'
import { formatDnError, getLogs } from '@/api/dn'
import type { DnLogRecord } from '@/api/dn'
import { useInstanceId, formatTime } from '@/composables/useInstance'

function todayStr(): string {
  return dayjs().format('YYYYMMDD')
}

const instanceId = useInstanceId()

const filter = reactive({
  date: todayStr(),
  keyword: '',
  page: 1,
  size: 20
})

const records = ref<DnLogRecord[]>([])
const total = ref(0)
const loading = ref(false)
const loadError = ref('')

/** 严格校验 YYYYMMDD 是合法日历日期（与后端 ResolverStyle.STRICT 对齐） */
function isValidYyyymmdd(date: string): boolean {
  const m = /^(\d{4})(\d{2})(\d{2})$/.exec(date)
  if (!m) return false
  const year = Number(m[1])
  const month = Number(m[2])
  const day = Number(m[3])
  if (year < 1900 || year > 2999) return false
  const d = new Date(year, month - 1, day)
  return d.getFullYear() === year && d.getMonth() === month - 1 && d.getDate() === day
}

function valueOrDash(value: unknown): string {
  if (value === null || value === undefined || value === '') return '—'
  return String(value)
}

function formatLogDate(value: unknown): string {
  if (value === null || value === undefined || value === '') return '—'
  if (typeof value === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(value)) return value
  return formatTime(value as string | number)
}

async function loadLogs(): Promise<void> {
  const id = instanceId.value
  if (!id) return
  let date = filter.date.trim()
  if (!date) {
    // date 缺省 = 今天（与后端一致），同时回填输入框
    date = todayStr()
    filter.date = date
  }
  if (!isValidYyyymmdd(date)) {
    ElMessage.warning('日志日期须为 YYYYMMDD 格式的合法日期，例如 20261226')
    return
  }
  loading.value = true
  loadError.value = ''
  try {
    const res = await getLogs(id, {
      date,
      type: 'common',
      keyword: filter.keyword.trim() || undefined,
      page: filter.page,
      size: filter.size
    })
    records.value = res.records
    total.value = res.total
    if (res.current && res.current !== filter.page) filter.page = res.current
  } catch (e) {
    records.value = []
    total.value = 0
    loadError.value = formatDnError(e)
    ElMessage.error(`查询日志失败：${loadError.value}`)
  } finally {
    loading.value = false
  }
}

function search(): void {
  filter.page = 1
  void loadLogs()
}

function useToday(): void {
  filter.date = todayStr()
  filter.page = 1
  void loadLogs()
}

function reset(): void {
  filter.date = todayStr()
  filter.keyword = ''
  filter.page = 1
  void loadLogs()
}

function onPageChange(p: number): void {
  filter.page = p
  void loadLogs()
}

function onSizeChange(s: number): void {
  filter.size = s
  filter.page = 1
  void loadLogs()
}

watch(
  instanceId,
  (id) => {
    if (id) {
      void loadLogs()
    } else {
      records.value = []
      total.value = 0
      loadError.value = ''
    }
  },
  { immediate: true }
)
</script>

<style scoped>
.field-label {
  color: var(--platform-text-secondary);
  font-size: 12px;
  white-space: nowrap;
}

.total-text {
  font-size: 12px;
}

.log-text {
  font-family: var(--el-font-family-mono);
  font-size: 12px;
  color: var(--platform-text-regular);
}

.mono {
  color: var(--platform-text-secondary);
}
</style>
