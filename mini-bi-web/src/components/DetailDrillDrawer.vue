<template>
  <a-drawer
    :visible="visible"
    :width="820"
    :footer="false"
    unmount-on-close
    @cancel="emit('update:visible', false)"
  >
    <template #title>
      <div class="drawer-hdr">
        <span>{{ title || '底层明细数据（Drillthrough）' }}</span>
        <a-tag color="arcoblue" size="small" class="tabular-nums">共 {{ total }} 条</a-tag>
      </div>
    </template>

    <div class="detail-bar">
      <a-space wrap size="mini">
        <span class="bar-muted">切片条件：</span>
        <a-tag v-for="(v, k) in displayConditions" :key="k" color="arcoblue" size="small">
          {{ k }} = {{ v }}
        </a-tag>
        <a-tag v-if="startMonth || endMonth" color="gray" size="small">
          时间：{{ startMonth || '不限' }} ~ {{ endMonth || '不限' }}
        </a-tag>
        <span v-if="Object.keys(displayConditions).length === 0 && !startMonth && !endMonth" class="bar-muted">
          全量（受行级权限约束）
        </span>
      </a-space>

      <a-space size="mini">
        <a-button size="mini" type="outline" :disabled="rows.length === 0" @click="exportCurrentPageCsv">
          导出当前页 CSV
        </a-button>
        <a-link v-if="sql" style="font-size: 12px" @click="showSql = !showSql">
          {{ showSql ? '隐藏 SQL' : '查看 SQL' }}
        </a-link>
      </a-space>
    </div>

    <a-alert v-if="errorMsg" type="warning" style="margin-bottom: 10px">{{ errorMsg }}</a-alert>

    <a-table
      :columns="tableColumns"
      :data="rows"
      :loading="loading"
      :pagination="{ current: page, pageSize: 20, total, showTotal: true }"
      size="small"
      :scroll="{ x: 760, y: 520 }"
      @page-change="onPageChange"
    />

    <pre v-if="showSql && sql" class="sql-box">{{ sql }}&#10;Args: {{ JSON.stringify(args) }}</pre>
  </a-drawer>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { Message } from '@arco-design/web-vue'
import { queryOlapDetail } from '@/api/olap'

export interface DrillDetailRequest {
  title?: string
  modelId: string
  pms: Record<string, string>
  pmsLabels?: Record<string, string>
  startMonth?: string
  endMonth?: string
  dimFilters?: Record<string, string[]>
}

const props = defineProps<{
  visible: boolean
  request: DrillDetailRequest | null
}>()

const emit = defineEmits<{
  (e: 'update:visible', val: boolean): void
}>()

const loading = ref(false)
const errorMsg = ref('')
const page = ref(1)
const total = ref(0)
const columns = ref<string[]>([])
const columnLabels = ref<Record<string, string>>({})
const rows = ref<Array<Record<string, unknown>>>([])
const sql = ref('')
const args = ref<unknown[]>([])
const showSql = ref(false)

const title = computed(() => props.request?.title || '底层明细数据（Drillthrough）')
const startMonth = computed(() => props.request?.startMonth || '')
const endMonth = computed(() => props.request?.endMonth || '')

const tableColumns = computed(() =>
  columns.value.map((c) => ({
    title: columnLabels.value[c] || c,
    dataIndex: c,
    ellipsis: true,
    tooltip: true
  }))
)

const displayConditions = computed(() => {
  const out: Record<string, string> = {}
  const req = props.request
  if (!req) return out
  for (const [k, v] of Object.entries(req.pms || {})) {
    const labelKey = columnLabels.value[k] || k
    out[labelKey] = req.pmsLabels?.[k] || v
  }
  return out
})

async function loadPage(p: number) {
  if (!props.request) return
  loading.value = true
  errorMsg.value = ''
  try {
    const res = await queryOlapDetail({
      modelId: props.request.modelId,
      pms: props.request.pms || {},
      startMonth: props.request.startMonth || '',
      endMonth: props.request.endMonth || '',
      dimFilters: props.request.dimFilters || {},
      page: p,
      pageSize: 20
    })
    total.value = res.total
    columns.value = res.columns || []
    columnLabels.value = res.columnLabels || {}
    rows.value = res.rows || []
    sql.value = res.sql || ''
    args.value = res.args || []
  } catch (e: unknown) {
    errorMsg.value = (e as Error).message || '加载底层明细失败'
  } finally {
    loading.value = false
  }
}

function onPageChange(p: number) {
  page.value = p
  loadPage(p)
}

function exportCurrentPageCsv() {
  if (rows.value.length === 0) return
  const esc = (v: unknown) => {
    const s = v == null ? '' : String(v)
    return s.includes(',') || s.includes('"') || s.includes('\n') ? `"${s.replace(/"/g, '""')}"` : s
  }
  const header = columns.value.map((c) => esc(columnLabels.value[c] || c)).join(',')
  const body = rows.value.map((r) => columns.value.map((c) => esc(r[c])).join(',')).join('\r\n')
  const blob = new Blob(['\uFEFF' + header + '\r\n' + body], { type: 'text/csv;charset=utf-8;' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = `${(title.value || 'detail').replace(/\s+/g, '_')}_p${page.value}.csv`
  a.click()
  URL.revokeObjectURL(url)
  Message.success('已导出当前页明细 CSV')
}

watch(
  () => [props.visible, props.request],
  () => {
    if (props.visible && props.request) {
      page.value = 1
      showSql.value = false
      loadPage(1)
    }
  },
  { immediate: true }
)
</script>

<style scoped>
.drawer-hdr {
  display: flex;
  align-items: center;
  gap: 8px;
}

.detail-bar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  padding: 10px 12px;
  border-radius: 8px;
  background: #f7f9fc;
  border: 1px solid var(--mini-border);
  margin-bottom: 12px;
}

.bar-muted {
  font-size: 12px;
  color: var(--mini-muted);
}

.sql-box {
  margin-top: 12px;
  padding: 10px 12px;
  border-radius: 6px;
  background: #1d2129;
  color: #e5e6eb;
  font-size: 12px;
  overflow-x: auto;
}
</style>
