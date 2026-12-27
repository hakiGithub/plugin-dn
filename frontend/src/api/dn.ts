/**
 * 龙之谷（DN）插件 API 集中定义。
 *
 * 契约来源：`.scratch/plugin-research-2026-12/10-dn-api-contract.md`
 * - 路径：§1~§9，统一前缀 /api/plugin/dn/instances/{instanceId}/...（/db/test 例外）
 * - 响应：§11（DN-2 实测确定）+ DN-2 交付补充（duration 单位天、restraints 项附加字段、dashboard 附加 probeFailed/message）
 * - 业务错误：HTTP 200 + Result.code（1xxxx / 50101），由 request.ts 转成 ApiError 抛出
 * - 密码：注册 / 改密均传 6~18 位【明文】，存储过程内部自己算大写 MD5；前端不做任何哈希
 */
import { ApiError, get, post, put } from './request'

export { ApiError }

// ==================== 业务错误码 ====================

/** 业务错误码 → 兜底中文说明（后端 Result.message 非空时优先后端原文） */
export const DN_ERROR_MESSAGES: Record<number, string> = {
  10001: '参数错误',
  10004: '资源不存在',
  10005: '资源已存在',
  10006: '数据已被他人修改，请刷新后重试',
  10010: '实例尚未配置数据库连接档案，请先在「账号管理」中保存连接档案',
  10011: 'SSH 隧道模式（tunnel）暂未实现，当前仅支持 direct 直连',
  10101: '账号已存在',
  10102: '账号名或密码位数不正确（须为 6~18 位）',
  10103: '注册失败：其他错误',
  10104: '注册失败',
  10201: '改密失败：账号不存在',
  10202: '改密失败：其他错误',
  10203: '改密失败',
  10301: '账号或角色不存在',
  10401: '邮件发送失败：目标角色不存在或已删除',
  10402: '邮件发送失败：目标角色不存在',
  10403: '邮件发送失败：认证键无效',
  10404: '邮件发送失败：目标角色信息不存在',
  10405: '邮件发送失败：物品数量必须大于 0',
  10406: '邮件发送失败：系统错误',
  10407: '邮件发送失败：事务状态异常，请重试',
  10408: '邮件发送失败',
  10501: '封禁失败：账号不存在',
  10502: '封禁失败：角色不存在或已删除',
  10503: '要解除的封禁不存在',
  10504: '该封禁已被解除，请刷新后重试',
  10505: '没有找到生效中的对应封禁记录',
  10506: '解除封禁失败：系统错误',
  10507: '解除封禁失败',
  10511: '封禁失败：账号不存在',
  10512: '封禁失败：角色不存在',
  10513: '角色已删除，无法封禁',
  10514: '该账号已存在同类型生效中的封禁',
  10515: '该角色已存在同类型生效中的封禁',
  10516: '封禁目标参数错误',
  10517: '封禁失败：系统错误',
  10518: '封禁失败：事务状态异常，请重试',
  10519: '封禁失败',
  10601: '查询点券余额失败',
  10602: '设置点券失败：账号不存在',
  10603: '点券余额刚被其他操作修改，请稍后重试',
  10604: '设置点券失败：系统错误',
  10605: '设置点券失败',
  10606: '查询点券失败：账号不存在',
  15000: '插件内部错误',
  50101: '该能力暂未支持（在线列表 / 踢下线通道待实测确认，调研 R1）'
}

/**
 * 把任意错误转成可展示的中文文案。
 * 业务错误（ApiError）附带「错误码 N」，方便对照契约 §11.2。
 */
export function formatDnError(err: unknown): string {
  if (err instanceof ApiError) {
    const raw = (err.message || '').trim()
    const fallback = DN_ERROR_MESSAGES[err.code]
    const primary = raw && raw !== '请求失败' ? raw : fallback || '请求失败'
    return err.code > 0 ? `${primary}（错误码 ${err.code}）` : primary
  }
  if (err instanceof Error) {
    return err.message || '未知错误'
  }
  return String(err ?? '未知错误')
}

// ==================== 通用类型 ====================

/** 分页响应（§11：{records,total,current,size}） */
export interface PageResult<T> {
  records: T[]
  total: number
  current: number
  size: number
}

function toFiniteNumber(value: unknown, fallback: number): number {
  const n = Number(value)
  return Number.isFinite(n) ? n : fallback
}

/** 解析角色 ID 列表：兼容数字数组 [1,2] 与逗号分隔字符串 "1,2"（§11） */
function parseIdList(value: unknown): number[] | null {
  if (Array.isArray(value)) {
    return value.map((v) => Number(v)).filter((n) => Number.isFinite(n))
  }
  if (typeof value === 'string') {
    return value
      .split(',')
      .map((s) => Number(s.trim()))
      .filter((n) => Number.isFinite(n))
  }
  return null
}

/** 归一化分页数据：后端返回 null / 缺字段时回退为空页，页面无需各自判空 */
function asPage<T>(value: Partial<PageResult<T>> | null | undefined, fallbackSize = 20): PageResult<T> {
  const total = Number(value?.total)
  const current = Number(value?.current)
  const size = Number(value?.size)
  return {
    records: Array.isArray(value?.records) ? (value!.records as T[]) : [],
    total: Number.isFinite(total) ? total : 0,
    current: Number.isFinite(current) && current > 0 ? current : 1,
    size: Number.isFinite(size) && size > 0 ? size : fallbackSize
  }
}

// ==================== §1 连接档案 ====================

/** GET profile 响应：永不包含密码，仅 hasPassword 等标志（§11） */
export interface DnProfile {
  instanceId?: number
  id?: string
  name?: string
  version?: number
  configured: boolean
  dbHost?: string
  dbPort?: number
  dbUser?: string
  dbDriver?: string
  tunnelMode?: string
  sshHost?: string
  sshPort?: number
  sshUser?: string
  sshPassword?: never
  sshPrivateKey?: never
  dbPassword?: never
  linkedInstanceId?: number | null
  hasPassword?: boolean
  hasSshPassword?: boolean
  hasSshPrivateKey?: boolean
}

/** PUT profile 入参：dbPassword 留空/不传 = 保留旧值 */
export interface DnProfilePayload {
  dbHost: string
  dbPort: number
  dbUser: string
  dbPassword?: string
  tunnelMode: 'direct'
}

export interface DnTestResult {
  connected: boolean
  message: string
}

/** §1 GET /instances/{id}/profile */
export async function getProfile(instanceId: number): Promise<DnProfile> {
  const data = await get<DnProfile | null>(`/instances/${instanceId}/profile`)
  return data ?? { configured: false }
}

/** §1 PUT /instances/{id}/profile（密码留空 = 保留旧值） */
export async function saveProfile(instanceId: number, payload: DnProfilePayload): Promise<DnProfile> {
  const body: DnProfilePayload = {
    dbHost: payload.dbHost,
    dbPort: payload.dbPort,
    dbUser: payload.dbUser,
    tunnelMode: payload.tunnelMode
  }
  if (payload.dbPassword) {
    body.dbPassword = payload.dbPassword
  }
  const data = await put<DnProfile | null>(`/instances/${instanceId}/profile`, body)
  return data ?? { configured: true }
}

/** §1 POST /instances/{id}/profile/test（测试已保存档案） */
export async function testProfile(instanceId: number): Promise<DnTestResult> {
  const data = await post<{ connected?: boolean; message?: string } | null>(
    `/instances/${instanceId}/profile/test`
  )
  const connected = data?.connected === true
  return {
    connected,
    message: data?.message || (connected ? '连接成功' : '连接失败')
  }
}

/** §1 脚注：POST /db/test（body 直传档案，不落库） */
export async function testProfileDirect(payload: DnProfilePayload): Promise<DnTestResult> {
  const data = await post<{ connected?: boolean; message?: string } | null>('/db/test', {
    ...payload,
    dbDriver: 'mssql'
  })
  const connected = data?.connected === true
  return {
    connected,
    message: data?.message || (connected ? '连接成功' : '连接失败')
  }
}

// ==================== §2 仪表盘 ====================

/** 能力探测项（DN-2 补充：{name, proc, available}） */
export interface DnCapability {
  name: string
  proc: string
  available: boolean
}

/** GET dashboard 响应（§11 + DN-2 补充 probeFailed/message/各 *Error 字段） */
export interface DnDashboard {
  connected: boolean
  dbVersion: string | null
  accountCount: number | null
  characterCount: number | null
  onlineSupported: boolean
  probeFailed: boolean
  message?: string
  dbVersionError?: string
  accountCountError?: string
  characterCountError?: string
  capabilitiesError?: string
  capabilities: DnCapability[]
}

/** §2 GET /instances/{id}/dashboard（未配置档案也返回 200 + connected=false） */
export async function getDashboard(instanceId: number): Promise<DnDashboard> {
  const data = await get<Partial<DnDashboard> | null>(`/instances/${instanceId}/dashboard`)
  return {
    connected: data?.connected === true,
    dbVersion: data?.dbVersion ?? null,
    accountCount: typeof data?.accountCount === 'number' ? data.accountCount : null,
    characterCount: typeof data?.characterCount === 'number' ? data.characterCount : null,
    onlineSupported: false,
    probeFailed: data?.probeFailed === true,
    message: data?.message,
    dbVersionError: data?.dbVersionError,
    accountCountError: data?.accountCountError,
    characterCountError: data?.characterCountError,
    capabilitiesError: data?.capabilitiesError,
    capabilities: Array.isArray(data?.capabilities) ? data.capabilities : []
  }
}

// ==================== §3 账号 ====================

export interface DnAccount {
  accountId: number
  accountName: string
  accountLevelCode?: number | null
  lockFlag?: number | null
  lastLoginIp?: string | null
  lastLoginDate?: string | number | null
  lastLogoutDate?: string | number | null
  registerDate?: string | number | null
  characterMaxCount?: number | null
  characterCreateLimit?: number | null
}

export interface DnAccountQuery {
  keyword?: string
  page?: number
  size?: number
}

export interface DnRegisterPayload {
  accountName: string
  /** 6~18 位明文密码（过程内部算 MD5） */
  password: string
}

export interface DnRegisterResult {
  returnCode: number
  accountName: string
  message: string
}

export interface DnResetPasswordResult {
  accountName: string
  message: string
}

export interface DnUnlockResult {
  accountName: string
  cancelled: number
  message: string
}

/** §3 GET /instances/{id}/accounts?keyword=&page=&size= */
export async function listAccounts(
  instanceId: number,
  query: DnAccountQuery = {}
): Promise<PageResult<DnAccount>> {
  const data = await get<Partial<PageResult<DnAccount>> | null>(`/instances/${instanceId}/accounts`, {
    keyword: query.keyword,
    page: query.page ?? 1,
    size: query.size ?? 20
  })
  return asPage<DnAccount>(data, query.size ?? 20)
}

/** §3 POST /instances/{id}/accounts（明文密码；失败抛 10101/10102/10103） */
export async function registerAccount(
  instanceId: number,
  payload: DnRegisterPayload
): Promise<DnRegisterResult> {
  const data = await post<Partial<DnRegisterResult> | null>(
    `/instances/${instanceId}/accounts`,
    { accountName: payload.accountName, password: payload.password }
  )
  return {
    returnCode: toFiniteNumber(data?.returnCode, 0),
    accountName: data?.accountName || payload.accountName,
    message: data?.message || '注册成功'
  }
}

/** §3 POST /instances/{id}/accounts/{accountName}/reset-password（明文密码） */
export async function resetPassword(
  instanceId: number,
  accountName: string,
  payload: { password: string }
): Promise<DnResetPasswordResult> {
  const data = await post<Partial<DnResetPasswordResult> | null>(
    `/instances/${instanceId}/accounts/${encodeURIComponent(accountName)}/reset-password`,
    { password: payload.password }
  )
  return {
    accountName: data?.accountName || accountName,
    message: data?.message || '改密成功'
  }
}

/** §3 POST /instances/{id}/accounts/{accountName}/unlock（解除该账号全部生效封禁） */
export async function unlockAccount(instanceId: number, accountName: string): Promise<DnUnlockResult> {
  const data = await post<Partial<DnUnlockResult> | null>(
    `/instances/${instanceId}/accounts/${encodeURIComponent(accountName)}/unlock`
  )
  return {
    accountName: data?.accountName || accountName,
    cancelled: toFiniteNumber(data?.cancelled, 0),
    message: data?.message || '操作完成'
  }
}

// ==================== §4 角色 ====================

/**
 * 角色记录：两种查询模式字段略有差异（均为后端 camelCase 别名），
 * 详情为 DNWorld.Characters 的整行只读列，用宽松类型 + 动态字段表展示。
 */
export interface DnCharacter {
  characterId?: number | null
  characterName?: string | null
  characterLevel?: number | null
  characterExp?: number | null
  jobCode?: number | null
  classCode?: number | null
  accountLevelCode?: number | null
  accountId?: number | null
  guildId?: number | null
  guildName?: string | null
  guildMemberRoleCode?: number | null
  coin?: number | null
  warehouseCoin?: number | null
  rebirthCoin?: number | null
  fatigue?: number | null
  weeklyFatigue?: number | null
  lastLoginDate?: string | number | null
  lastMapId?: number | null
  positionX?: number | null
  positionY?: number | null
  positionZ?: number | null
  deleteFlag?: number | string | boolean | null
  createDate?: string | number | null
  // 按账号查询（P_GetListCharacterByAccount 影子表）独有字段
  worldId?: number | null
  characterNameDeleteFlag?: number | string | boolean | null
  deleteDate?: string | number | null
  deletePrivateIp?: string | null
  deletePublicIp?: string | null
  characterRestraintFlag?: number | string | boolean | null
  jumpFlag?: number | string | boolean | null
  [key: string]: unknown
}

export interface DnCharacterQuery {
  accountName?: string
  keyword?: string
  page?: number
  size?: number
}

/**
 * §4 GET /instances/{id}/characters
 * - 传 accountName：走 P_GetListCharacterByAccount（影子表，含已删标记，再补全 DNWorld 展示字段）
 * - 否则传 keyword（可空 = 全部未删除角色）：DNWorld.Characters 名称模糊搜索
 */
export async function listCharacters(
  instanceId: number,
  query: DnCharacterQuery = {}
): Promise<PageResult<DnCharacter>> {
  const data = await get<Partial<PageResult<DnCharacter>> | null>(
    `/instances/${instanceId}/characters`,
    {
      accountName: query.accountName,
      keyword: query.keyword,
      page: query.page ?? 1,
      size: query.size ?? 20
    }
  )
  return asPage<DnCharacter>(data, query.size ?? 20)
}

/** §4 GET /instances/{id}/characters/{characterName}（不存在抛 10301） */
export async function getCharacter(instanceId: number, characterName: string): Promise<DnCharacter> {
  const data = await get<DnCharacter | null>(
    `/instances/${instanceId}/characters/${encodeURIComponent(characterName)}`
  )
  return data ?? {}
}

// ==================== §5 点券 ====================

export interface DnCashBalance {
  accountName: string
  balance: number
}

export interface DnSetCashResult extends DnCashBalance {
  message: string
}

/** §5 GET /instances/{id}/cash/{accountName}（账号不存在抛 10606，不是 0 余额） */
export async function getCash(instanceId: number, accountName: string): Promise<DnCashBalance> {
  const data = await get<Partial<DnCashBalance> | null>(
    `/instances/${instanceId}/cash/${encodeURIComponent(accountName)}`
  )
  return {
    accountName: data?.accountName || accountName,
    balance: toFiniteNumber(data?.balance, 0)
  }
}

/** §5 POST /instances/{id}/cash/{accountName} body {balance}（绝对值，非增量） */
export async function setCash(
  instanceId: number,
  accountName: string,
  balance: number
): Promise<DnSetCashResult> {
  const data = await post<Partial<DnSetCashResult> | null>(
    `/instances/${instanceId}/cash/${encodeURIComponent(accountName)}`,
    { balance }
  )
  return {
    accountName: data?.accountName || accountName,
    balance: toFiniteNumber(data?.balance, balance),
    message: data?.message || `点券已更新为 ${toFiniteNumber(data?.balance, balance)}`
  }
}

// ==================== §6 邮件 ====================

export interface DnMailItem {
  itemId: number
  count: number
}

export interface DnMailPayload {
  /** 接收角色 ID："1,2" 字符串或数字数组（后端两种都接收） */
  characterIds: string | number[]
  coin: number
  /** 最多 5 组有效物品；后端会跳过 count=0 的组 */
  items: DnMailItem[]
  subject?: string
  content?: string
  senderName?: string
}

export interface DnMailResult {
  returnCode: number
  characterIds: number[]
  itemGroupCount: number
  coin: number
  message: string
}

/** §6 POST /instances/{id}/mail/send */
export async function sendMail(instanceId: number, payload: DnMailPayload): Promise<DnMailResult> {
  const body: Record<string, unknown> = {
    characterIds: payload.characterIds,
    coin: payload.coin,
    items: payload.items
  }
  if (payload.subject !== undefined && payload.subject !== '') body.subject = payload.subject
  if (payload.content !== undefined && payload.content !== '') body.content = payload.content
  if (payload.senderName !== undefined && payload.senderName !== '') body.senderName = payload.senderName

  const data = await post<Partial<DnMailResult> | null>(
    `/instances/${instanceId}/mail/send`,
    body
  )
  return {
    returnCode: toFiniteNumber(data?.returnCode, 0),
    characterIds:
      parseIdList(data?.characterIds) ??
      (Array.isArray(payload.characterIds) ? payload.characterIds : parseIdList(payload.characterIds) ?? []),
    itemGroupCount: toFiniteNumber(data?.itemGroupCount, payload.items.length),
    coin: toFiniteNumber(data?.coin, payload.coin),
    message: data?.message || '邮件已发送'
  }
}

// ==================== §7 封禁 ====================

/** targetCode：1=账号，2=角色 */
export type DnTargetCode = 1 | 2
/** typeCode：1=登录阻断，2=聊天阻断，3=交易阻断 */
export type DnRestraintTypeCode = 1 | 2 | 3

/** GET restraints 列表项（§11 + DN-2 实测：含 targetCode/targetName/typeName） */
export interface DnRestraintItem {
  targetCode?: number
  targetName?: string
  typeCode: number
  typeName?: string
  reasonId?: number | null
  message?: string | null
  startDate?: string | null
  endDate?: string | null
}

export interface DnAddRestraintPayload {
  targetName: string
  targetCode: number
  typeCode: number
  reason?: string
  /** 单位：天。不传/null=默认 7 天；0=永久（EndDate=2079-06-06）；负数非法（10001） */
  duration?: number | null
}

export interface DnAddRestraintResult {
  restraintId: number
  returnCode: number
  startDate: string
  endDate: string
  message: string
}

export interface DnCancelRestraintPayload {
  targetName: string
  targetCode: number
  typeCode: number
}

export interface DnCancelRestraintResult {
  restraintId: number
  returnCode: number
  message: string
}

export const DN_TARGET_LABELS: Record<number, string> = { 1: '账号', 2: '角色' }
export const DN_RESTRAINT_TYPE_LABELS: Record<number, string> = {
  1: '登录阻断',
  2: '聊天阻断',
  3: '交易阻断'
}

export function dnTargetLabel(code: number | null | undefined): string {
  return (code != null && DN_TARGET_LABELS[code]) || `未知(${code ?? '-'})`
}

export function dnRestraintTypeLabel(code: number | null | undefined): string {
  return (code != null && DN_RESTRAINT_TYPE_LABELS[code]) || `未知(${code ?? '-'})`
}

/** §7 GET /instances/{id}/restraints?targetCode=1&targetName= */
export async function listRestraints(
  instanceId: number,
  query: { targetCode: number; targetName: string }
): Promise<DnRestraintItem[]> {
  const data = await get<DnRestraintItem[] | null>(`/instances/${instanceId}/restraints`, {
    targetCode: query.targetCode,
    targetName: query.targetName
  })
  return Array.isArray(data) ? data : []
}

/** §7 POST /instances/{id}/restraints（duration 单位天：缺省 7，0 永久） */
export async function addRestraint(
  instanceId: number,
  payload: DnAddRestraintPayload
): Promise<DnAddRestraintResult> {
  const body: Record<string, unknown> = {
    targetName: payload.targetName,
    targetCode: payload.targetCode,
    typeCode: payload.typeCode
  }
  if (payload.reason !== undefined && payload.reason !== '') body.reason = payload.reason
  if (payload.duration !== undefined && payload.duration !== null) body.duration = payload.duration

  const data = await post<Partial<DnAddRestraintResult> | null>(
    `/instances/${instanceId}/restraints`,
    body
  )
  return {
    restraintId: toFiniteNumber(data?.restraintId, 0),
    returnCode: toFiniteNumber(data?.returnCode, 0),
    startDate: data?.startDate || '',
    endDate: data?.endDate || '',
    message: data?.message || '封禁已生效'
  }
}

/** §7 POST /instances/{id}/restraints/cancel */
export async function cancelRestraint(
  instanceId: number,
  payload: DnCancelRestraintPayload
): Promise<DnCancelRestraintResult> {
  const data = await post<Partial<DnCancelRestraintResult> | null>(
    `/instances/${instanceId}/restraints/cancel`,
    {
      targetName: payload.targetName,
      targetCode: payload.targetCode,
      typeCode: payload.typeCode
    }
  )
  return {
    restraintId: toFiniteNumber(data?.restraintId, 0),
    returnCode: toFiniteNumber(data?.returnCode, 0),
    message: data?.message || '封禁已解除'
  }
}

// ==================== §8 日志 ====================

/** DNServerLog.dbo.CommonLogs<YYYYMMDD> 行（camelCase 别名，§11 分页封装） */
export interface DnLogRecord {
  logDate?: string | number | null
  logType?: number | string | null
  serverType?: number | string | null
  worldId?: number | null
  accountId?: number | null
  characterId?: number | null
  sessionId?: number | null
  logText?: string | null
}

export interface DnLogQuery {
  /** YYYYMMDD；缺省/空 = 今天（后端兜底） */
  date?: string
  /** 仅 common 受支持（ping/speedhack 等未开放，传其他值会 10001） */
  type?: 'common'
  keyword?: string
  page?: number
  size?: number
}

/** §8 GET /instances/{id}/logs?date=YYYYMMDD&type=common&keyword=&page=&size= */
export async function getLogs(instanceId: number, query: DnLogQuery = {}): Promise<PageResult<DnLogRecord>> {
  const data = await get<Partial<PageResult<DnLogRecord>> | null>(`/instances/${instanceId}/logs`, {
    date: query.date,
    type: query.type ?? 'common',
    keyword: query.keyword,
    page: query.page ?? 1,
    size: query.size ?? 20
  })
  return asPage<DnLogRecord>(data, query.size ?? 20)
}

// ==================== §9 未支持（显式占位） ====================

/**
 * §9 GET /instances/{id}/online —— 恒返回 Result.fail(50101)（调研 R1 待实测）。
 * 前端按钮保持禁用；此函数仅作契约占位，不在 UI 中触发。
 */
export function getOnline(instanceId: number): Promise<unknown> {
  return get<unknown>(`/instances/${instanceId}/online`)
}

/**
 * §9 POST /instances/{id}/kick —— 恒返回 Result.fail(50101)。
 * 前端按钮保持禁用；此函数仅作契约占位，不在 UI 中触发。
 */
export function kickCharacter(instanceId: number, characterName: string): Promise<unknown> {
  return post<unknown>(`/instances/${instanceId}/kick`, { characterName })
}
