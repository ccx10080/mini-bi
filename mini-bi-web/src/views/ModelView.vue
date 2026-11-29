<template>
  <div class="model-layout">
    <!-- 左侧：数据源 + 语义模型列表（全真实接口驱动） -->
    <aside class="mini-card left-list">
      <div class="panel-title">数据源与语义模型</div>
      <a-space direction="vertical" fill style="margin-bottom: 14px">
        <a-button type="primary" long size="small" @click="openNewModel">+ 新建语义模型</a-button>
        <a-button long size="small" @click="csvModalVisible = true">上传 CSV 入 DuckDB</a-button>
        <a-button long size="small" @click="dsModalVisible = true">+ 新增外部数据源</a-button>
      </a-space>

      <div class="group-label">已接入数据源（{{ datasources.length }}）</div>
      <div v-for="ds in datasources" :key="ds.ds_id" class="ds-item">
        <div class="ds-info">
          <span class="ds-dot" />
          <span class="ds-name" :title="ds.jdbc_url">{{ ds.ds_name }}</span>
          <a-tag size="small" color="arcoblue">{{ ds.ds_type }}</a-tag>
        </div>
        <a-popconfirm
          v-if="!ds.is_builtin"
          content="确认删除该外部数据源？"
          @ok="handleDeleteDs(ds.ds_id)"
        >
          <a-link status="danger" style="font-size: 12px">删除</a-link>
        </a-popconfirm>
      </div>

      <a-divider style="margin: 12px 0" />

      <div class="group-label">语义模型列表（{{ models.length }}）</div>
      <div
        v-for="m in models"
        :key="m.dset_id"
        class="model-item"
        :class="{ active: m.dset_id === currentModel.dset_id }"
        @click="selectModel(m.dset_id)"
      >
        <div class="model-item-name">{{ m.dset_name }}</div>
        <div class="model-item-sub">{{ m.master_table }}</div>
      </div>
    </aside>

    <!-- 右侧：语义模型编辑器 -->
    <section class="mini-card right-detail">
      <div class="detail-header">
        <a-space>
          <a-input
            v-model="currentModel.dset_name"
            placeholder="请输入语义模型名称"
            style="width: 260px"
            size="small"
          />
          <a-tag color="arcoblue" size="small">{{ currentModel.ds_type || 'duckdb' }}</a-tag>
        </a-space>
        <a-space>
          <a-button size="small" :disabled="!currentModel.master_table" @click="openPreview">
            预览主表样本
          </a-button>
          <a-popconfirm
            v-if="currentModel.dset_id"
            content="确认删除当前语义模型？"
            @ok="handleDeleteModel"
          >
            <a-button size="small" status="danger">删除模型</a-button>
          </a-popconfirm>
          <a-button type="primary" size="small" :loading="saving" @click="handleSaveModel">
            保存模型
          </a-button>
        </a-space>
      </div>

      <!-- 数据源与主表选择 + 自动探测字段 -->
      <div class="config-strip">
        <a-space wrap size="medium">
          <span class="strip-label">数据源：</span>
          <a-select
            v-model="currentModel.ds_id"
            size="small"
            style="width: 190px"
            @change="onDataSourceChange"
          >
            <a-option v-for="ds in datasources" :key="ds.ds_id" :value="ds.ds_id">
              {{ ds.ds_name }}
            </a-option>
          </a-select>

          <span class="strip-label">事实主表：</span>
          <a-select
            v-model="currentModel.master_table"
            size="small"
            style="width: 190px"
            placeholder="选择物理表"
          >
            <a-option v-for="t in availableTables" :key="t" :value="t">{{ t }}</a-option>
          </a-select>

          <a-button
            size="small"
            type="outline"
            :loading="probing"
            :disabled="!currentModel.master_table"
            @click="probeMasterColumns"
          >
            自动探测字段
          </a-button>
        </a-space>
      </div>

      <!-- 星型表关联配置（JOIN） -->
      <div class="joins-box">
        <div class="sub-header">
          <span class="sub-title">星型表关联（JOIN）</span>
          <a-button size="mini" type="outline" @click="addJoin">+ 添加关联维表</a-button>
        </div>
        <div v-if="currentModel.joins.length === 0" class="empty-tip">
          当前为单表模型；如需关联维表（如大区表、分类表），可点击右上角添加。
        </div>
        <div v-for="(j, idx) in currentModel.joins" :key="idx" class="join-row">
          <a-select v-model="j.jtype" size="small" style="width: 100px">
            <a-option value="left">LEFT JOIN</a-option>
            <a-option value="inner">INNER JOIN</a-option>
            <a-option value="right">RIGHT JOIN</a-option>
          </a-select>
          <a-select v-model="j.ref" size="small" style="width: 160px" placeholder="选择维表">
            <a-option v-for="t in availableTables" :key="t" :value="t">{{ t }}</a-option>
          </a-select>
          <span class="join-on">ON 主表.</span>
          <a-input v-model="j.col" size="small" style="width: 120px" placeholder="主表关联列" />
          <span class="join-on">= 维表.</span>
          <a-input v-model="j.refKey" size="small" style="width: 120px" placeholder="维表主键列" />
          <a-button size="mini" status="danger" type="text" @click="currentModel.joins.splice(idx, 1)">
            移除
          </a-button>
        </div>
      </div>

      <!-- 语义字段内联编辑表 -->
      <div class="sub-header" style="margin-top: 14px">
        <span class="sub-title">语义字段配置（共 {{ currentModel.fields.length }} 个字段）</span>
      </div>

      <a-table
        :columns="fieldColumns"
        :data="currentModel.fields"
        :pagination="false"
        size="small"
        :bordered="{ cell: true }"
        :scroll="{ x: 960 }"
      >
        <template #label="{ record }">
          <a-input v-model="record.label" size="mini" />
        </template>
        <template #semanticType="{ record }">
          <a-select v-model="record.semanticType" size="mini" style="width: 84px">
            <a-option value="dimension">维度</a-option>
            <a-option value="metric">指标</a-option>
          </a-select>
        </template>
        <template #dimType="{ record }">
          <a-select
            v-if="record.semanticType === 'dimension'"
            v-model="record.dimType"
            size="mini"
            style="width: 88px"
          >
            <a-option value="frd">普通</a-option>
            <a-option value="month">月份</a-option>
            <a-option value="day">日期</a-option>
            <a-option value="quarter">季度</a-option>
            <a-option value="year">年份</a-option>
          </a-select>
          <span v-else style="color: #86909c">-</span>
        </template>
        <template #aggre="{ record }">
          <a-select
            v-if="record.semanticType === 'metric'"
            v-model="record.aggre"
            size="mini"
            style="width: 84px"
          >
            <a-option value="sum">SUM</a-option>
            <a-option value="avg">AVG</a-option>
            <a-option value="count">COUNT</a-option>
            <a-option value="max">MAX</a-option>
            <a-option value="min">MIN</a-option>
          </a-select>
          <span v-else style="color: #86909c">-</span>
        </template>
        <template #format="{ record }">
          <a-space v-if="record.semanticType === 'metric'" size="mini">
            <a-input v-model="record.formatPattern" size="mini" style="width: 88px" placeholder="#,##0.00" />
            <a-input v-model="record.unit" size="mini" style="width: 52px" placeholder="单位" />
          </a-space>
          <a-input
            v-else
            v-model="record.dateFormat"
            size="mini"
            style="width: 110px"
            placeholder="日期格式如 yyyyMM"
          />
        </template>
        <template #enabled="{ record }">
          <a-switch v-model="record.enabled" size="small" />
        </template>
      </a-table>
    </section>

    <!-- 弹窗 1：上传 CSV 自动建表入 DuckDB -->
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

    <!-- 弹窗 2：新增外部 JDBC 数据源 -->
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
            <a-form-item label="用户名">
              <a-input v-model="dsForm.username" />
            </a-form-item>
          </a-col>
          <a-col :span="12">
            <a-form-item label="密码">
              <a-input-password v-model="dsForm.password" />
            </a-form-item>
          </a-col>
        </a-row>
        <a-button size="small" :loading="testingDs" @click="handleTestDs">测试连接</a-button>
      </a-form>
    </a-modal>

    <!-- 弹窗 3：真实表样本数据预览 -->
    <a-modal v-model:visible="previewVisible" title="物理表样本数据预览（前 50 行）" width="880px" :footer="false">
      <a-table
        :columns="previewColumns"
        :data="previewRows"
        :pagination="false"
        size="small"
        :scroll="{ x: 800, y: 420 }"
      />
    </a-modal>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { Message } from '@arco-design/web-vue'
import {
  createModel,
  deleteDataSource,
  deleteModel,
  getModel,
  listDataSources,
  listModels,
  listTableColumns,
  listTables,
  previewTable,
  saveDataSource,
  testDataSource,
  updateModel,
  uploadCsvToDuckDb,
  type DataSourceItem,
  type SemanticModel
} from '@/api/model'

const datasources = ref<DataSourceItem[]>([])
const models = ref<Array<Record<string, string>>>([])
const availableTables = ref<string[]>([])

const saving = ref(false)
const probing = ref(false)
const uploading = ref(false)
const testingDs = ref(false)

const csvModalVisible = ref(false)
const dsModalVisible = ref(false)
const previewVisible = ref(false)

const previewColumns = ref<Array<{ title: string; dataIndex: string }>>([])
const previewRows = ref<Array<Record<string, unknown>>>([])

const csvForm = reactive<{ tableName: string; file: File | null }>({ tableName: '', file: null })
const dsForm = reactive({ ds_name: '', ds_type: 'mysql', jdbc_url: '', username: '', password: '' })

const currentModel = reactive<SemanticModel>({
  dset_id: '',
  dset_name: '',
  ds_id: 'builtin_duckdb',
  ds_type: 'duckdb',
  master_table: '',
  joins: [],
  fields: []
})

const fieldColumns = [
  { title: '物理字段', dataIndex: 'colName', width: 130 },
  { title: '中文名称', slotName: 'label', width: 140 },
  { title: '语义类型', slotName: 'semanticType', width: 105 },
  { title: '维度粒度', slotName: 'dimType', width: 105 },
  { title: '默认聚合', slotName: 'aggre', width: 100 },
  { title: '格式 / 单位', slotName: 'format', width: 170 },
  { title: '启用', slotName: 'enabled', width: 70, align: 'center' as const }
]

async function refreshAll() {
  try {
    const [dsRes, mRes] = await Promise.all([listDataSources(), listModels()])
    datasources.value = dsRes.datasources
    models.value = mRes.models
    if (models.value.length > 0 && !currentModel.dset_id) {
      await selectModel(models.value[0].dset_id)
    } else {
      await loadTablesForDs(currentModel.ds_id)
    }
  } catch (e: unknown) {
    Message.error((e as Error).message || '加载数据源与模型失败')
  }
}

async function selectModel(modelId: string) {
  try {
    const res = await getModel(modelId)
    Object.assign(currentModel, res.model)
    await loadTablesForDs(currentModel.ds_id)
  } catch (e: unknown) {
    Message.error((e as Error).message || '加载模型详情失败')
  }
}

function openNewModel() {
  Object.assign(currentModel, {
    dset_id: '',
    dset_name: '新建语义模型',
    ds_id: 'builtin_duckdb',
    ds_type: 'duckdb',
    master_table: availableTables.value[0] || '',
    joins: [],
    fields: []
  })
}

async function loadTablesForDs(dsId: string) {
  try {
    const res = await listTables(dsId)
    availableTables.value = res.tables
  } catch (e: unknown) {
    availableTables.value = []
    Message.warning('读取表列表失败：' + (e as Error).message)
  }
}

async function onDataSourceChange(val: unknown) {
  const dsId = String(val)
  const ds = datasources.value.find((d) => d.ds_id === dsId)
  currentModel.ds_type = ds?.ds_type || 'duckdb'
  currentModel.master_table = ''
  await loadTablesForDs(dsId)
}

async function probeMasterColumns() {
  if (!currentModel.master_table) return
  probing.value = true
  try {
    const res = await listTableColumns(currentModel.ds_id, currentModel.master_table)
    currentModel.fields = res.columns.map((c) => ({ ...c, tableName: currentModel.master_table }))
    Message.success(`已自动探测 ${currentModel.fields.length} 个字段`)
  } catch (e: unknown) {
    Message.error((e as Error).message)
  } finally {
    probing.value = false
  }
}

function addJoin() {
  currentModel.joins.push({ jtype: 'left', ref: '', col: '', refKey: '' })
}

async function handleSaveModel() {
  saving.value = true
  try {
    const res = currentModel.dset_id
      ? await updateModel(currentModel.dset_id, { ...currentModel })
      : await createModel({ ...currentModel })
    Object.assign(currentModel, res.model)
    Message.success('语义模型已持久化到 H2 元数据库')
    const mRes = await listModels()
    models.value = mRes.models
  } catch (e: unknown) {
    Message.error((e as Error).message)
  } finally {
    saving.value = false
  }
}

async function handleDeleteModel() {
  if (!currentModel.dset_id) return
  try {
    await deleteModel(currentModel.dset_id)
    Message.success('模型已删除')
    currentModel.dset_id = ''
    await refreshAll()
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
    Message.success(`已导入表 ${res.imported.tableName}（共 ${res.imported.rowCount} 行）`)
    csvModalVisible.value = false
    await loadTablesForDs('builtin_duckdb')
    // 自动切到新建模型并填入刚导入的表和字段
    Object.assign(currentModel, {
      dset_id: '',
      dset_name: res.imported.tableName + ' 分析模型',
      ds_id: 'builtin_duckdb',
      ds_type: 'duckdb',
      master_table: res.imported.tableName,
      joins: [],
      fields: res.imported.columns.map((c) => ({ ...c, tableName: res.imported.tableName }))
    })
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
    const res = await testDataSource({
      jdbc_url: dsForm.jdbc_url,
      username: dsForm.username,
      password: dsForm.password
    })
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
    const dsRes = await listDataSources()
    datasources.value = dsRes.datasources
  } catch (e: unknown) {
    Message.error((e as Error).message)
    return false
  }
}

async function handleDeleteDs(dsId: string) {
  try {
    await deleteDataSource(dsId)
    Message.success('数据源已删除')
    const dsRes = await listDataSources()
    datasources.value = dsRes.datasources
  } catch (e: unknown) {
    Message.error((e as Error).message)
  }
}

async function openPreview() {
  try {
    const res = await previewTable(currentModel.ds_id, currentModel.master_table, 50)
    previewColumns.value = res.preview.columns.map((c) => ({ title: c, dataIndex: c }))
    previewRows.value = res.preview.rows
    previewVisible.value = true
  } catch (e: unknown) {
    Message.error((e as Error).message)
  }
}

onMounted(() => {
  refreshAll()
})
</script>

<style scoped>
.model-layout {
  display: grid;
  grid-template-columns: 276px minmax(0, 1fr);
  gap: 16px;
  align-items: start;
}

.left-list {
  padding: 16px;
}

.panel-title {
  font-size: 14px;
  font-weight: 600;
  margin-bottom: 12px;
}

.group-label {
  font-size: 12px;
  color: var(--mini-muted);
  margin-bottom: 8px;
}

.ds-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 6px 8px;
  border-radius: 4px;
  background: #f7f8fa;
  margin-bottom: 6px;
  font-size: 13px;
}

.ds-info {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.ds-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #00b42a;
  flex-shrink: 0;
}

.ds-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.model-item {
  padding: 8px 10px;
  border-radius: 4px;
  cursor: pointer;
  margin-bottom: 4px;
  border: 1px solid transparent;
}

.model-item:hover {
  background: #f7f8fa;
}

.model-item.active {
  background: #e8f3ff;
  border-color: #bedaff;
  color: #165dff;
}

.model-item-name {
  font-size: 13px;
  font-weight: 500;
}

.model-item-sub {
  font-size: 11px;
  color: var(--mini-muted);
  margin-top: 2px;
}

.right-detail {
  padding: 16px 20px 20px;
}

.detail-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 14px;
  gap: 12px;
}

.config-strip {
  background: #f7f8fa;
  border: 1px solid var(--mini-border);
  border-radius: 6px;
  padding: 10px 14px;
  margin-bottom: 14px;
}

.strip-label {
  font-size: 13px;
  color: var(--mini-muted);
}

.joins-box {
  border: 1px solid var(--mini-border);
  border-radius: 6px;
  padding: 12px 14px;
  background: #fafbfc;
}

.sub-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 10px;
}

.sub-title {
  font-size: 13px;
  font-weight: 600;
}

.empty-tip {
  font-size: 12px;
  color: var(--mini-muted);
}

.join-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-bottom: 8px;
}

.join-on {
  font-size: 12px;
  color: var(--mini-muted);
}
</style>
