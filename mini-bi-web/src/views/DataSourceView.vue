<template>
  <div class="ds-page">
    <div class="mini-card toolbar">
      <div>
        <div class="page-title">数据源管理</div>
        <div class="page-sub">管理内置 DuckDB 分析库（支持直接导入 CSV 自动建表）及外部 JDBC 业务库</div>
      </div>
      <a-space>
        <a-button @click="csvModalVisible = true">上传 CSV 入 DuckDB</a-button>
        <a-button type="primary" @click="dsModalVisible = true">+ 新增外部数据源</a-button>
      </a-space>
    </div>

    <div class="mini-card content-card">
      <a-table :columns="dsColumns" :data="datasources" :pagination="false" :bordered="{ cell: true }" size="medium">
        <template #ds_type="{ record }">
          <a-tag :color="record.is_builtin ? 'arcoblue' : 'cyan'">{{ record.ds_type }}</a-tag>
        </template>
        <template #status="{ record }">
          <a-tag color="green" size="small">{{ record.is_builtin ? '内置就绪' : '已配置' }}</a-tag>
        </template>
        <template #actions="{ record }">
          <a-space>
            <a-link @click="openTablesDrawer(record)">查看物理表</a-link>
            <a-popconfirm
              v-if="!record.is_builtin"
              content="确认删除该外部数据源？"
              @ok="handleDeleteDs(record.ds_id)"
            >
              <a-link status="danger">删除</a-link>
            </a-popconfirm>
          </a-space>
        </template>
      </a-table>
    </div>

    <!-- 弹窗：上传 CSV 自动建表入 DuckDB -->
    <a-modal
      v-model:visible="csvModalVisible"
      title="上传 CSV 文件至内置 DuckDB"
      :ok-loading="uploading"
      ok-text="上传并自动建表"
      @ok="handleUploadCsv"
    >
      <a-form :model="csvForm" layout="vertical">
        <a-form-item label="目标物理表名（字母、数字与下划线）" required>
          <a-input v-model="csvForm.tableName" placeholder="例如：fact_trademark_2025" />
        </a-form-item>
        <a-form-item label="选择本地 CSV 文件（UTF-8）" required>
          <input type="file" accept=".csv,text/csv" @change="onFileSelected" />
        </a-form-item>
      </a-form>
    </a-modal>

    <!-- 弹窗：新增外部数据源 -->
    <a-modal
      v-model:visible="dsModalVisible"
      title="新增外部 JDBC 数据源"
      ok-text="保存数据源"
      @ok="handleSaveDs"
    >
      <a-form :model="dsForm" layout="vertical">
        <a-form-item label="数据源名称" required>
          <a-input v-model="dsForm.ds_name" placeholder="例如：商标业务 MySQL 库" />
        </a-form-item>
        <a-form-item label="数据库类型" required>
          <a-select v-model="dsForm.ds_type">
            <a-option value="mysql">MySQL</a-option>
            <a-option value="postgresql">PostgreSQL</a-option>
            <a-option value="clickhouse">ClickHouse</a-option>
            <a-option value="oracle">Oracle</a-option>
            <a-option value="h2">H2</a-option>
          </a-select>
        </a-form-item>
        <a-form-item label="JDBC URL" required>
          <a-input v-model="dsForm.jdbc_url" placeholder="jdbc:mysql://127.0.0.1:3306/db" />
        </a-form-item>
        <a-row :gutter="12">
          <a-col :span="12">
            <a-form-item label="用户名"><a-input v-model="dsForm.username" /></a-form-item>
          </a-col>
          <a-col :span="12">
            <a-form-item label="密码"><a-input-password v-model="dsForm.password" /></a-form-item>
          </a-col>
        </a-row>
        <a-button size="small" :loading="testingDs" @click="handleTestDs">测试连接</a-button>
      </a-form>
    </a-modal>

    <!-- 右侧抽屉：流畅查看数据源物理表及一键建模型 -->
    <a-drawer v-model:visible="tablesModalVisible" :title="`物理表列表 — ${activeDs?.ds_name || ''}`" :width="520" :footer="false">
      <a-list :data="activeTables" size="small">
        <template #item="{ item }">
          <a-list-item>
            <code style="background: #f2f5fa; padding: 2px 6px; border-radius: 4px">{{ item }}</code>
            <template #actions>
              <a-link @click="openPreview(item)">预览样本</a-link>
              <a-link @click="goCreateModelWithTable(item)">基于此表建模型</a-link>
            </template>
          </a-list-item>
        </template>
      </a-list>
    </a-drawer>

    <a-modal v-model:visible="previewVisible" :title="`样本数据预览（前 50 行）— ${previewTableName}`" width="880px" :footer="false">
      <a-table :columns="previewColumns" :data="previewRows" :pagination="false" size="small" :scroll="{ x: 800, y: 420 }" />
    </a-modal>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Message } from '@arco-design/web-vue'
import {
  deleteDataSource,
  listDataSources,
  listTables,
  previewTable,
  saveDataSource,
  testDataSource,
  uploadCsvToDuckDb,
  type DataSourceItem
} from '@/api/model'

const router = useRouter()
const datasources = ref<DataSourceItem[]>([])
const csvModalVisible = ref(false)
const dsModalVisible = ref(false)
const tablesModalVisible = ref(false)
const previewVisible = ref(false)

const uploading = ref(false)
const testingDs = ref(false)

const activeDs = ref<DataSourceItem | null>(null)
const activeTables = ref<string[]>([])
const previewTableName = ref('')
const previewColumns = ref<Array<{ title: string; dataIndex: string }>>([])
const previewRows = ref<Array<Record<string, unknown>>>([])

const csvForm = reactive<{ tableName: string; file: File | null }>({ tableName: '', file: null })
const dsForm = reactive({ ds_name: '', ds_type: 'mysql', jdbc_url: '', username: '', password: '' })

const dsColumns = [
  { title: '数据源名称', dataIndex: 'ds_name' },
  { title: '类型', slotName: 'ds_type', width: 110, align: 'center' as const },
  { title: '连接地址 (JDBC URL)', dataIndex: 'jdbc_url' },
  { title: '状态', slotName: 'status', width: 100, align: 'center' as const },
  { title: '操作', slotName: 'actions', width: 180, align: 'center' as const }
]

async function loadDataSources() {
  try {
    const res = await listDataSources()
    datasources.value = res.datasources
  } catch (e: unknown) {
    Message.error((e as Error).message)
  }
}

function onFileSelected(e: Event) {
  const input = e.target as HTMLInputElement
  csvForm.file = input.files?.[0] || null
  if (csvForm.file && !csvForm.tableName) {
    csvForm.tableName = csvForm.file.name.replace(/\.csv$/i, '').replace(/[^a-zA-Z0-9_]/g, '_')
  }
}

async function handleUploadCsv() {
  if (!csvForm.file || !csvForm.tableName) {
    Message.warning('请填写表名并选择 CSV 文件')
    return false
  }
  uploading.value = true
  try {
    const res = await uploadCsvToDuckDb(csvForm.file, csvForm.tableName)
    Message.success(`CSV 导入成功：表 ${res.imported.tableName}（共 ${res.imported.rowCount} 行）`)
    csvModalVisible.value = false
    csvForm.tableName = ''
    csvForm.file = null
    router.push({ path: '/models/new', query: { dsId: 'builtin_duckdb', table: res.imported.tableName } })
  } catch (e: unknown) {
    Message.error((e as Error).message)
    return false
  } finally {
    uploading.value = false
  }
}

async function handleTestDs() {
  testingDs.value = true
  try {
    const res = await testDataSource({ jdbc_url: dsForm.jdbc_url, username: dsForm.username, password: dsForm.password })
    Message.success(`连接成功：${res.result.productName}（${res.result.elapsedMs}ms）`)
  } catch (e: unknown) {
    Message.error((e as Error).message)
  } finally {
    testingDs.value = false
  }
}

async function handleSaveDs() {
  try {
    await saveDataSource({ ...dsForm })
    Message.success('数据源已保存')
    dsModalVisible.value = false
    Object.assign(dsForm, { ds_name: '', ds_type: 'mysql', jdbc_url: '', username: '', password: '' })
    await loadDataSources()
  } catch (e: unknown) {
    Message.error((e as Error).message)
    return false
  }
}

async function handleDeleteDs(dsId: string) {
  try {
    await deleteDataSource(dsId)
    Message.success('数据源已删除')
    await loadDataSources()
  } catch (e: unknown) {
    Message.error((e as Error).message)
  }
}

async function openTablesDrawer(ds: DataSourceItem) {
  activeDs.value = ds
  try {
    const res = await listTables(ds.ds_id)
    activeTables.value = res.tables
    tablesModalVisible.value = true
  } catch (e: unknown) {
    Message.error((e as Error).message)
  }
}

async function openPreview(tableName: string) {
  if (!activeDs.value) return
  previewTableName.value = tableName
  try {
    const res = await previewTable(activeDs.value.ds_id, tableName, 50)
    previewColumns.value = res.preview.columns.map((c) => ({ title: c, dataIndex: c }))
    previewRows.value = res.preview.rows
    previewVisible.value = true
  } catch (e: unknown) {
    Message.error((e as Error).message)
  }
}

function goCreateModelWithTable(tableName: string) {
  tablesModalVisible.value = false
  router.push({ path: '/models/new', query: { dsId: activeDs.value?.ds_id || 'builtin_duckdb', table: tableName } })
}

onMounted(loadDataSources)
</script>

<style scoped>
.ds-page {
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
  padding: 16px 20px;
}
</style>
