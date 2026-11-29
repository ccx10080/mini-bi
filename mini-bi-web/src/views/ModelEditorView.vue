<template>
  <div class="editor-page">
    <!-- 顶部面包屑与操作栏 -->
    <div class="mini-card editor-header">
      <div class="header-left">
        <a-breadcrumb>
          <a-breadcrumb-item>
            <a-link @click="router.push('/models')">数据模型</a-link>
          </a-breadcrumb-item>
          <a-breadcrumb-item>{{ currentModel.dset_id ? '编辑模型' : '新建模型' }}</a-breadcrumb-item>
        </a-breadcrumb>
        <a-input
          v-model="currentModel.dset_name"
          placeholder="请输入语义模型名称"
          size="small"
          style="width: 260px; margin-left: 12px"
        />
        <a-select
          v-model="currentModel.ds_id"
          size="small"
          style="width: 185px; margin-left: 8px"
          @change="onDataSourceChange"
        >
          <a-option v-for="ds in datasources" :key="ds.ds_id" :value="ds.ds_id">
            {{ ds.ds_name }}
          </a-option>
        </a-select>
      </div>

      <a-space>
        <a-button size="small" @click="router.push('/models')">返回列表</a-button>
        <a-button size="small" :disabled="!currentModel.master_table" @click="openPreview(currentModel.master_table)">
          预览主表样本
        </a-button>
        <a-button type="primary" size="small" :loading="saving" @click="handleSaveModel">
          保存模型
        </a-button>
      </a-space>
    </div>

    <!-- 可视化星型模型画布（事实主表 -> SVG 曲线 -> 关联维表卡片） -->
    <div class="mini-card star-card">
      <div class="section-hdr">
        <div>
          <span class="section-title">星型模型关系图</span>
          <span class="section-hint">选择维表时自动探测字段并智能推断关联键，点击连线或维表卡片可修改关联条件</span>
        </div>
        <a-space>
          <a-button
            size="small"
            type="outline"
            :loading="probing"
            :disabled="!currentModel.master_table"
            @click="probeMasterColumns(true)"
          >
            重新探测主表字段
          </a-button>
          <a-button size="small" type="primary" :disabled="!currentModel.master_table" @click="openAddJoinModal">
            + 关联维表
          </a-button>
        </a-space>
      </div>

      <div class="star-canvas">
        <!-- 左侧：事实主表节点 -->
        <div class="fact-node">
          <div class="node-badge">FACT · 事实主表</div>
          <a-select
            v-model="currentModel.master_table"
            size="small"
            placeholder="请选择事实主表"
            style="width: 100%; margin: 8px 0"
            allow-search
            @change="onMasterTableChange"
          >
            <a-option v-for="t in availableTables" :key="t" :value="t">{{ t }}</a-option>
          </a-select>
          <div class="node-meta">
            <span>字段数：{{ masterColumns.length }}</span>
            <a-link v-if="currentModel.master_table" style="font-size: 12px" @click="openPreview(currentModel.master_table)">
              预览
            </a-link>
          </div>
          <div class="node-cols-preview">
            <span v-for="c in masterColumns.slice(0, 6)" :key="c.colName" class="mini-col-tag">
              {{ c.colName }}
            </span>
            <span v-if="masterColumns.length > 6" class="mini-col-more">+{{ masterColumns.length - 6 }}</span>
          </div>
        </div>

        <!-- 中间：动态 SVG 贝塞尔连线 + 关联条件胶囊 -->
        <div class="star-connectors">
          <svg
            v-if="currentModel.joins.length > 0"
            class="connector-svg"
            :viewBox="`0 0 220 ${svgHeight}`"
            :style="{ height: svgHeight + 'px' }"
          >
            <defs>
              <marker id="star-arrow" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto">
                <path d="M 1 1.5 L 8 5 L 1 8.5" fill="none" stroke="#165dff" stroke-width="1.6" stroke-linecap="round" />
              </marker>
            </defs>
            <g v-for="(j, idx) in currentModel.joins" :key="idx">
              <path
                :d="curvePath(idx)"
                fill="none"
                stroke="#94bfff"
                stroke-width="2"
                marker-end="url(#star-arrow)"
              />
            </g>
          </svg>
          <div v-else class="no-join-connector">
            <span>单表模式（暂无关联维表）</span>
          </div>
        </div>

        <!-- 右侧：维表节点列表 + 虚线新增卡 -->
        <div class="dim-nodes">
          <div v-for="(j, idx) in currentModel.joins" :key="idx" class="dim-node">
            <div class="dim-node-top">
              <a-tag color="arcoblue" size="small">{{ (j.jtype || 'left').toUpperCase() }} JOIN</a-tag>
              <a-space size="mini">
                <a-link style="font-size: 12px" @click="openEditJoinModal(idx)">编辑</a-link>
                <a-link status="danger" style="font-size: 12px" @click="removeJoin(idx)">移除</a-link>
              </a-space>
            </div>
            <div class="dim-node-name">{{ j.ref }}</div>
            <div class="dim-join-cond">
              <code>{{ currentModel.master_table }}.{{ j.col }}</code>
              <span>=</span>
              <code>{{ j.ref }}.{{ j.refKey }}</code>
            </div>
          </div>

          <div
            v-if="currentModel.master_table"
            class="dim-node-add"
            @click="openAddJoinModal"
          >
            + 点击关联新维表（自动推断关联键）
          </div>
        </div>
      </div>
    </div>

    <!-- 底部：全宽语义字段配置表 -->
    <div class="mini-card fields-card">
      <div class="section-hdr">
        <div>
          <span class="section-title">语义字段配置</span>
          <span class="section-hint">共 {{ currentModel.fields.length }} 个字段，配置维度粒度、默认聚合与显示格式</span>
        </div>
        <a-input-search v-model="fieldKeyword" placeholder="筛选字段..." size="small" style="width: 220px" allow-clear />
      </div>

      <a-table
        :columns="fieldColumns"
        :data="filteredFields"
        :pagination="false"
        size="small"
        :bordered="{ cell: true }"
        :scroll="{ x: 1020 }"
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
        <template #codeTable="{ record }">
          <a-tag v-if="record.codeTableName" color="arcoblue" size="small">
            {{ record.codeTableName }}.{{ record.codeNameCol || record.codeKeyCol }}
          </a-tag>
          <span v-else style="color: #86909c">-</span>
        </template>
        <template #enabled="{ record }">
          <a-switch v-model="record.enabled" size="small" />
        </template>
      </a-table>
    </div>

    <!-- 弹窗：智能维表关联配置（下拉选字段 + 自动推断关联键） -->
    <a-modal
      v-model:visible="joinModalVisible"
      :title="editingJoinIdx === -1 ? '添加关联维表' : '编辑维表关联'"
      ok-text="确定关联"
      @ok="confirmJoin"
    >
      <a-form :model="joinForm" layout="vertical">
        <a-row :gutter="12">
          <a-col :span="9">
            <a-form-item label="关联方式" required>
              <a-select v-model="joinForm.jtype">
                <a-option value="left">LEFT JOIN</a-option>
                <a-option value="inner">INNER JOIN</a-option>
                <a-option value="right">RIGHT JOIN</a-option>
              </a-select>
            </a-form-item>
          </a-col>
          <a-col :span="15">
            <a-form-item label="选择关联维表" required>
              <a-select
                v-model="joinForm.ref"
                placeholder="选择维表后自动探测字段"
                allow-search
                @change="onJoinRefTableChange"
              >
                <a-option v-for="t in refTableOptions" :key="t" :value="t">{{ t }}</a-option>
              </a-select>
            </a-form-item>
          </a-col>
        </a-row>

        <a-alert v-if="inferredTip" type="success" style="margin-bottom: 12px">
          {{ inferredTip }}
        </a-alert>

        <a-row :gutter="12">
          <a-col :span="12">
            <a-form-item :label="`主表（${currentModel.master_table}）关联字段`" required>
              <a-select v-model="joinForm.col" placeholder="下拉选择主表字段" allow-search>
                <a-option v-for="c in masterColumns" :key="c.colName" :value="c.colName">
                  {{ c.colName }} ({{ c.dataType || 'col' }})
                </a-option>
              </a-select>
            </a-form-item>
          </a-col>
          <a-col :span="12">
            <a-form-item :label="`维表（${joinForm.ref || '未选'}）主键字段`" required>
              <a-select
                v-model="joinForm.refKey"
                placeholder="下拉选择维表字段"
                :loading="loadingRefCols"
                allow-search
              >
                <a-option v-for="c in currentRefColumns" :key="c.colName" :value="c.colName">
                  {{ c.colName }} ({{ c.dataType || 'col' }})
                </a-option>
              </a-select>
            </a-form-item>
          </a-col>
        </a-row>

        <a-form-item label="维表展示名称字段（可选，用于在交叉表直接显示中文名）">
          <a-select v-model="joinForm.refNameCol" placeholder="自动识别 *_name 字段" allow-clear allow-search>
            <a-option v-for="c in currentRefColumns" :key="c.colName" :value="c.colName">
              {{ c.colName }}
            </a-option>
          </a-select>
        </a-form-item>
      </a-form>
    </a-modal>

    <!-- 弹窗：样本数据预览 -->
    <a-modal v-model:visible="previewVisible" :title="`样本数据预览（前 50 行）— ${previewTableName}`" width="880px" :footer="false">
      <a-table :columns="previewColumns" :data="previewRows" :pagination="false" size="small" :scroll="{ x: 800, y: 420 }" />
    </a-modal>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Message } from '@arco-design/web-vue'
import {
  createModel,
  getModel,
  listDataSources,
  listTableColumns,
  listTables,
  previewTable,
  updateModel,
  type DataSourceItem,
  type SemanticField,
  type SemanticModel
} from '@/api/model'

const route = useRoute()
const router = useRouter()

const datasources = ref<DataSourceItem[]>([])
const availableTables = ref<string[]>([])
const masterColumns = ref<SemanticField[]>([])
const currentRefColumns = ref<SemanticField[]>([])

const saving = ref(false)
const probing = ref(false)
const loadingRefCols = ref(false)
const fieldKeyword = ref('')

const joinModalVisible = ref(false)
const editingJoinIdx = ref(-1)
const inferredTip = ref('')
const joinForm = reactive({ jtype: 'left', ref: '', col: '', refKey: '', refNameCol: '' })

const previewVisible = ref(false)
const previewTableName = ref('')
const previewColumns = ref<Array<{ title: string; dataIndex: string }>>([])
const previewRows = ref<Array<Record<string, unknown>>>([])

const currentModel = reactive<SemanticModel>({
  dset_id: '',
  dset_name: '新建数据模型',
  ds_id: 'builtin_duckdb',
  ds_type: 'duckdb',
  master_table: '',
  joins: [],
  fields: []
})

const fieldColumns = [
  { title: '物理字段', dataIndex: 'colName', width: 130 },
  { title: '中文名称', slotName: 'label', width: 135 },
  { title: '语义类型', slotName: 'semanticType', width: 100 },
  { title: '维度粒度', slotName: 'dimType', width: 100 },
  { title: '默认聚合', slotName: 'aggre', width: 95 },
  { title: '格式 / 单位', slotName: 'format', width: 160 },
  { title: '关联维表展示', slotName: 'codeTable', width: 170 },
  { title: '启用', slotName: 'enabled', width: 70, align: 'center' as const }
]

const filteredFields = computed(() => {
  const kw = fieldKeyword.value.trim().toLowerCase()
  if (!kw) return currentModel.fields
  return currentModel.fields.filter(
    (f) => f.colName.toLowerCase().includes(kw) || (f.label || '').toLowerCase().includes(kw)
  )
})

const refTableOptions = computed(() => availableTables.value.filter((t) => t !== currentModel.master_table))

// 每个维表卡片高度约 92px + 间距 12px
const svgHeight = computed(() => Math.max(120, currentModel.joins.length * 104))

function curvePath(idx: number) {
  const startY = svgHeight.value / 2
  const endY = idx * 104 + 46
  return `M 4 ${startY} C 95 ${startY}, 115 ${endY}, 212 ${endY}`
}

async function initPage() {
  try {
    const dsRes = await listDataSources()
    datasources.value = dsRes.datasources

    const modelId = route.params.id as string | undefined
    if (modelId) {
      const mRes = await getModel(modelId)
      Object.assign(currentModel, mRes.model)
      await loadTables(currentModel.ds_id)
      if (currentModel.master_table) {
        await probeMasterColumns(false)
      }
    } else {
      const qDsId = (route.query.dsId as string) || 'builtin_duckdb'
      const qTable = (route.query.table as string) || ''
      currentModel.ds_id = qDsId
      const ds = datasources.value.find((d) => d.ds_id === qDsId)
      currentModel.ds_type = ds?.ds_type || 'duckdb'
      await loadTables(qDsId)
      if (qTable) {
        currentModel.master_table = qTable
        currentModel.dset_name = qTable + ' 分析模型'
        await probeMasterColumns(true)
      }
    }
  } catch (e: unknown) {
    Message.error((e as Error).message)
  }
}

async function loadTables(dsId: string) {
  const res = await listTables(dsId)
  availableTables.value = res.tables
}

async function onDataSourceChange(val: unknown) {
  const dsId = String(val)
  const ds = datasources.value.find((d) => d.ds_id === dsId)
  currentModel.ds_type = ds?.ds_type || 'duckdb'
  currentModel.master_table = ''
  currentModel.joins = []
  currentModel.fields = []
  masterColumns.value = []
  await loadTables(dsId)
}

async function onMasterTableChange() {
  currentModel.joins = []
  await probeMasterColumns(true)
}

async function probeMasterColumns(overwriteFields: boolean) {
  if (!currentModel.master_table) return
  probing.value = true
  try {
    const res = await listTableColumns(currentModel.ds_id, currentModel.master_table)
    masterColumns.value = res.columns
    if (overwriteFields || currentModel.fields.length === 0) {
      currentModel.fields = res.columns.map((c) => ({ ...c, tableName: currentModel.master_table }))
      if (overwriteFields) {
        Message.success(`已探测主表 ${currentModel.master_table} 共 ${masterColumns.value.length} 个字段`)
      }
    }
  } catch (e: unknown) {
    Message.error((e as Error).message)
  } finally {
    probing.value = false
  }
}

function openAddJoinModal() {
  editingJoinIdx.value = -1
  inferredTip.value = ''
  currentRefColumns.value = []
  Object.assign(joinForm, { jtype: 'left', ref: '', col: '', refKey: '', refNameCol: '' })
  joinModalVisible.value = true
}

async function openEditJoinModal(idx: number) {
  const j = currentModel.joins[idx]
  editingJoinIdx.value = idx
  inferredTip.value = ''
  const matchedField = currentModel.fields.find((f) => f.colName === j.col)
  Object.assign(joinForm, {
    jtype: j.jtype || 'left',
    ref: j.ref,
    col: j.col,
    refKey: j.refKey,
    refNameCol: matchedField?.codeNameCol || ''
  })
  joinModalVisible.value = true
  if (j.ref) {
    await fetchRefColumns(j.ref, false)
  }
}

async function onJoinRefTableChange(val: unknown) {
  const refTable = String(val)
  await fetchRefColumns(refTable, true)
}

async function fetchRefColumns(refTable: string, autoInfer: boolean) {
  loadingRefCols.value = true
  inferredTip.value = ''
  try {
    const res = await listTableColumns(currentModel.ds_id, refTable)
    currentRefColumns.value = res.columns
    if (autoInfer) {
      inferJoinKeys(refTable, res.columns)
    }
  } catch (e: unknown) {
    Message.error((e as Error).message)
  } finally {
    loadingRefCols.value = false
  }
}

/**
 * 智能推断关联键：
 * 1. 优先匹配主表与维表同名字段（如 region_id = region_id、cat_id = cat_id）；
 * 2. 其次匹配主表 *_id 与维表 id；
 * 3. 同时自动识别维表中的 *_name / *_desc 作为默认展示名称字段。
 */
function inferJoinKeys(refTable: string, refCols: SemanticField[]) {
  const masterNames = new Set(masterColumns.value.map((c) => c.colName.toLowerCase()))
  let matchedMaster = ''
  let matchedRef = ''

  for (const rc of refCols) {
    const low = rc.colName.toLowerCase()
    if (masterNames.has(low)) {
      const mOrig = masterColumns.value.find((m) => m.colName.toLowerCase() === low)
      matchedMaster = mOrig ? mOrig.colName : rc.colName
      matchedRef = rc.colName
      break
    }
  }

  if (!matchedMaster) {
    const idCol = refCols.find((c) => c.colName.toLowerCase() === 'id')
    if (idCol) {
      const tableStem = refTable.replace(/^dim_/i, '').toLowerCase()
      const candidate = masterColumns.value.find((m) => m.colName.toLowerCase() === `${tableStem}_id`)
      if (candidate) {
        matchedMaster = candidate.colName
        matchedRef = idCol.colName
      }
    }
  }

  const nameCol = refCols.find((c) => {
    const l = c.colName.toLowerCase()
    return l.endsWith('_name') || l.endsWith('_desc') || l === 'name'
  })

  if (matchedMaster && matchedRef) {
    joinForm.col = matchedMaster
    joinForm.refKey = matchedRef
    joinForm.refNameCol = nameCol ? nameCol.colName : ''
    inferredTip.value = `已自动推断关联键：${currentModel.master_table}.${matchedMaster} = ${refTable}.${matchedRef}` +
      (nameCol ? `（展示字段：${nameCol.colName}）` : '')
  } else {
    joinForm.col = ''
    joinForm.refKey = ''
    joinForm.refNameCol = nameCol ? nameCol.colName : ''
  }
}

function confirmJoin() {
  if (!joinForm.ref || !joinForm.col || !joinForm.refKey) {
    Message.warning('请选择维表及双方关联字段')
    return false
  }
  const spec = { jtype: joinForm.jtype, ref: joinForm.ref, col: joinForm.col, refKey: joinForm.refKey }
  if (editingJoinIdx.value === -1) {
    currentModel.joins.push(spec)
  } else {
    currentModel.joins[editingJoinIdx.value] = spec
  }

  // 同步回写到主表对应维度字段的码表配置（codeTableName / codeKeyCol / codeNameCol）
  const field = currentModel.fields.find((f) => f.colName === joinForm.col)
  if (field && joinForm.refNameCol) {
    field.codeTableName = joinForm.ref
    field.codeKeyCol = joinForm.refKey
    field.codeNameCol = joinForm.refNameCol
  }
  joinModalVisible.value = false
}

function removeJoin(idx: number) {
  const removed = currentModel.joins[idx]
  currentModel.joins.splice(idx, 1)
  const field = currentModel.fields.find((f) => f.colName === removed.col && f.codeTableName === removed.ref)
  if (field) {
    field.codeTableName = ''
    field.codeKeyCol = ''
    field.codeNameCol = ''
  }
}

async function handleSaveModel() {
  saving.value = true
  try {
    const res = currentModel.dset_id
      ? await updateModel(currentModel.dset_id, { ...currentModel })
      : await createModel({ ...currentModel })
    Object.assign(currentModel, res.model)
    Message.success('语义模型已保存到 H2 元数据库')
    if (!route.params.id && currentModel.dset_id) {
      router.replace(`/models/${currentModel.dset_id}`)
    }
  } catch (e: unknown) {
    Message.error((e as Error).message)
  } finally {
    saving.value = false
  }
}

async function openPreview(tableName: string) {
  if (!tableName) return
  previewTableName.value = tableName
  try {
    const res = await previewTable(currentModel.ds_id, tableName, 50)
    previewColumns.value = res.preview.columns.map((c) => ({ title: c, dataIndex: c }))
    previewRows.value = res.preview.rows
    previewVisible.value = true
  } catch (e: unknown) {
    Message.error((e as Error).message)
  }
}

onMounted(initPage)
</script>

<style scoped>
.editor-page {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.editor-header {
  padding: 12px 20px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
}

.header-left {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
}

.star-card,
.fields-card {
  padding: 16px 20px 20px;
}

.section-hdr {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 14px;
  flex-wrap: wrap;
  gap: 10px;
}

.section-title {
  font-size: 15px;
  font-weight: 600;
  margin-right: 10px;
}

.section-hint {
  font-size: 12px;
  color: var(--mini-muted);
}

.star-canvas {
  background: radial-gradient(#dce6f7 1px, transparent 1px), #f8fbff;
  background-size: 18px 18px;
  border: 1px solid #dbe7fb;
  border-radius: 8px;
  padding: 24px 28px;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 0;
  overflow-x: auto;
}

.fact-node {
  width: 260px;
  background: #ffffff;
  border: 2px solid #165dff;
  border-radius: 8px;
  padding: 14px 16px;
  box-shadow: 0 4px 12px rgba(22, 93, 255, 0.08);
  flex-shrink: 0;
}

.node-badge {
  font-size: 11px;
  font-weight: 600;
  color: #165dff;
  letter-spacing: 0.4px;
}

.node-meta {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-size: 12px;
  color: var(--mini-muted);
  margin-bottom: 8px;
}

.node-cols-preview {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}

.mini-col-tag {
  font-size: 11px;
  background: #f2f5fa;
  color: #4e5969;
  padding: 1px 6px;
  border-radius: 3px;
}

.mini-col-more {
  font-size: 11px;
  color: #165dff;
}

.star-connectors {
  width: 220px;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.connector-svg {
  width: 220px;
  display: block;
}

.no-join-connector {
  font-size: 12px;
  color: var(--mini-muted);
  border-top: 1px dashed #c9cdd4;
  padding-top: 6px;
  width: 180px;
  text-align: center;
}

.dim-nodes {
  display: flex;
  flex-direction: column;
  gap: 12px;
  width: 300px;
  flex-shrink: 0;
}

.dim-node {
  background: #ffffff;
  border: 1px solid #c9cdd4;
  border-radius: 8px;
  padding: 10px 14px;
  box-shadow: 0 2px 6px rgba(15, 23, 42, 0.04);
}

.dim-node-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 6px;
}

.dim-node-name {
  font-size: 14px;
  font-weight: 600;
  color: #1d2129;
  margin-bottom: 4px;
}

.dim-join-cond {
  font-size: 12px;
  color: #4e5969;
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.dim-join-cond code {
  background: #e8f3ff;
  color: #165dff;
  padding: 1px 5px;
  border-radius: 3px;
  font-size: 11px;
}

.dim-node-add {
  border: 1.5px dashed #94bfff;
  background: rgba(232, 243, 255, 0.45);
  color: #165dff;
  border-radius: 8px;
  padding: 12px;
  text-align: center;
  font-size: 13px;
  cursor: pointer;
  transition: background 0.15s;
}

.dim-node-add:hover {
  background: #e8f3ff;
}
</style>
