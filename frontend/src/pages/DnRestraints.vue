<template>
  <div class="dn-page">
    <DnPageHeader
      title="封禁管理"
      description="按账号/角色查询生效中的封禁、新增封禁（登录/聊天/交易阻断）、解除单条封禁与解锁账号"
    >
      <template #actions>
        <el-button size="small" :disabled="!instanceId" @click="openUnlock">解锁账号</el-button>
        <el-button size="small" type="primary" :disabled="!instanceId" @click="openAdd">新增封禁</el-button>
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

    <!-- 封禁列表 -->
    <el-card shadow="never" class="block-card">
      <template #header>
        <div class="card-head">
          <div>
            <span class="section-kicker">RESTRAINTS</span>
            <h3>封禁列表</h3>
          </div>
          <div class="head-actions">
            <span class="muted total-text">共 {{ records.length }} 条生效中</span>
          </div>
        </div>
      </template>

      <div class="toolbar">
        <el-select v-model="query.targetCode" size="small" style="width: 130px">
          <el-option label="账号（1）" :value="1" />
          <el-option label="角色（2）" :value="2" />
        </el-select>
        <el-input
          v-model="query.targetName"
          size="small"
          :placeholder="query.targetCode === 1 ? '账号名（6~18 位）' : '角色名'"
          clearable
          style="width: 240px"
          @keyup.enter="loadList"
        />
        <el-button size="small" type="primary" :loading="loading" :disabled="!instanceId" @click="loadList">
          查询封禁
        </el-button>
        <span class="muted small-text">只读过程：P_GetListRestraintForAccount / P_GetListRestraintForCharacter</span>
      </div>

      <p class="page-hint">
        列表只展示目标当前<strong>生效中</strong>的封禁（账号或角色维度），每项含目标、封禁类型（登录阻断 / 聊天阻断 / 交易阻断）、原因与起止时间。
        可在行内执行「解除封禁」（按目标 + 类型定位生效记录后调用 <code>P_CancelRestraint</code>）；账号维度也可使用右上角「解锁账号」一次性解除全部封禁。
      </p>

      <el-alert
        v-if="listError"
        type="error"
        :closable="false"
        show-icon
        :title="`查询封禁失败：${listError}`"
        class="notice"
      />

      <el-table :data="records" size="small" v-loading="loading" empty-text="暂无封禁记录（请先按账号或角色查询）">
        <el-table-column label="目标类型" width="100">
          <template #default="{ row }">
            <el-tag :type="Number(row.targetCode ?? query.targetCode) === 1 ? 'primary' : 'info'" size="small">
              {{ dnTargetLabel(Number(row.targetCode ?? query.targetCode)) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="目标名称" min-width="150">
          <template #default="{ row }">
            <span class="mono">{{ row.targetName || query.targetName || '—' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="类型码" width="80">
          <template #default="{ row }">{{ row.typeCode ?? '—' }}</template>
        </el-table-column>
        <el-table-column label="封禁类型" width="115">
          <template #default="{ row }">
            <el-tag :type="typeTag(Number(row.typeCode))" size="small">
              {{ row.typeName || dnRestraintTypeLabel(Number(row.typeCode)) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="原因 ID" width="90">
          <template #default="{ row }">{{ row.reasonId ?? '—' }}</template>
        </el-table-column>
        <el-table-column label="原因 / 限制提示" min-width="200" show-overflow-tooltip>
          <template #default="{ row }">{{ row.message || '—' }}</template>
        </el-table-column>
        <el-table-column label="开始时间" width="170">
          <template #default="{ row }">{{ row.startDate || '—' }}</template>
        </el-table-column>
        <el-table-column label="结束时间" width="170">
          <template #default="{ row }">
            <span :class="{ 'permanent-text': String(row.endDate || '').startsWith('2079-06-06') }">
              {{ row.endDate || '—' }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="100" fixed="right">
          <template #default="{ row }">
            <el-button
              size="small"
              link
              type="danger"
              :loading="cancellingKey === keyOf(as<DnRestraintItem>(row))"
              :disabled="cancellingKey !== '' && cancellingKey !== keyOf(as<DnRestraintItem>(row))"
              @click="cancelRow(as<DnRestraintItem>(row))"
            >
              解除
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 新增封禁结果 -->
    <el-card v-if="addResult" shadow="never" class="block-card">
      <template #header>
        <div class="card-head">
          <div>
            <span class="section-kicker">RESULT</span>
            <h3>新增封禁结果</h3>
          </div>
          <el-tag type="success" size="small">returnCode = {{ addResult.returnCode }}</el-tag>
        </div>
      </template>
      <el-descriptions :column="2" border size="small">
        <el-descriptions-item label="封禁记录 ID（RestraintID）">{{ addResult.restraintId }}</el-descriptions-item>
        <el-descriptions-item label="返回码">{{ addResult.returnCode }}</el-descriptions-item>
        <el-descriptions-item label="开始时间">{{ addResult.startDate || '—' }}</el-descriptions-item>
        <el-descriptions-item label="结束时间">
          {{ addResult.endDate || '—' }}
          <el-tag v-if="addResult.endDate.startsWith('2079-06-06')" type="warning" size="small">永久</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="消息" :span="2">{{ addResult.message || '—' }}</el-descriptions-item>
      </el-descriptions>
    </el-card>

    <!-- 新增封禁 -->
    <el-dialog v-model="addVisible" title="新增封禁" width="580px" :close-on-click-modal="false" append-to-body>
      <el-form label-width="100px" @submit.prevent>
        <el-form-item label="目标类型" required>
          <el-radio-group v-model="addForm.targetCode">
            <el-radio-button :label="1">账号（1）</el-radio-button>
            <el-radio-button :label="2">角色（2）</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item :label="addForm.targetCode === 1 ? '账号名' : '角色名'" required>
          <el-input
            v-model="addForm.targetName"
            maxlength="50"
            clearable
            :placeholder="addForm.targetCode === 1 ? '完整账号名（6~18 位字母、数字或下划线）' : '完整角色名（未删除角色）'"
          />
        </el-form-item>
        <el-form-item label="封禁类型" required>
          <el-radio-group v-model="addForm.typeCode">
            <el-radio-button :label="1">登录阻断</el-radio-button>
            <el-radio-button :label="2">聊天阻断</el-radio-button>
            <el-radio-button :label="3">交易阻断</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="封禁时长">
          <el-input-number
            v-model="addForm.duration"
            :min="0"
            :precision="0"
            :controls="false"
            placeholder="留空 = 默认 7 天"
            style="width: 180px"
          />
          <span class="unit">天</span>
        </el-form-item>
        <el-form-item label="封禁原因">
          <el-input
            v-model="addForm.reason"
            type="textarea"
            :rows="2"
            maxlength="300"
            show-word-limit
            placeholder="可选，写入备注与限制提示消息（最长 300 字）"
          />
        </el-form-item>
      </el-form>
      <div class="dialog-hint">
        时长单位：<strong>天</strong>。留空 → 默认 7 天；填 <code>0</code> → 永久（EndDate = 2079-06-06）；负数非法（业务码 10001）。
        调用 <code>P_AddRestraint</code>；同一账号/角色同类型已有生效中的封禁时返回 10514 / 10515。<br />
        原因文本写入 <code>@nvcMemo</code> 与 <code>@nvcRestraintMessage</code>（原因 ID 固定 0，过程内截断到 300 字）。
      </div>
      <template #footer>
        <el-button @click="addVisible = false">取消</el-button>
        <el-button type="primary" :loading="adding" @click="submitAdd">确认封禁</el-button>
      </template>
    </el-dialog>

    <!-- 解锁账号 -->
    <el-dialog v-model="unlockVisible" title="解锁账号" width="500px" :close-on-click-modal="false" append-to-body>
      <p class="page-hint">
        解除指定账号下<strong>全部</strong>生效中的封禁（先只读定位 RestraintID，再逐条调用 <code>P_CancelRestraint</code>）。
        角色维度的封禁请在封禁列表中按行解除。
      </p>
      <el-form label-width="86px" @submit.prevent>
        <el-form-item label="账号名" required>
          <el-input
            v-model="unlockName"
            maxlength="18"
            clearable
            placeholder="6~18 位字母、数字或下划线"
            @keyup.enter="submitUnlock"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="unlockVisible = false">取消</el-button>
        <el-button type="warning" :loading="unlocking" @click="submitUnlock">确认解锁账号</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import DnPageHeader from '@/components/DnPageHeader.vue'
import {
  addRestraint,
  cancelRestraint,
  dnRestraintTypeLabel,
  dnTargetLabel,
  formatDnError,
  listRestraints,
  unlockAccount
} from '@/api/dn'
import type { DnAddRestraintResult, DnRestraintItem } from '@/api/dn'
import { useInstanceId } from '@/composables/useInstance'
import { as } from '@/utils/types'

const ACCOUNT_NAME_RE = /^[A-Za-z0-9_]{6,18}$/

const instanceId = useInstanceId()

// ---------- 列表 ----------
const query = reactive<{ targetCode: number; targetName: string }>({ targetCode: 1, targetName: '' })
const records = ref<DnRestraintItem[]>([])
const loading = ref(false)
const listError = ref('')
const cancellingKey = ref('')

function keyOf(row: DnRestraintItem): string {
  return `${row.targetCode ?? query.targetCode}|${row.targetName ?? query.targetName.trim()}|${row.typeCode}`
}

function typeTag(typeCode: number | null | undefined): 'danger' | 'warning' | 'info' {
  if (typeCode === 1) return 'danger'
  if (typeCode === 2) return 'warning'
  return 'info'
}

async function loadList(): Promise<void> {
  const id = instanceId.value
  if (!id) return
  const name = query.targetName.trim()
  if (!name) {
    ElMessage.warning(query.targetCode === 1 ? '请输入账号名' : '请输入角色名')
    return
  }
  if (name.length > 50) {
    ElMessage.warning('目标名称过长（上限 50）')
    return
  }
  if (query.targetCode === 1 && !ACCOUNT_NAME_RE.test(name)) {
    ElMessage.warning('账号名须为 6~18 位字母、数字或下划线')
    return
  }
  loading.value = true
  listError.value = ''
  try {
    records.value = await listRestraints(id, { targetCode: query.targetCode, targetName: name })
  } catch (e) {
    records.value = []
    listError.value = formatDnError(e)
    ElMessage.error(`查询封禁失败：${listError.value}`)
  } finally {
    loading.value = false
  }
}

// ---------- 新增封禁 ----------
const addVisible = ref(false)
const adding = ref(false)
const addResult = ref<DnAddRestraintResult | null>(null)
const addForm = reactive<{
  targetName: string
  targetCode: number
  typeCode: number
  reason: string
  duration: number | null | undefined
}>({
  targetName: '',
  targetCode: 1,
  typeCode: 1,
  reason: '',
  duration: undefined
})

function openAdd(): void {
  addForm.targetName = query.targetName.trim()
  addForm.targetCode = query.targetCode
  addForm.typeCode = 1
  addForm.reason = ''
  addForm.duration = undefined
  addVisible.value = true
}

async function submitAdd(): Promise<void> {
  const id = instanceId.value
  if (!id) return
  const name = addForm.targetName.trim()
  if (!name) {
    ElMessage.warning(addForm.targetCode === 1 ? '请输入账号名' : '请输入角色名')
    return
  }
  if (name.length > 50) {
    ElMessage.warning('目标名称过长（上限 50）')
    return
  }
  if (addForm.targetCode === 1 && !ACCOUNT_NAME_RE.test(name)) {
    ElMessage.warning('账号名须为 6~18 位字母、数字或下划线')
    return
  }
  if (addForm.targetCode !== 1 && addForm.targetCode !== 2) {
    ElMessage.warning('目标类型非法（1=账号，2=角色）')
    return
  }
  if (addForm.typeCode !== 1 && addForm.typeCode !== 2 && addForm.typeCode !== 3) {
    ElMessage.warning('封禁类型非法（1=登录阻断，2=聊天阻断，3=交易阻断）')
    return
  }

  let duration: number | undefined
  const rawDuration = addForm.duration
  if (rawDuration !== undefined && rawDuration !== null) {
    if (!Number.isFinite(rawDuration) || rawDuration < 0) {
      ElMessage.warning('封禁时长不能为负数（单位：天；0 表示永久，留空默认 7 天）')
      return
    }
    if (!Number.isInteger(rawDuration)) {
      ElMessage.warning('封禁时长须为整数天数')
      return
    }
    duration = rawDuration
  }

  const reason = addForm.reason.trim()
  const durationText =
    duration === undefined ? '默认 7 天' : duration === 0 ? '永久（至 2079-06-06）' : `${duration} 天`
  const targetLabel = `${dnTargetLabel(addForm.targetCode)}「${name}」`
  const typeLabel = dnRestraintTypeLabel(addForm.typeCode)
  const reasonText = reason ? `，原因：${reason.length > 60 ? `${reason.slice(0, 60)}…` : reason}` : ''

  let confirmed = false
  try {
    await ElMessageBox.confirm(
      `确认新增封禁：${targetLabel}，类型：${typeLabel}，时长：${durationText}${reasonText}？`,
      '确认新增封禁',
      { confirmButtonText: '确认封禁', cancelButtonText: '取消', type: 'warning' }
    )
    confirmed = true
  } catch {
    confirmed = false
  }
  if (!confirmed) return

  adding.value = true
  try {
    const res = await addRestraint(id, {
      targetName: name,
      targetCode: addForm.targetCode,
      typeCode: addForm.typeCode,
      reason: reason || undefined,
      duration
    })
    addResult.value = res
    ElMessage.success(res.message || '封禁已生效')
    addVisible.value = false
    query.targetCode = addForm.targetCode
    query.targetName = name
    await loadList()
  } catch (e) {
    ElMessage.error(`新增封禁失败：${formatDnError(e)}`)
  } finally {
    adding.value = false
  }
}

// ---------- 解除单条封禁 ----------
async function cancelRow(row: DnRestraintItem): Promise<void> {
  const id = instanceId.value
  if (!id) return
  const targetCode = row.targetCode ?? query.targetCode
  const targetName = row.targetName || query.targetName.trim()
  const typeCode = row.typeCode
  if (!targetName) {
    ElMessage.warning('缺少目标名称，请重新查询列表')
    return
  }
  const typeLabel = row.typeName || dnRestraintTypeLabel(typeCode)
  let confirmed = false
  try {
    await ElMessageBox.confirm(
      `确认解除${dnTargetLabel(targetCode)}「${targetName}」的「${typeLabel}」封禁？`,
      '确认解除封禁',
      { confirmButtonText: '确认解除', cancelButtonText: '取消', type: 'warning' }
    )
    confirmed = true
  } catch {
    confirmed = false
  }
  if (!confirmed) return

  const key = keyOf(row)
  cancellingKey.value = key
  try {
    const res = await cancelRestraint(id, { targetName, targetCode, typeCode })
    ElMessage.success(res.message || '封禁已解除')
    query.targetCode = targetCode
    query.targetName = targetName
    await loadList()
  } catch (e) {
    ElMessage.error(`解除封禁失败：${formatDnError(e)}`)
  } finally {
    cancellingKey.value = ''
  }
}

// ---------- 解锁账号（解除该账号全部生效封禁） ----------
const unlockVisible = ref(false)
const unlocking = ref(false)
const unlockName = ref('')

function openUnlock(): void {
  unlockName.value = query.targetCode === 1 ? query.targetName.trim() : ''
  unlockVisible.value = true
}

async function submitUnlock(): Promise<void> {
  const id = instanceId.value
  if (!id) return
  const name = unlockName.value.trim()
  if (!name) {
    ElMessage.warning('请输入账号名')
    return
  }
  if (!ACCOUNT_NAME_RE.test(name)) {
    ElMessage.warning('账号名须为 6~18 位字母、数字或下划线')
    return
  }
  let confirmed = false
  try {
    await ElMessageBox.confirm(
      `确认解除账号「${name}」下全部生效中的封禁？该操作会逐条取消该账号当前所有封禁记录。`,
      '确认解锁账号',
      { confirmButtonText: '确认解锁', cancelButtonText: '取消', type: 'warning' }
    )
    confirmed = true
  } catch {
    confirmed = false
  }
  if (!confirmed) return

  unlocking.value = true
  try {
    const res = await unlockAccount(id, name)
    if (res.cancelled > 0) ElMessage.success(res.message || `已解除 ${res.cancelled} 条封禁`)
    else ElMessage.info(res.message || '该账号当前没有生效中的封禁')
    unlockVisible.value = false
    if (query.targetCode === 1 && query.targetName.trim() === name) await loadList()
  } catch (e) {
    ElMessage.error(`解锁失败：${formatDnError(e)}`)
  } finally {
    unlocking.value = false
  }
}

watch(instanceId, (id) => {
  records.value = []
  listError.value = ''
  addResult.value = null
  if (!id) {
    cancellingKey.value = ''
  }
})
</script>

<style scoped>
.total-text {
  font-size: 12px;
}

.small-text {
  font-size: 12px;
}

.unit {
  margin-left: 8px;
  color: var(--platform-text-secondary);
  font-size: 12px;
}

.permanent-text {
  color: var(--platform-amber, #f2b84b);
  font-weight: 500;
}

.dialog-hint strong {
  color: var(--platform-text-primary);
  font-weight: 600;
}
</style>
