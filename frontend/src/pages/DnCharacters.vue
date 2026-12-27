<template>
  <div class="dn-page">
    <DnPageHeader
      title="角色管理"
      description="按账号查询角色（P_GetListCharacterByAccount）或按角色名模糊搜索（DNWorld.Characters）；支持查看角色详情"
    >
      <template #actions>
        <el-button size="small" :disabled="!instanceId" @click="search(true)">刷新列表</el-button>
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
            <span class="section-kicker">CHARACTERS</span>
            <h3>角色查询</h3>
          </div>
          <div class="head-actions">
            <span class="muted total-text">共 {{ total }} 条</span>
          </div>
        </div>
      </template>

      <div class="toolbar">
        <el-radio-group v-model="mode" size="small" @change="onModeChange">
          <el-radio-button label="keyword">按角色名搜索</el-radio-button>
          <el-radio-button label="account">按账号查询</el-radio-button>
        </el-radio-group>

        <el-input
          v-if="mode === 'account'"
          v-model="accountName"
          size="small"
          placeholder="输入账号名（6~18 位字母、数字或下划线）"
          clearable
          style="width: 300px"
          @keyup.enter="search(true)"
        />
        <el-input
          v-else
          v-model="keyword"
          size="small"
          placeholder="角色名关键字（留空 = 列出全部未删除角色）"
          clearable
          style="width: 300px"
          @keyup.enter="search(true)"
        />

        <el-button size="small" type="primary" :loading="loading" :disabled="!instanceId" @click="search(true)">
          查询
        </el-button>
        <el-button v-if="mode === 'keyword'" size="small" :disabled="!instanceId" @click="clearKeyword">重置条件</el-button>
      </div>

      <p class="page-hint">
        按账号查询走 <code>P_GetListCharacterByAccount</code>（影子表，含已删除角色标记，再补齐等级/职业等展示字段）；
        按角色名搜索只读 <code>DNWorld.dbo.Characters</code>（默认仅未删除角色）。点击「查看详情」可查看角色详情（等级、经验、职业、金币、公会、坐标等字段）。
        在线状态 / 踢下线通道待实测确认（调研 R1），本页不提供在线操作。
      </p>

      <el-alert
        v-if="loadError"
        type="error"
        :closable="false"
        show-icon
        :title="`查询角色失败：${loadError}`"
        class="notice"
      />

      <el-table :data="records" size="small" v-loading="loading" row-key="characterId" empty-text="暂无角色数据">
        <el-table-column prop="characterId" label="角色 ID" width="100" />
        <el-table-column prop="characterName" label="角色名" min-width="160">
          <template #default="{ row }">
            <span class="mono">{{ row.characterName || '—' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="等级" width="80">
          <template #default="{ row }">{{ valueOrDash(row.characterLevel) }}</template>
        </el-table-column>
        <el-table-column label="职业码" width="90">
          <template #default="{ row }">{{ valueOrDash(row.jobCode) }}</template>
        </el-table-column>
        <el-table-column label="职业分支码" width="105">
          <template #default="{ row }">{{ valueOrDash(row.classCode) }}</template>
        </el-table-column>
        <el-table-column label="账号 ID" width="100">
          <template #default="{ row }">{{ valueOrDash(row.accountId) }}</template>
        </el-table-column>
        <el-table-column v-if="mode === 'account'" label="World ID" width="95">
          <template #default="{ row }">{{ valueOrDash(row.worldId) }}</template>
        </el-table-column>
        <el-table-column label="最后登录时间" width="170">
          <template #default="{ row }">{{ formatTime(row.lastLoginDate) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="95">
          <template #default="{ row }">
            <el-tag :type="isDeleted(as<DnCharacter>(row)) ? 'danger' : 'success'" size="small">
              {{ isDeleted(as<DnCharacter>(row)) ? '已删除' : '正常' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="120" fixed="right">
          <template #default="{ row }">
            <el-button size="small" link type="primary" @click="openDetail(as<DnCharacter>(row))">查看详情</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-pagination
        class="pager"
        layout="total, sizes, prev, pager, next, jumper"
        :total="total"
        :current-page="page"
        :page-size="size"
        :page-sizes="[10, 20, 50, 100]"
        :disabled="!instanceId"
        @current-change="onPageChange"
        @size-change="onSizeChange"
      />
    </el-card>

    <!-- 角色详情 -->
    <el-dialog
      v-model="detailVisible"
      :title="`角色详情 - ${detailName}`"
      width="780px"
      append-to-body
      :close-on-click-modal="false"
    >
      <div v-loading="detailLoading" class="detail-body">
        <el-alert v-if="detailError" type="error" :closable="false" show-icon :title="detailError" />
        <el-descriptions v-else-if="detail" :column="2" border size="small">
          <el-descriptions-item v-for="item in detailEntries" :key="item.label" :label="item.label">
            {{ item.value }}
          </el-descriptions-item>
        </el-descriptions>
        <div v-else class="empty-tip">暂无详情</div>
      </div>
      <template #footer>
        <el-tooltip content="待实测确认（调研 R1）" placement="top">
          <span><el-button type="warning" disabled>踢下线</el-button></span>
        </el-tooltip>
        <el-button @click="detailVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import DnPageHeader from '@/components/DnPageHeader.vue'
import { formatDnError, getCharacter, listCharacters } from '@/api/dn'
import type { DnCharacter } from '@/api/dn'
import { useInstanceId, formatTime } from '@/composables/useInstance'
import { as } from '@/utils/types'

type SearchMode = 'keyword' | 'account'

/** 角色详情字段展示顺序与中文标签（DNWorld.Characters 只读列） */
const DETAIL_FIELDS: Array<[string, string]> = [
  ['characterId', '角色 ID'],
  ['characterName', '角色名'],
  ['characterLevel', '等级'],
  ['characterExp', '经验'],
  ['jobCode', '职业码'],
  ['classCode', '职业分支码'],
  ['accountLevelCode', '账号等级码'],
  ['accountId', '账号 ID'],
  ['guildId', '公会 ID'],
  ['guildName', '公会名'],
  ['guildMemberRoleCode', '公会职位码'],
  ['coin', '金币'],
  ['warehouseCoin', '仓库金币'],
  ['rebirthCoin', '重生金币'],
  ['fatigue', '疲劳值'],
  ['weeklyFatigue', '周疲劳值'],
  ['lastLoginDate', '最后登录时间'],
  ['lastMapId', '最后地图 ID'],
  ['positionX', 'X 坐标'],
  ['positionY', 'Y 坐标'],
  ['positionZ', 'Z 坐标'],
  ['deleteFlag', '删除标记'],
  ['createDate', '创建时间']
]

const instanceId = useInstanceId()
const route = useRoute()

const initialAccount = typeof route.query.accountName === 'string' ? route.query.accountName.trim() : ''
const mode = ref<SearchMode>(initialAccount ? 'account' : 'keyword')
const accountName = ref(initialAccount)
const keyword = ref('')

const records = ref<DnCharacter[]>([])
const total = ref(0)
const page = ref(1)
const size = ref(20)
const loading = ref(false)
const loadError = ref('')

function valueOrDash(value: unknown): string {
  if (value === null || value === undefined || value === '') return '—'
  return String(value)
}

function isDeleted(row: DnCharacter): boolean {
  return Number(row.deleteFlag) === 1
}

function formatDetailValue(key: string, value: unknown): string {
  if (value === null || value === undefined || value === '') return '—'
  if (key === 'deleteFlag') {
    return `${String(value)}（${Number(value) === 0 ? '正常' : '已删除'}）`
  }
  if (key === 'lastLoginDate' || key === 'createDate' || key === 'deleteDate') {
    return formatTime(value as string | number)
  }
  if (typeof value === 'boolean') return value ? '是' : '否'
  if (typeof value === 'object') return JSON.stringify(value)
  return String(value)
}

async function search(resetPage = false): Promise<void> {
  if (resetPage) page.value = 1
  const id = instanceId.value
  if (!id) return
  const byAccount = mode.value === 'account'
  const acct = accountName.value.trim()
  const kw = keyword.value.trim()
  if (byAccount && !acct) {
    ElMessage.warning('请输入账号名')
    return
  }
  loading.value = true
  loadError.value = ''
  try {
    const res = byAccount
      ? await listCharacters(id, { accountName: acct, page: page.value, size: size.value })
      : await listCharacters(id, { keyword: kw || undefined, page: page.value, size: size.value })
    records.value = res.records
    total.value = res.total
    if (res.current && res.current !== page.value) page.value = res.current
  } catch (e) {
    const msg = formatDnError(e)
    loadError.value = msg
    records.value = []
    total.value = 0
    ElMessage.error(`查询角色失败：${msg}`)
  } finally {
    loading.value = false
  }
}

function onModeChange(): void {
  page.value = 1
  records.value = []
  total.value = 0
  loadError.value = ''
  if (mode.value === 'keyword') {
    void search(true)
  }
}

function clearKeyword(): void {
  keyword.value = ''
  void search(true)
}

function onPageChange(p: number): void {
  page.value = p
  void search()
}

function onSizeChange(s: number): void {
  size.value = s
  page.value = 1
  void search()
}

// ---------- 详情 ----------
const detailVisible = ref(false)
const detailLoading = ref(false)
const detailName = ref('')
const detailError = ref('')
const detail = ref<DnCharacter | null>(null)

const detailEntries = computed<Array<{ label: string; value: string }>>(() => {
  const d = detail.value
  if (!d) return []
  const known = new Map<string, string>(DETAIL_FIELDS)
  const entries: Array<{ label: string; value: string }> = []
  for (const [key, label] of DETAIL_FIELDS) {
    if (Object.prototype.hasOwnProperty.call(d, key)) {
      entries.push({ label, value: formatDetailValue(key, d[key]) })
    }
  }
  for (const [key, value] of Object.entries(d)) {
    if (!known.has(key)) {
      entries.push({ label: key, value: formatDetailValue(key, value) })
    }
  }
  return entries
})

async function openDetail(row: DnCharacter): Promise<void> {
  const id = instanceId.value
  const name = row.characterName
  if (!id || !name) return
  detailName.value = String(name)
  detailVisible.value = true
  detailLoading.value = true
  detailError.value = ''
  detail.value = null
  try {
    detail.value = await getCharacter(id, String(name))
  } catch (e) {
    detailError.value = formatDnError(e)
  } finally {
    detailLoading.value = false
  }
}

watch(
  instanceId,
  (id) => {
    if (id) {
      void search(true)
    } else {
      records.value = []
      total.value = 0
    }
  },
  { immediate: true }
)
</script>

<style scoped>
.total-text {
  font-size: 12px;
}

.detail-body {
  min-height: 120px;
}

.detail-body :deep(.el-descriptions__cell) {
  word-break: break-all;
}
</style>
