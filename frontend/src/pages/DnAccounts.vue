<template>
  <div class="dn-page">
    <DnPageHeader title="账号管理" description="配置实例的龙之谷数据库连接档案；分页查询账号、注册（明文密码）、重置密码与解锁">
      <template #actions>
        <el-button size="small" :disabled="!instanceId" @click="refreshAll">刷新</el-button>
        <el-button size="small" type="primary" :disabled="!instanceId" @click="openRegister">注册账号</el-button>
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

    <!-- 连接档案 -->
    <el-card shadow="never" class="block-card" v-loading="profileLoading">
      <template #header>
        <div class="card-head">
          <div>
            <span class="section-kicker">DATABASE PROFILE</span>
            <h3>连接档案</h3>
          </div>
          <div class="head-actions">
            <el-tag :type="profileConfigured ? 'success' : 'info'" size="small">
              {{ profileConfigured ? '已配置' : '未配置 · 使用默认值' }}
            </el-tag>
            <el-tag type="info" size="small">MSSQL · {{ profileForm.tunnelMode }}</el-tag>
          </div>
        </div>
      </template>

      <el-form :model="profileForm" label-width="96px" @submit.prevent>
        <el-row :gutter="16">
          <el-col :xs="24" :sm="12" :lg="8">
            <el-form-item label="数据库地址">
              <el-input v-model="profileForm.dbHost" placeholder="db" clearable />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12" :lg="8">
            <el-form-item label="数据库端口">
              <el-input-number
                v-model="profileForm.dbPort"
                :min="1"
                :max="65535"
                :controls="false"
                placeholder="1433"
                style="width: 100%"
              />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12" :lg="8">
            <el-form-item label="数据库用户">
              <el-input v-model="profileForm.dbUser" placeholder="DragonNest" clearable />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12" :lg="8">
            <el-form-item label="数据库密码">
              <el-input
                v-model="profileForm.dbPassword"
                type="password"
                show-password
                autocomplete="new-password"
                :placeholder="hasPassword ? '留空 = 保留已保存密码' : '首次配置请填写密码'"
              />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12" :lg="8">
            <el-form-item label="连接模式">
              <el-select v-model="profileForm.tunnelMode" disabled style="width: 100%">
                <el-option label="direct 直连（仅支持）" value="direct" />
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>
      </el-form>

      <p class="page-hint">
        当前仅支持 <code>direct</code> 直连；<code>tunnel</code>（SSH 隧道）暂未实现（返回 10011），因此不提供该选项。
        连接档案保存后密码不再回传，仅返回 <code>hasPassword</code> 标志；密码留空保存 = 保留旧值。
        「测试连接」针对已保存的档案，修改后请先保存。
      </p>

      <div class="profile-actions">
        <el-button type="primary" :loading="profileSaving" :disabled="!instanceId" @click="saveProfileForm">
          保存档案
        </el-button>
        <el-button :loading="testing" :disabled="!instanceId" @click="testConnection">测试连接</el-button>
        <span v-if="lastTest" class="test-result" :class="lastTest.connected ? 'ok' : 'bad'">
          {{ lastTest.connected ? '连接成功' : '连接失败' }}：{{ lastTest.message }}
        </span>
      </div>
    </el-card>

    <!-- 账号列表 -->
    <el-card shadow="never" class="block-card">
      <template #header>
        <div class="card-head">
          <div>
            <span class="section-kicker">ACCOUNTS</span>
            <h3>账号列表</h3>
          </div>
          <div class="head-actions">
            <span class="muted total-text">共 {{ total }} 个账号</span>
          </div>
        </div>
      </template>

      <div class="toolbar">
        <el-input
          v-model="query.keyword"
          size="small"
          placeholder="按账号名关键字模糊搜索"
          clearable
          style="width: 260px"
          @keyup.enter="searchAccounts"
        />
        <el-button size="small" type="primary" :disabled="!instanceId" @click="searchAccounts">搜索</el-button>
        <el-button size="small" :disabled="!instanceId" @click="resetSearch">重置</el-button>
        <div class="toolbar-right">
          <el-button size="small" type="primary" :disabled="!instanceId" @click="openRegister">注册账号</el-button>
        </div>
      </div>

      <el-table :data="accounts" size="small" v-loading="loading" row-key="accountId" empty-text="暂无账号数据">
        <el-table-column prop="accountId" label="账号 ID" width="100" />
        <el-table-column prop="accountName" label="账号名" min-width="160">
          <template #default="{ row }">
            <span class="mono">{{ row.accountName }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="accountLevelCode" label="账号等级码" width="105">
          <template #default="{ row }">{{ row.accountLevelCode ?? '—' }}</template>
        </el-table-column>
        <el-table-column label="锁定状态" width="110">
          <template #default="{ row }">
            <el-tag :type="row.lockFlag ? 'danger' : 'success'" size="small">
              {{ row.lockFlag ? `已锁定(${row.lockFlag})` : '正常' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="lastLoginIp" label="最后登录 IP" min-width="130">
          <template #default="{ row }">
            <span class="mono">{{ row.lastLoginIp || '—' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="最后登录时间" width="170">
          <template #default="{ row }">{{ formatTime(row.lastLoginDate) }}</template>
        </el-table-column>
        <el-table-column label="注册时间" width="170">
          <template #default="{ row }">{{ formatTime(row.registerDate) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="300" fixed="right">
          <template #default="{ row }">
            <el-button size="small" link type="primary" @click="goCharacters(as<DnAccount>(row))">角色</el-button>
            <el-button size="small" link type="primary" @click="openResetPassword(as<DnAccount>(row))">
              重置密码
            </el-button>
            <el-button
              size="small"
              link
              type="warning"
              :loading="unlockingName === row.accountName"
              :disabled="unlockingName !== '' && unlockingName !== row.accountName"
              @click="unlockRow(as<DnAccount>(row))"
            >
              解锁
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-pagination
        class="pager"
        layout="total, sizes, prev, pager, next, jumper"
        :total="total"
        :current-page="query.page"
        :page-size="query.size"
        :page-sizes="[10, 20, 50, 100]"
        :disabled="!instanceId"
        @current-change="onPageChange"
        @size-change="onSizeChange"
      />
    </el-card>

    <!-- 注册账号 -->
    <el-dialog v-model="registerVisible" title="注册账号" width="480px" :close-on-click-modal="false" append-to-body>
      <el-form label-width="92px" @submit.prevent>
        <el-form-item label="账号名" required>
          <el-input
            v-model="registerForm.accountName"
            maxlength="18"
            show-word-limit
            placeholder="6~18 位字母、数字或下划线"
            autocomplete="off"
          />
        </el-form-item>
        <el-form-item label="密码" required>
          <el-input
            v-model="registerForm.password"
            type="password"
            show-password
            maxlength="18"
            placeholder="6~18 位明文密码（不含空格）"
            autocomplete="new-password"
          />
        </el-form-item>
        <el-form-item label="确认密码" required>
          <el-input
            v-model="registerForm.confirmPassword"
            type="password"
            show-password
            maxlength="18"
            placeholder="再次输入密码"
            autocomplete="new-password"
          />
        </el-form-item>
      </el-form>
      <div class="dialog-hint">
        调用 <code>__NX__CreateAccount</code>：密码以 6~18 位<strong>明文</strong>提交，由存储过程内部计算大写 MD5，
        前端<strong>不做任何哈希</strong>。<br />
        业务码：<code>10101</code> 账号已存在 / <code>10102</code> 账号名或密码位数不正确 / <code>10103</code> 其他错误。
      </div>
      <template #footer>
        <el-button @click="registerVisible = false">取消</el-button>
        <el-button type="primary" :loading="registering" @click="submitRegister">确认注册</el-button>
      </template>
    </el-dialog>

    <!-- 重置密码 -->
    <el-dialog
      v-model="pwdVisible"
      :title="`重置密码 - ${pwdTarget}`"
      width="460px"
      :close-on-click-modal="false"
      append-to-body
    >
      <el-form label-width="92px" @submit.prevent>
        <el-form-item label="账号名">
          <el-input :model-value="pwdTarget" disabled />
        </el-form-item>
        <el-form-item label="新密码" required>
          <el-input
            v-model="pwdForm.password"
            type="password"
            show-password
            maxlength="18"
            placeholder="6~18 位明文新密码（不含空格）"
            autocomplete="new-password"
          />
        </el-form-item>
        <el-form-item label="确认新密码" required>
          <el-input
            v-model="pwdForm.confirmPassword"
            type="password"
            show-password
            maxlength="18"
            placeholder="再次输入新密码"
            autocomplete="new-password"
          />
        </el-form-item>
      </el-form>
      <div class="dialog-hint">
        调用 <code>__NX__ModPassword</code>：新密码同样以<strong>明文</strong>提交，过程内部做 MD5（前端不哈希）。
        账号不存在返回 <code>10201</code>。
      </div>
      <template #footer>
        <el-button @click="pwdVisible = false">取消</el-button>
        <el-button type="primary" :loading="resetting" @click="submitResetPassword">确认重置</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import DnPageHeader from '@/components/DnPageHeader.vue'
import {
  formatDnError,
  getProfile,
  listAccounts,
  registerAccount,
  resetPassword,
  saveProfile,
  testProfile,
  unlockAccount
} from '@/api/dn'
import type { DnAccount, DnProfile, DnProfilePayload, DnTestResult } from '@/api/dn'
import { useInstanceId, formatTime } from '@/composables/useInstance'
import { as } from '@/utils/types'

const ACCOUNT_NAME_RE = /^[A-Za-z0-9_]{6,18}$/
const PASSWORD_RE = /^[\x21-\x7E]{6,18}$/

const instanceId = useInstanceId()
const router = useRouter()

// ---------- 连接档案 ----------
const profileLoading = ref(false)
const profileSaving = ref(false)
const testing = ref(false)
const profileConfigured = ref(false)
const hasPassword = ref(false)
const lastTest = ref<DnTestResult | null>(null)

const profileForm = reactive<{
  dbHost: string
  dbPort: number | undefined
  dbUser: string
  dbPassword: string
  tunnelMode: string
}>({
  dbHost: 'db',
  dbPort: 1433,
  dbUser: 'DragonNest',
  dbPassword: '',
  tunnelMode: 'direct'
})

function resetProfileForm(): void {
  profileForm.dbHost = 'db'
  profileForm.dbPort = 1433
  profileForm.dbUser = 'DragonNest'
  profileForm.dbPassword = ''
  profileForm.tunnelMode = 'direct'
  profileConfigured.value = false
  hasPassword.value = false
}

function applyProfile(p: DnProfile): void {
  profileConfigured.value = p.configured === true
  profileForm.dbHost = p.dbHost || 'db'
  profileForm.dbPort = typeof p.dbPort === 'number' && p.dbPort > 0 ? p.dbPort : 1433
  profileForm.dbUser = p.dbUser || 'DragonNest'
  // 仅支持 direct；后端拒绝 tunnel（10011）
  profileForm.tunnelMode = 'direct'
  profileForm.dbPassword = ''
  hasPassword.value = p.hasPassword === true
}

async function loadProfile(): Promise<void> {
  if (!instanceId.value) return
  profileLoading.value = true
  try {
    applyProfile(await getProfile(instanceId.value))
  } catch (e) {
    ElMessage.error(`加载连接档案失败：${formatDnError(e)}`)
  } finally {
    profileLoading.value = false
  }
}

async function saveProfileForm(): Promise<void> {
  const id = instanceId.value
  if (!id) return
  const dbHost = profileForm.dbHost.trim()
  const dbUser = profileForm.dbUser.trim()
  const dbPort = profileForm.dbPort
  if (!dbHost) {
    ElMessage.warning('数据库地址不能为空')
    return
  }
  if (typeof dbPort !== 'number' || !Number.isInteger(dbPort) || dbPort < 1 || dbPort > 65535) {
    ElMessage.warning('数据库端口须为 1~65535 的整数')
    return
  }
  if (!dbUser) {
    ElMessage.warning('数据库用户不能为空')
    return
  }
  const payload: DnProfilePayload = { dbHost, dbPort, dbUser, tunnelMode: 'direct' }
  if (profileForm.dbPassword) payload.dbPassword = profileForm.dbPassword
  profileSaving.value = true
  try {
    const saved = await saveProfile(id, payload)
    applyProfile(saved)
    ElMessage.success('连接档案已保存')
  } catch (e) {
    ElMessage.error(`保存连接档案失败：${formatDnError(e)}`)
  } finally {
    profileSaving.value = false
  }
}

async function testConnection(): Promise<void> {
  const id = instanceId.value
  if (!id) return
  testing.value = true
  lastTest.value = null
  try {
    const res = await testProfile(id)
    lastTest.value = res
    if (res.connected) ElMessage.success(res.message || '连接成功')
    else ElMessage.warning(res.message || '连接失败')
  } catch (e) {
    ElMessage.error(`测试连接失败：${formatDnError(e)}`)
  } finally {
    testing.value = false
  }
}

// ---------- 账号列表 ----------
const accounts = ref<DnAccount[]>([])
const total = ref(0)
const loading = ref(false)
const query = reactive({ keyword: '', page: 1, size: 20 })
const unlockingName = ref('')

async function loadAccounts(): Promise<void> {
  const id = instanceId.value
  if (!id) return
  loading.value = true
  try {
    const res = await listAccounts(id, {
      keyword: query.keyword.trim() || undefined,
      page: query.page,
      size: query.size
    })
    accounts.value = res.records
    total.value = res.total
    if (res.current && res.current !== query.page) query.page = res.current
  } catch (e) {
    accounts.value = []
    total.value = 0
    ElMessage.error(`加载账号列表失败：${formatDnError(e)}`)
  } finally {
    loading.value = false
  }
}

function searchAccounts(): void {
  query.page = 1
  void loadAccounts()
}

function resetSearch(): void {
  query.keyword = ''
  query.page = 1
  void loadAccounts()
}

function onPageChange(page: number): void {
  query.page = page
  void loadAccounts()
}

function onSizeChange(size: number): void {
  query.size = size
  query.page = 1
  void loadAccounts()
}

function refreshAll(): void {
  void loadProfile()
  void loadAccounts()
}

function goCharacters(row: DnAccount): void {
  void router.push({ path: '/characters', query: { accountName: row.accountName } })
}

// ---------- 注册 ----------
const registerVisible = ref(false)
const registering = ref(false)
const registerForm = reactive({ accountName: '', password: '', confirmPassword: '' })

function validateAccountName(name: string): string {
  if (!name) return '请输入账号名'
  if (!ACCOUNT_NAME_RE.test(name)) return '账号名须为 6~18 位字母、数字或下划线'
  return ''
}

function validatePassword(password: string): string {
  if (!password) return '请输入密码'
  if (!PASSWORD_RE.test(password)) return '密码须为 6~18 位可见 ASCII 字符（不含空格）'
  return ''
}

function openRegister(): void {
  registerForm.accountName = ''
  registerForm.password = ''
  registerForm.confirmPassword = ''
  registerVisible.value = true
}

async function submitRegister(): Promise<void> {
  const id = instanceId.value
  if (!id) return
  const accountName = registerForm.accountName.trim()
  const invalid = validateAccountName(accountName) || validatePassword(registerForm.password)
  if (invalid) {
    ElMessage.warning(invalid)
    return
  }
  if (registerForm.password !== registerForm.confirmPassword) {
    ElMessage.warning('两次输入的密码不一致')
    return
  }
  let confirmed = false
  try {
    await ElMessageBox.confirm(
      `确认注册账号「${accountName}」？密码将以明文提交给 __NX__CreateAccount，由存储过程内部做 MD5（前端不哈希）。`,
      '确认注册账号',
      { confirmButtonText: '确认注册', cancelButtonText: '取消', type: 'warning' }
    )
    confirmed = true
  } catch {
    confirmed = false
  }
  if (!confirmed) return

  registering.value = true
  try {
    const res = await registerAccount(id, { accountName, password: registerForm.password })
    ElMessage.success(res.message || `账号「${accountName}」注册成功`)
    registerVisible.value = false
    query.keyword = ''
    query.page = 1
    await loadAccounts()
  } catch (e) {
    ElMessage.error(`注册失败：${formatDnError(e)}`)
  } finally {
    registering.value = false
  }
}

// ---------- 重置密码 ----------
const pwdVisible = ref(false)
const resetting = ref(false)
const pwdTarget = ref('')
const pwdForm = reactive({ password: '', confirmPassword: '' })

function openResetPassword(row: DnAccount): void {
  pwdTarget.value = row.accountName
  pwdForm.password = ''
  pwdForm.confirmPassword = ''
  pwdVisible.value = true
}

async function submitResetPassword(): Promise<void> {
  const id = instanceId.value
  if (!id) return
  const name = pwdTarget.value
  const invalid = validatePassword(pwdForm.password)
  if (invalid) {
    ElMessage.warning(invalid)
    return
  }
  if (pwdForm.password !== pwdForm.confirmPassword) {
    ElMessage.warning('两次输入的密码不一致')
    return
  }
  let confirmed = false
  try {
    await ElMessageBox.confirm(
      `确认重置账号「${name}」的密码？新密码将以明文提交给 __NX__ModPassword，由过程内部做 MD5（前端不哈希）。`,
      '确认重置密码',
      { confirmButtonText: '确认重置', cancelButtonText: '取消', type: 'warning' }
    )
    confirmed = true
  } catch {
    confirmed = false
  }
  if (!confirmed) return

  resetting.value = true
  try {
    const res = await resetPassword(id, name, { password: pwdForm.password })
    ElMessage.success(res.message || `账号「${name}」密码已重置`)
    pwdVisible.value = false
  } catch (e) {
    ElMessage.error(`重置密码失败：${formatDnError(e)}`)
  } finally {
    resetting.value = false
  }
}

// ---------- 解锁（解除该账号全部生效封禁） ----------
async function unlockRow(row: DnAccount): Promise<void> {
  const id = instanceId.value
  if (!id) return
  let confirmed = false
  try {
    await ElMessageBox.confirm(
      `确认解除账号「${row.accountName}」下全部生效中的封禁？该操作会逐条取消该账号当前所有封禁记录。`,
      '确认解锁账号',
      { confirmButtonText: '确认解锁', cancelButtonText: '取消', type: 'warning' }
    )
    confirmed = true
  } catch {
    confirmed = false
  }
  if (!confirmed) return

  unlockingName.value = row.accountName
  try {
    const res = await unlockAccount(id, row.accountName)
    if (res.cancelled > 0) ElMessage.success(res.message || `已解除 ${res.cancelled} 条封禁`)
    else ElMessage.info(res.message || '该账号当前没有生效中的封禁')
    await loadAccounts()
  } catch (e) {
    ElMessage.error(`解锁失败：${formatDnError(e)}`)
  } finally {
    unlockingName.value = ''
  }
}

watch(
  instanceId,
  (id) => {
    lastTest.value = null
    if (id) {
      void loadProfile()
      void loadAccounts()
    } else {
      resetProfileForm()
      accounts.value = []
      total.value = 0
    }
  },
  { immediate: true }
)
</script>

<style scoped>
.profile-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-top: 4px;
}

.total-text {
  font-size: 12px;
}

.dialog-hint strong {
  color: var(--platform-text-primary);
  font-weight: 600;
}
</style>
