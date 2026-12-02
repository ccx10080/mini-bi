<template>
  <div class="ds-page">
    <!-- 顶部栏 -->
    <div class="mini-card toolbar">
      <div>
        <div class="section-title page-title">数据源管理</div>
        <div class="page-sub">管理内置 DuckDB 分析库（支持直接导入 CSV 自动建表）及外部 JDBC 业务库</div>
      </div>
      <a-space wrap size="small">
        <a-button size="small" type="secondary" @click="csvModalVisible = true">上传 CSV 入 DuckDB</a-button>
        <a-button size="small" type="primary" @click="dsModalVisible = true">+ 新增外部数据源</a-button>
      </a-space>
    </div>

    <!-- 数据源卡片网格 -->
    <a-spin :loading="loading" style="width: 100%; display: block; min-height: 180px">
      <div v-if="datasources.length > 0" class="ds-grid">
        <div
          v-for="ds in datasources"
          :key="ds.ds_id"
          class="mini-card ds-card"
          @click="openTablesDrawer(ds)"
        >
          <div class="ds-top">
            <span class="ds-type-badge" :class="{ builtin: ds.is_builtin }">
              {{ (ds.ds_type || 'jdbc').toUpperCase() }}
            </span>
            <span class="status-pill">
              <span class="status-dot" />
              {{ ds.is_builtin ? '内置就绪' : '已配置' }}
            </span>
          </div>

          <div class="ds-name">{{ ds.ds_name }}</div>

          <div class="ds-url-box" :title="ds.jdbc_url">
            {{ ds.jdbc_url }}
          </div>

          <div class="ds-footer" @click.stop>
            <span class="ds-id-txt">{{ ds.ds_id }}</span>
            <div class="ds-actions grid-card-actions">
              <a-button size="mini" type="primary" @click="openTablesDrawer(ds)">查看物理表</a-button>
              <a-popconfirm
                v-if="!ds.is_builtin"
                content="确认删除该外部数据源？"
                @ok="handleDeleteDs(ds.ds_id)"
              >
                <a-button size="mini" status="danger" type="text">删除</a-button>
              </a-popconfirm>
            </div>
          </div>
        </div>
      </div>

      <div v-else class="mini-card empty-box">
        <a-empty description="暂无数据源配置" />
      </div>
    </a-spin>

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

    <!-- 右侧抽屉：查看物理表及一键建模型 -->
    <a-drawer v-model:visible="tablesModalVisible" :title="`物理表列表 — ${activeDs?.ds_name || ''}`" :width="520" :footer="false">
      <div v-if="activeTables.length === 0" style="padding: 24px 0">
        <a-empty description="未检测到物理表" />
      </div>
      <div v-else class="drawer-table-list">
        <div v-for="tbl in activeTables" :key="tbl" class="drawer-table-item">
          <code class="code-pill">{{ tbl }}</code>
          <a-space size="mini">
            <a-button size="mini" type="secondary" @click="openPreview(tbl)">预览样本</a-button>
            <a-button size="mini" type="primary" @click="goCreateModelWithTable(tbl)">基于此表建模型</a-button>
          </a-space>
        </div>
      </div>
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
const loading = ref(false)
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

async function loadDataSources() {
  loading.value = true
  try {
    const res = await listDataSources()
    datasources.value = res.datasources
  } catch (e: unknown) {
    Message.error((e as Error).message)
  } finally {
    loading.value = false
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

.ds-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(340px, 1fr));
  gap: 14px;
}

.ds-card {
  padding: 16px 18px;
  cursor: pointer;
  display: flex;
  flex-direction: column;
  gap: 10px;
  transition: border-color 0.16s, box-shadow 0.16s, transform 0.16s;
}

.ds-card:hover {
  border-color: var(--mini-primary);
  box-shadow: var(--mini-shadow-md);
  transform: translateY(-2px);
}

.ds-card:hover .grid-card-actions {
  opacity: 1;
}

.ds-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.ds-type-badge {
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.4px;
  padding: 2px 8px;
  border-radius: calc(var(--mini-radius) * 0.5);
  background: var(--mini-surface-subtle);
  border: 1px solid var(--mini-border);
  color: var(--mini-text);
}

.ds-type-badge.builtin {
  background: var(--mini-primary-soft);
  border-color: transparent;
  color: var(--mini-primary);
}

.status-pill {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 12px;
  color: var(--mini-metric);
  background: var(--mini-metric-soft);
  padding: 2px 8px;
  border-radius: 999px;
}

.status-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--mini-metric);
}

.ds-name {
  font-size: 16px;
  font-weight: 600;
  color: var(--mini-text);
}

.ds-url-box {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 12px;
  color: var(--mini-muted);
  background: var(--mini-surface-subtle);
  border: 1px solid var(--mini-border);
  border-radius: calc(var(--mini-radius) * 0.45);
  padding: 6px 10px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.ds-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding-top: 10px;
  margin-top: auto;
  border-top: 1px dashed var(--mini-border);
}

.ds-id-txt {
  font-size: 11px;
  color: var(--mini-muted);
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}

.ds-actions {
  display: flex;
  align-items: center;
  gap: 6px;
}

.drawer-table-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.drawer-table-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 10px 12px;
  border-radius: calc(var(--mini-radius) * 0.55);
  background: var(--mini-surface-subtle);
  border: 1px solid var(--mini-border);
}

.code-pill {
  background: var(--mini-card-bg);
  border: 1px solid var(--mini-border);
  padding: 2px 8px;
  border-radius: 4px;
  font-size: 12px;
  color: var(--mini-text);
}

.empty-box {
  padding: 48px 20px;
}
</style>
