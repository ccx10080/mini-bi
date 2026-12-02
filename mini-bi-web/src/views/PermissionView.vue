<template>
  <div class="perm-page">
    <!-- 顶部栏 -->
    <div class="mini-card toolbar">
      <div>
        <div class="section-title page-title">用户与行列级数据权限（RBAC + RLS + CLS）</div>
        <div class="page-sub">管理账号角色，配置精确到行级可见范围（RLS）与列级隐藏/脱敏（CLS），保存后即时清空缓存生效</div>
      </div>
      <a-space wrap size="small">
        <a-radio-group v-model="activeTab" type="button" size="small">
          <a-radio value="users">用户账号 ({{ users.length }})</a-radio>
          <a-radio value="perms">行级权限 RLS ({{ permissions.length }})</a-radio>
          <a-radio value="col-perms">列级权限 CLS ({{ colPermissions.length }})</a-radio>
        </a-radio-group>
        <a-button v-if="activeTab === 'users'" size="small" type="primary" @click="openUserModal()">
          + 新建用户
        </a-button>
        <a-button v-else-if="activeTab === 'perms'" size="small" type="primary" @click="openPermModal()">
          + 新增 RLS 规则
        </a-button>
        <a-button v-else size="small" type="primary" @click="openColPermModal()">
          + 新增列权限规则
        </a-button>
      </a-space>
    </div>

    <a-spin :loading="loading" style="width: 100%; display: block; min-height: 220px">
      <!-- 视图 1：用户账号卡片网格 -->
      <template v-if="activeTab === 'users'">
        <div v-if="users.length > 0" class="card-grid">
          <div v-for="u in users" :key="u.user_id" class="mini-card entity-card">
            <div class="user-hdr">
              <div class="user-ident">
                <span class="u-avatar" :class="u.role.toLowerCase()">{{ u.display_name.slice(0, 1) }}</span>
                <div>
                  <div class="u-name">{{ u.display_name }}</div>
                  <div class="u-acct">@{{ u.username }}</div>
                </div>
              </div>
              <a-space size="mini">
                <a-tag :color="roleColor(u.role)" size="small">{{ roleLabel(u.role) }}</a-tag>
                <span class="status-dot" :class="{ disabled: !u.enabled }" :title="u.enabled ? '启用' : '禁用'" />
              </a-space>
            </div>

            <div class="rls-box">
              <div class="rls-lbl">生效行级权限 (RLS)</div>
              <div v-if="u.role === 'ADMIN'" class="rls-all">全量数据可见（管理员免约束）</div>
              <div v-else-if="userPermsMap[u.user_id]?.length" class="rls-tags">
                <span v-for="p in userPermsMap[u.user_id]" :key="p.perm_id" class="rls-pill">
                  {{ p.col_name }} ∈ [{{ p.allowed_values }}]
                </span>
              </div>
              <div v-else class="rls-none">未配置行级限制</div>
            </div>

            <div v-if="u.role !== 'ADMIN'" class="rls-box">
              <div class="rls-lbl">生效列级权限 (CLS)</div>
              <div v-if="userColPermsMap[u.user_id]?.length" class="rls-tags">
                <span
                  v-for="cp in userColPermsMap[u.user_id]"
                  :key="cp.col_perm_id"
                  class="rls-pill"
                  :class="cp.policy === 'MASK' ? 'cls-mask' : 'cls-hide'"
                >
                  {{ cp.policy === 'MASK' ? '脱敏' : '隐藏' }}: {{ cp.col_names }}
                </span>
              </div>
              <div v-else class="rls-none">全部字段可见</div>
            </div>

            <div class="card-footer">
              <span class="foot-meta">{{ u.enabled ? '账号已启用' : '账号已禁用' }}</span>
              <div class="card-actions grid-card-actions">
                <a-button
                  v-if="u.role !== 'ADMIN'"
                  size="mini"
                  type="outline"
                  @click="openPermForUser(u.user_id)"
                >
                  + 行权限
                </a-button>
                <a-button
                  v-if="u.role !== 'ADMIN'"
                  size="mini"
                  type="outline"
                  @click="openColPermForUser(u.user_id)"
                >
                  + 列权限
                </a-button>
                <a-button size="mini" type="secondary" @click="openUserModal(u)">编辑</a-button>
                <a-popconfirm
                  v-if="u.user_id !== 'u_admin'"
                  content="确认删除该用户及其所有行列级权限？"
                  @ok="handleDeleteUser(u.user_id)"
                >
                  <a-button size="mini" status="danger" type="text">删除</a-button>
                </a-popconfirm>
              </div>
            </div>
          </div>
        </div>
        <div v-else class="mini-card empty-box">
          <a-empty description="暂无用户账号" />
        </div>
      </template>

      <!-- 视图 2：行级权限规则卡片网格 -->
      <template v-else-if="activeTab === 'perms'">
        <div v-if="permissions.length > 0" class="card-grid">
          <div v-for="p in permissions" :key="p.perm_id" class="mini-card entity-card">
            <div class="perm-top">
              <div class="u-name">{{ p.display_name || p.user_id }}</div>
              <span class="u-acct">@{{ p.username || '-' }}</span>
            </div>

            <div class="perm-rule-line">
              <span class="rule-badge">模型</span>
              <code class="code-pill">{{ p.dset_id }}</code>
            </div>

            <div class="perm-rule-line">
              <span class="rule-badge">字段</span>
              <code class="code-pill">{{ p.col_name }}</code>
            </div>

            <div class="rls-box">
              <div class="rls-lbl">允许访问的值</div>
              <div class="rls-tags">
                <span v-for="v in splitVals(p.allowed_values)" :key="v" class="rls-pill">{{ v }}</span>
              </div>
            </div>

            <div class="card-footer">
              <span class="foot-meta">行级隔离 · 即时生效</span>
              <div class="card-actions grid-card-actions">
                <a-button size="mini" type="secondary" @click="openPermModal(p)">编辑</a-button>
                <a-popconfirm content="确认删除该行级权限规则？" @ok="handleDeletePerm(p.perm_id)">
                  <a-button size="mini" status="danger" type="text">删除</a-button>
                </a-popconfirm>
              </div>
            </div>
          </div>
        </div>
        <div v-else class="mini-card empty-box">
          <a-empty description="暂无行级数据权限规则，点击右上角「+ 新增 RLS 规则」创建" />
        </div>
      </template>

      <!-- 视图 3：列级权限规则卡片网格 -->
      <template v-else>
        <div v-if="colPermissions.length > 0" class="card-grid">
          <div v-for="cp in colPermissions" :key="cp.col_perm_id" class="mini-card entity-card">
            <div class="perm-top">
              <div class="u-name">{{ cp.display_name || cp.user_id }}</div>
              <a-tag :color="cp.policy === 'MASK' ? 'orange' : 'red'" size="small">
                {{ cp.policy === 'MASK' ? '明细脱敏 (MASK)' : '隐藏禁查 (HIDE)' }}
              </a-tag>
            </div>

            <div class="perm-rule-line">
              <span class="rule-badge">模型</span>
              <code class="code-pill">{{ cp.dset_id }}</code>
            </div>

            <div class="rls-box">
              <div class="rls-lbl">受控字段（维度 / 指标）</div>
              <div class="rls-tags">
                <span
                  v-for="c in splitVals(cp.col_names)"
                  :key="c"
                  class="rls-pill"
                  :class="cp.policy === 'MASK' ? 'cls-mask' : 'cls-hide'"
                >
                  {{ c }}
                </span>
              </div>
            </div>

            <div class="card-footer">
              <span class="foot-meta">
                {{ cp.policy === 'MASK' ? '明细抽屉自动打码显示' : '模型/查询/导出/明细全面隐藏' }}
              </span>
              <div class="card-actions grid-card-actions">
                <a-button size="mini" type="secondary" @click="openColPermModal(cp)">编辑</a-button>
                <a-popconfirm content="确认删除该列级权限规则？" @ok="handleDeleteColPerm(cp.col_perm_id)">
                  <a-button size="mini" status="danger" type="text">删除</a-button>
                </a-popconfirm>
              </div>
            </div>
          </div>
        </div>
        <div v-else class="mini-card empty-box">
          <a-empty description="暂无列级权限规则，可配置对指定用户隐藏敏感指标或脱敏显示明细字段" />
        </div>
      </template>
    </a-spin>

    <!-- 弹窗：新建 / 编辑用户 -->
    <a-modal
      v-model:visible="userModalVisible"
      :title="userForm.user_id ? '编辑用户' : '新建用户'"
      ok-text="保存"
      @ok="handleSaveUser"
    >
      <a-form :model="userForm" layout="vertical">
        <a-form-item label="登录用户名" required>
          <a-input v-model="userForm.username" :disabled="Boolean(userForm.user_id)" placeholder="例如：south_mgr" />
        </a-form-item>
        <a-form-item label="显示名称" required>
          <a-input v-model="userForm.display_name" placeholder="例如：华南区经理" />
        </a-form-item>
        <a-row :gutter="12">
          <a-col :span="12">
            <a-form-item label="角色" required>
              <a-select v-model="userForm.role">
                <a-option value="ADMIN">ADMIN（系统管理员）</a-option>
                <a-option value="ANALYST">ANALYST（分析师）</a-option>
                <a-option value="VIEWER">VIEWER（只读查看员）</a-option>
              </a-select>
            </a-form-item>
          </a-col>
          <a-col :span="12">
            <a-form-item label="账号状态">
              <a-switch v-model="userForm.enabled" />
            </a-form-item>
          </a-col>
        </a-row>
        <a-form-item :label="userForm.user_id ? '重置密码（留空则不修改）' : '初始密码'" :required="!userForm.user_id">
          <a-input-password v-model="userForm.password" placeholder="请输入密码" />
        </a-form-item>
      </a-form>
    </a-modal>

    <!-- 弹窗：新增 / 编辑行级权限规则 -->
    <a-modal
      v-model:visible="permModalVisible"
      :title="permForm.perm_id ? '编辑行级权限规则' : '新增行级权限规则'"
      ok-text="保存规则"
      @ok="handleSavePerm"
    >
      <a-form :model="permForm" layout="vertical">
        <a-form-item label="目标用户" required>
          <a-select v-model="permForm.user_id" placeholder="选择受控用户">
            <a-option v-for="u in nonAdminUsers" :key="u.user_id" :value="u.user_id">
              {{ u.display_name }} ({{ u.username }})
            </a-option>
          </a-select>
        </a-form-item>
        <a-form-item label="目标语义模型" required>
          <a-select v-model="permForm.dset_id" placeholder="选择模型或全部模型 (*)" @change="onPermModelChange">
            <a-option value="*">*（全部模型）</a-option>
            <a-option v-for="m in models" :key="m.dset_id" :value="m.dset_id">
              {{ m.dset_name }} ({{ m.dset_id }})
            </a-option>
          </a-select>
        </a-form-item>
        <a-form-item label="受控维度物理字段名" required>
          <a-select
            v-if="modelDimOptions.length > 0"
            v-model="permForm.col_name"
            allow-create
            allow-search
            placeholder="选择或输入物理字段名如 region_id"
          >
            <a-option v-for="d in modelDimOptions" :key="d.colName" :value="d.colName">
              {{ d.label }} ({{ d.colName }})
            </a-option>
          </a-select>
          <a-input v-else v-model="permForm.col_name" placeholder="例如：region_id" />
        </a-form-item>
        <a-form-item label="允许访问的值（多个用英文逗号分隔，如 R1,R2）" required>
          <a-input v-model="permForm.allowed_values" placeholder="例如：R1 或 R1,R2" />
        </a-form-item>
      </a-form>
    </a-modal>

    <!-- 弹窗：新增 / 编辑列级权限规则 -->
    <a-modal
      v-model:visible="colPermModalVisible"
      :title="colPermForm.col_perm_id ? '编辑列级权限规则' : '新增列级权限规则'"
      ok-text="保存规则"
      @ok="handleSaveColPerm"
    >
      <a-form :model="colPermForm" layout="vertical">
        <a-form-item label="目标用户" required>
          <a-select v-model="colPermForm.user_id" placeholder="选择受控用户">
            <a-option v-for="u in nonAdminUsers" :key="u.user_id" :value="u.user_id">
              {{ u.display_name }} ({{ u.username }})
            </a-option>
          </a-select>
        </a-form-item>
        <a-form-item label="目标语义模型" required>
          <a-select v-model="colPermForm.dset_id" placeholder="选择模型或全部模型 (*)" @change="onColPermModelChange">
            <a-option value="*">*（全部模型）</a-option>
            <a-option v-for="m in models" :key="m.dset_id" :value="m.dset_id">
              {{ m.dset_name }} ({{ m.dset_id }})
            </a-option>
          </a-select>
        </a-form-item>
        <a-form-item label="控制策略" required>
          <a-radio-group v-model="colPermForm.policy" type="button" size="small">
            <a-radio value="HIDE">隐藏禁止访问 (HIDE)</a-radio>
            <a-radio value="MASK">明细脱敏打码 (MASK)</a-radio>
          </a-radio-group>
        </a-form-item>
        <a-form-item label="受控字段（可多选维度或指标）" required>
          <a-select
            v-if="colModelFieldOptions.length > 0"
            v-model="colPermForm.selectedCols"
            multiple
            allow-create
            allow-search
            placeholder="勾选需要隐藏或脱敏的字段"
          >
            <a-option v-for="f in colModelFieldOptions" :key="f.colName" :value="f.colName">
              {{ f.label }} ({{ f.colName }} · {{ f.semanticType === 'metric' ? '指标' : '维度' }})
            </a-option>
          </a-select>
          <a-input-tag v-else v-model="colPermForm.selectedCols" placeholder="输入物理字段名并回车，如 amount" />
        </a-form-item>
      </a-form>
    </a-modal>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { Message } from '@arco-design/web-vue'
import {
  deleteColPermission,
  deletePermission,
  deleteUser,
  listColPermissions,
  listPermissions,
  listUsers,
  saveColPermission,
  savePermission,
  saveUser,
  type ColPermissionRecord,
  type RowPermissionRecord,
  type UserRecord
} from '@/api/auth'
import { getModel, listModels, type SemanticField } from '@/api/model'

const activeTab = ref<'users' | 'perms' | 'col-perms'>('users')
const loading = ref(false)
const users = ref<UserRecord[]>([])
const permissions = ref<RowPermissionRecord[]>([])
const colPermissions = ref<ColPermissionRecord[]>([])
const models = ref<Array<Record<string, string>>>([])
const modelDimOptions = ref<SemanticField[]>([])
const colModelFieldOptions = ref<SemanticField[]>([])

const userModalVisible = ref(false)
const userForm = reactive({
  user_id: '',
  username: '',
  display_name: '',
  role: 'ANALYST' as 'ADMIN' | 'ANALYST' | 'VIEWER',
  enabled: true,
  password: ''
})

const permModalVisible = ref(false)
const permForm = reactive({
  perm_id: '',
  user_id: '',
  dset_id: 'dset_sales_demo',
  col_name: 'region_id',
  allowed_values: ''
})

const colPermModalVisible = ref(false)
const colPermForm = reactive({
  col_perm_id: '',
  user_id: '',
  dset_id: 'dset_sales_demo',
  policy: 'HIDE' as 'HIDE' | 'MASK',
  selectedCols: [] as string[]
})

const nonAdminUsers = computed(() => users.value.filter((u) => u.role !== 'ADMIN'))

const userPermsMap = computed(() => {
  const m: Record<string, RowPermissionRecord[]> = {}
  for (const p of permissions.value) {
    if (!m[p.user_id]) m[p.user_id] = []
    m[p.user_id].push(p)
  }
  return m
})

const userColPermsMap = computed(() => {
  const m: Record<string, ColPermissionRecord[]> = {}
  for (const cp of colPermissions.value) {
    if (!m[cp.user_id]) m[cp.user_id] = []
    m[cp.user_id].push(cp)
  }
  return m
})

function roleColor(role: string) {
  if (role === 'ADMIN') return 'red'
  if (role === 'ANALYST') return 'arcoblue'
  return 'green'
}

function roleLabel(role: string) {
  if (role === 'ADMIN') return '管理员'
  if (role === 'ANALYST') return '分析师'
  return '只读'
}

function splitVals(raw: string) {
  return (raw || '').split(/[,，]/).map((s) => s.trim()).filter(Boolean)
}

async function loadAll() {
  loading.value = true
  try {
    const [uRes, pRes, cpRes, mRes] = await Promise.all([
      listUsers(),
      listPermissions(),
      listColPermissions(),
      listModels()
    ])
    users.value = uRes.users
    permissions.value = pRes.permissions
    colPermissions.value = cpRes.colPermissions || []
    models.value = mRes.models
  } catch (e: unknown) {
    Message.error((e as Error).message)
  } finally {
    loading.value = false
  }
}

function openUserModal(u?: UserRecord) {
  if (u) {
    Object.assign(userForm, {
      user_id: u.user_id,
      username: u.username,
      display_name: u.display_name,
      role: u.role,
      enabled: u.enabled,
      password: ''
    })
  } else {
    Object.assign(userForm, {
      user_id: '',
      username: '',
      display_name: '',
      role: 'ANALYST',
      enabled: true,
      password: ''
    })
  }
  userModalVisible.value = true
}

async function handleSaveUser() {
  try {
    await saveUser({ ...userForm })
    Message.success('用户已保存')
    userModalVisible.value = false
    await loadAll()
  } catch (e: unknown) {
    Message.error((e as Error).message)
    return false
  }
}

async function handleDeleteUser(userId: string) {
  try {
    await deleteUser(userId)
    Message.success('用户已删除')
    await loadAll()
  } catch (e: unknown) {
    Message.error((e as Error).message)
  }
}

async function openPermForUser(userId: string) {
  Object.assign(permForm, {
    perm_id: '',
    user_id: userId,
    dset_id: models.value[0]?.dset_id || 'dset_sales_demo',
    col_name: 'region_id',
    allowed_values: ''
  })
  permModalVisible.value = true
  await onPermModelChange(permForm.dset_id)
}

async function openPermModal(p?: RowPermissionRecord) {
  if (p) {
    Object.assign(permForm, {
      perm_id: p.perm_id,
      user_id: p.user_id,
      dset_id: p.dset_id,
      col_name: p.col_name,
      allowed_values: p.allowed_values
    })
  } else {
    Object.assign(permForm, {
      perm_id: '',
      user_id: nonAdminUsers.value[0]?.user_id || '',
      dset_id: models.value[0]?.dset_id || 'dset_sales_demo',
      col_name: 'region_id',
      allowed_values: ''
    })
  }
  permModalVisible.value = true
  await onPermModelChange(permForm.dset_id)
}

async function onPermModelChange(val: unknown) {
  const id = String(val || '')
  if (!id || id === '*') {
    modelDimOptions.value = []
    return
  }
  try {
    const res = await getModel(id)
    modelDimOptions.value = (res.model.fields || []).filter((f) => f.semanticType === 'dimension')
  } catch {
    modelDimOptions.value = []
  }
}

async function handleSavePerm() {
  try {
    await savePermission({ ...permForm })
    Message.success('行级权限规则已保存并即时生效')
    permModalVisible.value = false
    await loadAll()
  } catch (e: unknown) {
    Message.error((e as Error).message)
    return false
  }
}

async function handleDeletePerm(permId: string) {
  try {
    await deletePermission(permId)
    Message.success('行级规则已删除')
    await loadAll()
  } catch (e: unknown) {
    Message.error((e as Error).message)
  }
}

async function openColPermForUser(userId: string) {
  Object.assign(colPermForm, {
    col_perm_id: '',
    user_id: userId,
    dset_id: models.value[0]?.dset_id || 'dset_sales_demo',
    policy: 'HIDE' as const,
    selectedCols: []
  })
  colPermModalVisible.value = true
  await onColPermModelChange(colPermForm.dset_id)
}

async function openColPermModal(cp?: ColPermissionRecord) {
  if (cp) {
    Object.assign(colPermForm, {
      col_perm_id: cp.col_perm_id,
      user_id: cp.user_id,
      dset_id: cp.dset_id,
      policy: cp.policy === 'MASK' ? 'MASK' : 'HIDE',
      selectedCols: splitVals(cp.col_names)
    })
  } else {
    Object.assign(colPermForm, {
      col_perm_id: '',
      user_id: nonAdminUsers.value[0]?.user_id || '',
      dset_id: models.value[0]?.dset_id || 'dset_sales_demo',
      policy: 'HIDE' as const,
      selectedCols: []
    })
  }
  colPermModalVisible.value = true
  await onColPermModelChange(colPermForm.dset_id)
}

async function onColPermModelChange(val: unknown) {
  const id = String(val || '')
  if (!id || id === '*') {
    colModelFieldOptions.value = []
    return
  }
  try {
    const res = await getModel(id)
    colModelFieldOptions.value = (res.model.fields || []).filter((f) => f.enabled !== false)
  } catch {
    colModelFieldOptions.value = []
  }
}

async function handleSaveColPerm() {
  if (!colPermForm.selectedCols || colPermForm.selectedCols.length === 0) {
    Message.warning('请至少选择一个受控字段')
    return false
  }
  try {
    await saveColPermission({
      col_perm_id: colPermForm.col_perm_id || undefined,
      user_id: colPermForm.user_id,
      dset_id: colPermForm.dset_id,
      policy: colPermForm.policy,
      col_names: colPermForm.selectedCols.join(',')
    })
    Message.success('列级权限规则已保存并即时生效')
    colPermModalVisible.value = false
    await loadAll()
  } catch (e: unknown) {
    Message.error((e as Error).message)
    return false
  }
}

async function handleDeleteColPerm(colPermId: string) {
  try {
    await deleteColPermission(colPermId)
    Message.success('列级规则已删除')
    await loadAll()
  } catch (e: unknown) {
    Message.error((e as Error).message)
  }
}

onMounted(loadAll)
</script>

<style scoped>
.perm-page {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.toolbar {
  padding: 14px 18px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
}

.page-title {
  font-size: 16px;
  font-weight: 600;
  color: var(--mini-text);
}

.page-sub {
  font-size: 12px;
  color: var(--mini-muted);
  margin-top: 4px;
}

.card-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(330px, 1fr));
  gap: 14px;
}

.entity-card {
  padding: 16px 18px;
  display: flex;
  flex-direction: column;
  gap: 10px;
  transition: border-color 0.16s, box-shadow 0.16s, transform 0.16s;
}

.entity-card:hover {
  border-color: var(--mini-primary);
  box-shadow: var(--mini-shadow-md);
  transform: translateY(-2px);
}

.entity-card:hover .grid-card-actions {
  opacity: 1;
}

.user-hdr {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.user-ident {
  display: flex;
  align-items: center;
  gap: 10px;
}

.u-avatar {
  width: 36px;
  height: 36px;
  border-radius: 50%;
  background: var(--mini-primary);
  color: #ffffff;
  font-size: 14px;
  font-weight: 700;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.u-avatar.admin {
  background: #dc2626;
}

.u-avatar.viewer {
  background: var(--mini-metric);
}

.u-name {
  font-size: 15px;
  font-weight: 600;
  color: var(--mini-text);
}

.u-acct {
  font-size: 12px;
  color: var(--mini-muted);
}

.status-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--mini-metric);
  display: inline-block;
}

.status-dot.disabled {
  background: #9ca3af;
}

.rls-box {
  background: var(--mini-surface-subtle);
  border: 1px solid var(--mini-border);
  border-radius: calc(var(--mini-radius) * 0.55);
  padding: 9px 12px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.rls-lbl {
  font-size: 11px;
  font-weight: 600;
  color: var(--mini-muted);
}

.rls-all {
  font-size: 12px;
  font-weight: 500;
  color: var(--mini-metric);
}

.rls-none {
  font-size: 12px;
  color: var(--mini-muted);
}

.rls-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.rls-pill {
  font-size: 12px;
  padding: 2px 8px;
  border-radius: calc(var(--mini-radius) * 0.45);
  background: var(--mini-primary-soft);
  color: var(--mini-primary);
  font-weight: 500;
}

.rls-pill.cls-hide {
  background: rgba(239, 68, 68, 0.12);
  color: #dc2626;
}

.rls-pill.cls-mask {
  background: rgba(245, 158, 11, 0.14);
  color: #d97706;
}

.perm-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.perm-rule-line {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
}

.rule-badge {
  font-size: 11px;
  font-weight: 600;
  color: var(--mini-muted);
  width: 32px;
  flex-shrink: 0;
}

.code-pill {
  background: var(--mini-surface-subtle);
  border: 1px solid var(--mini-border);
  padding: 2px 8px;
  border-radius: 4px;
  font-size: 12px;
  color: var(--mini-text);
}

.card-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding-top: 10px;
  margin-top: auto;
  border-top: 1px dashed var(--mini-border);
}

.foot-meta {
  font-size: 12px;
  color: var(--mini-muted);
}

.card-actions {
  display: flex;
  align-items: center;
  gap: 4px;
  flex-wrap: wrap;
}

.empty-box {
  padding: 48px 20px;
}
</style>
