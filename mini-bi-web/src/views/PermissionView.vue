<template>
  <div class="perm-page">
    <div class="mini-card toolbar">
      <div>
        <div class="page-title">用户与行级数据权限管理（RBAC + RLS）</div>
        <div class="page-sub">管理登录账号角色，并为非管理员配置精确到模型维度字段的行级可见范围（修改后即时清空查询缓存生效）</div>
      </div>
      <a-space>
        <a-button v-if="activeTab === 'users'" type="primary" @click="openUserModal()">+ 新建用户</a-button>
        <a-button v-else type="primary" @click="openPermModal()">+ 新增行级权限规则</a-button>
      </a-space>
    </div>

    <div class="mini-card content-card">
      <a-tabs v-model:active-key="activeTab">
        <a-tab-pane key="users" title="用户管理">
          <a-table :columns="userCols" :data="users" :loading="loading" :pagination="false" :bordered="{ cell: true }">
            <template #role="{ record }">
              <a-tag :color="roleColor(record.role)" size="small">{{ record.role }}</a-tag>
            </template>
            <template #rls="{ record }">
              <a-tag v-if="record.role === 'ADMIN'" color="green" size="small">全量数据</a-tag>
              <a-space v-else-if="userPermsMap[record.user_id]?.length" wrap size="mini">
                <a-tag v-for="p in userPermsMap[record.user_id]" :key="p.perm_id" color="arcoblue" size="small">
                  {{ p.col_name }} ∈ [{{ p.allowed_values }}]
                </a-tag>
              </a-space>
              <span v-else style="font-size: 12px; color: #86909c">未配置限制</span>
            </template>
            <template #enabled="{ record }">
              <a-tag :color="record.enabled ? 'green' : 'gray'" size="small">
                {{ record.enabled ? '启用' : '禁用' }}
              </a-tag>
            </template>
            <template #actions="{ record }">
              <a-space>
                <a-link @click="openUserModal(record)">编辑</a-link>
                <a-popconfirm
                  v-if="record.user_id !== 'u_admin'"
                  content="确认删除该用户及其所有行级权限？"
                  @ok="handleDeleteUser(record.user_id)"
                >
                  <a-link status="danger">删除</a-link>
                </a-popconfirm>
              </a-space>
            </template>
          </a-table>
        </a-tab-pane>

        <a-tab-pane key="perms" title="行级数据权限 (RLS)">
          <a-table :columns="permCols" :data="permissions" :loading="loading" :pagination="false" :bordered="{ cell: true }">
            <template #user="{ record }">
              <span>{{ record.display_name || record.user_id }} ({{ record.username || '-' }})</span>
            </template>
            <template #col_name="{ record }">
              <code class="tbl-code">{{ record.col_name }}</code>
            </template>
            <template #allowed_values="{ record }">
              <a-space wrap size="mini">
                <a-tag v-for="v in splitVals(record.allowed_values)" :key="v" color="arcoblue" size="small">
                  {{ v }}
                </a-tag>
              </a-space>
            </template>
            <template #actions="{ record }">
              <a-space>
                <a-link @click="openPermModal(record)">编辑</a-link>
                <a-popconfirm content="确认删除该行级权限规则？" @ok="handleDeletePerm(record.perm_id)">
                  <a-link status="danger">删除</a-link>
                </a-popconfirm>
              </a-space>
            </template>
          </a-table>
        </a-tab-pane>
      </a-tabs>
    </div>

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
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { Message } from '@arco-design/web-vue'
import {
  deletePermission,
  deleteUser,
  listPermissions,
  listUsers,
  savePermission,
  saveUser,
  type RowPermissionRecord,
  type UserRecord
} from '@/api/auth'
import { getModel, listModels, type SemanticField } from '@/api/model'

const activeTab = ref<'users' | 'perms'>('users')
const loading = ref(false)
const users = ref<UserRecord[]>([])
const permissions = ref<RowPermissionRecord[]>([])
const models = ref<Array<Record<string, string>>>([])
const modelDimOptions = ref<SemanticField[]>([])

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

const nonAdminUsers = computed(() => users.value.filter((u) => u.role !== 'ADMIN'))

const userPermsMap = computed(() => {
  const m: Record<string, RowPermissionRecord[]> = {}
  for (const p of permissions.value) {
    if (!m[p.user_id]) m[p.user_id] = []
    m[p.user_id].push(p)
  }
  return m
})

const userCols = [
  { title: '用户名', dataIndex: 'username', width: 130 },
  { title: '显示名称', dataIndex: 'display_name', width: 140 },
  { title: '角色', slotName: 'role', width: 100, align: 'center' as const },
  { title: '生效行级权限 (RLS)', slotName: 'rls' },
  { title: '状态', slotName: 'enabled', width: 85, align: 'center' as const },
  { title: '操作', slotName: 'actions', width: 120, align: 'center' as const }
]

const permCols = [
  { title: '目标用户', slotName: 'user', width: 210 },
  { title: '语义模型 ID', dataIndex: 'dset_id', width: 170 },
  { title: '受控维度字段', slotName: 'col_name', width: 140 },
  { title: '允许访问值列表', slotName: 'allowed_values' },
  { title: '操作', slotName: 'actions', width: 130, align: 'center' as const }
]

function roleColor(role: string) {
  if (role === 'ADMIN') return 'red'
  if (role === 'ANALYST') return 'arcoblue'
  return 'green'
}

function splitVals(raw: string) {
  return (raw || '').split(/[,，]/).map((s) => s.trim()).filter(Boolean)
}

async function loadAll() {
  loading.value = true
  try {
    const [uRes, pRes, mRes] = await Promise.all([listUsers(), listPermissions(), listModels()])
    users.value = uRes.users
    permissions.value = pRes.permissions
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
    Message.success('规则已删除')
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
  gap: 16px;
}

.toolbar {
  padding: 16px 20px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
}

.page-title {
  font-size: 16px;
  font-weight: 600;
}

.page-sub {
  font-size: 12px;
  color: var(--mini-muted);
  margin-top: 4px;
}

.content-card {
  padding: 14px 20px 20px;
}

.tbl-code {
  background: #f2f5fa;
  padding: 2px 6px;
  border-radius: 4px;
  font-size: 12px;
}
</style>
