<template>
  <div class="vtable-wrapper">
    <div class="vtable-toolbar">
      <a-space wrap size="small">
        <a-radio-group v-model="displayMode" type="button" size="mini">
          <a-radio value="flat">平铺合并模式</a-radio>
          <a-radio value="tree">树形折叠模式</a-radio>
        </a-radio-group>

        <a-button
          size="mini"
          :type="stressMode ? 'primary' : 'outline'"
          @click="toggleStressMode"
        >
          {{ stressMode ? '退出 10,000 行压测' : '万级行虚拟滚动压测 (10,000 行)' }}
        </a-button>

        <a-tag color="arcoblue" size="small">
          {{ renderedRowCount.toLocaleString() }} 行 · 渲染耗时 {{ renderMs }} ms
        </a-tag>
        <span class="vtable-tip">
          支持表头边线拖拽调列宽 · 左侧行维冻结 · 框选 Ctrl+C 复制 · 点击指标穿透查明细
        </span>
      </a-space>
    </div>

    <div ref="containerEl" class="vtable-canvas" />
  </div>
</template>

<script setup lang="ts">
import { nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import * as VTable from '@visactor/vtable'
import type { DataCell, HeaderCell, OlapTableResult } from '@/api/olap'

const props = defineProps<{
  tableResult: OlapTableResult
  rowDimLabels: string[]
}>()

const emit = defineEmits<{
  (e: 'cell-click', cell: DataCell): void
}>()

const containerEl = ref<HTMLElement | null>(null)
const displayMode = ref<'flat' | 'tree'>('flat')
const stressMode = ref(false)
const renderedRowCount = ref(0)
const renderMs = ref(0)

let tableInstance: VTable.ListTable | null = null
let resizeObserver: ResizeObserver | null = null

interface FlatRowRecord {
  __rowKind: 'normal' | 'group' | 'grand'
  __cells?: Record<string, DataCell>
  children?: FlatRowRecord[]
  [key: string]: any
}

function toggleStressMode() {
  stressMode.value = !stressMode.value
}

/**
 * 将 OlapTableResult.header[][]（多级合并列头）转换为 VTable 嵌套 columns 结构。
 */
function buildKpiColumns(header: HeaderCell[][]): { columns: any[]; leafKeys: string[] } {
  const leafKeys: string[] = []
  if (!header || header.length === 0) {
    return { columns: [], leafKeys }
  }

  // 把每一层 HeaderCell 按列跨度展开成定位节点，再按区间递归组装树
  const levels: Array<Array<{ cell: HeaderCell; start: number; end: number }>> = []
  const rowCount = header.length
  // 记录被上层 rowSpan 占用的格子
  const occupied: Set<string> = new Set()

  for (let r = 0; r < rowCount; r++) {
    const levelNodes: Array<{ cell: HeaderCell; start: number; end: number }> = []
    let colCursor = 0
    for (const cell of header[r]) {
      while (occupied.has(`${r}:${colCursor}`)) colCursor++
      const span = Math.max(1, cell.colSpan || 1)
      const rSpan = Math.max(1, cell.rowSpan || 1)
      for (let rr = r; rr < r + rSpan; rr++) {
        for (let cc = colCursor; cc < colCursor + span; cc++) {
          occupied.add(`${rr}:${cc}`)
        }
      }
      levelNodes.push({ cell, start: colCursor, end: colCursor + span })
      colCursor += span
    }
    levels.push(levelNodes)
  }

  const cellStyle = (args: any) => {
    const rec = args.table?.getRecordByCell(args.col, args.row) as FlatRowRecord | undefined
    if (rec?.__rowKind === 'grand') {
      return { bgColor: '#e8f3ff', fontWeight: 'bold', color: '#1d2129', textAlign: 'right' }
    }
    if (rec?.__rowKind === 'group') {
      return { bgColor: '#f2f7ff', fontWeight: 'bold', color: '#165dff', textAlign: 'right' }
    }
    return { textAlign: 'right', color: '#1d2129' }
  }

  function buildRange(lvl: number, start: number, end: number): any[] {
    if (lvl >= levels.length) return []
    const nodes = levels[lvl].filter((n) => n.start >= start && n.end <= end)
    return nodes.map((n) => {
      const isLeaf = lvl + Math.max(1, n.cell.rowSpan || 1) >= levels.length
      if (isLeaf) {
        const key = `kpi_${leafKeys.length}`
        leafKeys.push(key)
        return {
          field: key,
          title: n.cell.desc,
          width: 118,
          minWidth: 72,
          headerStyle: { textAlign: 'center', fontWeight: 600 },
          style: cellStyle
        }
      }
      return {
        title: n.cell.desc,
        headerStyle: { textAlign: 'center', fontWeight: 600 },
        columns: buildRange(lvl + 1, n.start, n.end)
      }
    })
  }

  const totalCols = levels[0]?.reduce((acc, n) => Math.max(acc, n.end), 0) || 0
  return { columns: buildRange(0, 0, totalCols), leafKeys }
}

/**
 * 将 OlapTableResult.datas[][] 展开为平铺记录（还原 rowSpan），同时保留原始 DataCell 供点击穿透。
 */
function extractFlatRecords(result: OlapTableResult, leafKeys: string[]): FlatRowRecord[] {
  const rowLevel = Math.max(1, result.rowLevel)
  const activeHeaders: string[] = new Array(rowLevel).fill('')
  const records: FlatRowRecord[] = []

  for (const line of result.datas || []) {
    let kind: 'normal' | 'group' | 'grand' = 'normal'
    const kpiCells: DataCell[] = []

    for (const cell of line) {
      if (cell.isRow) {
        const lvl = Math.max(0, Math.min(cell.level, rowLevel - 1))
        activeHeaders[lvl] = cell.value
        if (cell.nodeType === 'none') {
          kind = lvl === 0 ? 'grand' : 'group'
          for (let k = lvl + 1; k < rowLevel; k++) activeHeaders[k] = ''
        }
      } else {
        kpiCells.push(cell)
      }
    }

    const rec: FlatRowRecord = {
      __rowKind: kind,
      __cells: {}
    }
    for (let i = 0; i < rowLevel; i++) {
      rec[`dim_${i}`] = activeHeaders[i]
    }
    for (let j = 0; j < leafKeys.length; j++) {
      const c = kpiCells[j]
      rec[leafKeys[j]] = c ? c.value : '-'
      if (c && rec.__cells) {
        rec.__cells[leafKeys[j]] = c
      }
    }
    records.push(rec)
  }
  return records
}

/**
 * 将平铺记录组装为 VTable 树形折叠结构（外层维度作为可折叠父节点，直接展示其分组小计数值）。
 */
function buildTreeRecords(flat: FlatRowRecord[], rowLevel: number, leafKeys: string[]): FlatRowRecord[] {
  if (rowLevel <= 1) {
    return flat.map((r) => ({ ...r, tree_label: r.dim_0 }))
  }

  const roots: FlatRowRecord[] = []
  const groupMap = new Map<string, FlatRowRecord>()

  for (const r of flat) {
    if (r.__rowKind === 'grand') {
      roots.push({ ...r, tree_label: r.dim_0 || '合计' })
      continue
    }
    const gKey = r.dim_0 || '未分类'
    let parent = groupMap.get(gKey)
    if (!parent) {
      parent = {
        __rowKind: 'group',
        tree_label: gKey,
        children: []
      }
      for (const k of leafKeys) parent[k] = '-'
      groupMap.set(gKey, parent)
      roots.push(parent)
    }
    if (r.__rowKind === 'group') {
      // 将该组的行内小计数值直接提升展示到父节点行
      for (const k of leafKeys) parent[k] = r[k]
      parent.__cells = r.__cells
    } else {
      const childLabel = Array.from({ length: rowLevel - 1 }, (_, i) => r[`dim_${i + 1}`]).filter(Boolean).join(' / ')
      parent.children!.push({ ...r, tree_label: childLabel || gKey })
    }
  }
  return roots
}

/**
 * 10,000 行压测数据生成器（复用当前列结构，实时演示 Canvas 虚拟滚动 60fps 性能）。
 */
function buildStressRecords(baseFlat: FlatRowRecord[], rowLevel: number, leafKeys: string[], isTree: boolean): FlatRowRecord[] {
  const sampleNormals = baseFlat.filter((r) => r.__rowKind === 'normal')
  const template = sampleNormals[0] || baseFlat[0]
  if (!template) return baseFlat

  if (isTree) {
    // 200 个父分组 × 50 个子行 = 10,000 叶子行
    const roots: FlatRowRecord[] = []
    for (let g = 1; g <= 200; g++) {
      const children: FlatRowRecord[] = []
      for (let c = 1; c <= 50; c++) {
        const rec: FlatRowRecord = {
          __rowKind: 'normal',
          tree_label: `明细项 #${String(c).padStart(2, '0')}`
        }
        for (const k of leafKeys) rec[k] = template[k]
        children.push(rec)
      }
      const p: FlatRowRecord = {
        __rowKind: 'group',
        tree_label: `压测大区分组 ${String(g).padStart(3, '0')} (50项)`,
        children
      }
      for (const k of leafKeys) p[k] = template[k]
      roots.push(p)
    }
    return roots
  }

  const out: FlatRowRecord[] = []
  for (let i = 0; i < 10000; i++) {
    const src = sampleNormals.length > 0 ? sampleNormals[i % sampleNormals.length] : template
    const rec: FlatRowRecord = { __rowKind: 'normal' }
    rec.dim_0 = `大区-${String(Math.floor(i / 50) + 1).padStart(3, '0')}`
    for (let d = 1; d < rowLevel; d++) {
      rec[`dim_${d}`] = `${src[`dim_${d}`] || '分类'}-${(i % 50) + 1}`
    }
    for (const k of leafKeys) rec[k] = src[k]
    out.push(rec)
  }
  return out
}

function renderVTable() {
  if (!containerEl.value || !props.tableResult) return
  const t0 = performance.now()

  const rowLevel = Math.max(1, props.tableResult.rowLevel)
  const { columns: kpiCols, leafKeys } = buildKpiColumns(props.tableResult.header)
  const flatRecords = extractFlatRecords(props.tableResult, leafKeys)

  const rowHeaderStyle = (args: any) => {
    const rec = args.table?.getRecordByCell(args.col, args.row) as FlatRowRecord | undefined
    if (rec?.__rowKind === 'grand') {
      return { bgColor: '#e8f3ff', fontWeight: 'bold', color: '#1d2129' }
    }
    if (rec?.__rowKind === 'group') {
      return { bgColor: '#f2f7ff', fontWeight: 'bold', color: '#165dff' }
    }
    return { bgColor: '#fafbfc', fontWeight: 500, color: '#1d2129' }
  }

  const isTree = displayMode.value === 'tree'
  const dimCols: any[] = isTree
    ? [
        {
          field: 'tree_label',
          title: props.rowDimLabels.length > 0 ? props.rowDimLabels.join(' / ') : '维度层级',
          width: 220,
          minWidth: 140,
          tree: true,
          headerStyle: { textAlign: 'left', fontWeight: 600 },
          style: rowHeaderStyle
        }
      ]
    : Array.from({ length: rowLevel }, (_, i) => ({
        field: `dim_${i}`,
        title: props.rowDimLabels[i] || `维度${i + 1}`,
        width: 120,
        minWidth: 80,
        mergeCell: i < rowLevel - 1,
        headerStyle: { textAlign: 'center', fontWeight: 600 },
        style: rowHeaderStyle
      }))

  const records = stressMode.value
    ? buildStressRecords(flatRecords, rowLevel, leafKeys, isTree)
    : isTree
      ? buildTreeRecords(flatRecords, rowLevel, leafKeys)
      : flatRecords

  renderedRowCount.value = stressMode.value ? 10000 : flatRecords.length

  const option: VTable.ListTableConstructorOptions = {
    columns: [...dimCols, ...kpiCols],
    records,
    frozenColCount: isTree ? 1 : rowLevel,
    columnResizeMode: 'all',
    defaultRowHeight: 36,
    defaultHeaderRowHeight: 34,
    hierarchyIndent: 18,
    hierarchyExpandLevel: stressMode.value ? 1 : 2,
    hover: { highlightMode: 'cross' },
    keyboardOptions: { copySelected: true },
    theme: VTable.themes.DEFAULT.extends({
      defaultStyle: {
        fontFamily: '-apple-system, BlinkMacSystemFont, "PingFang SC", "Helvetica Neue", sans-serif',
        fontSize: 13,
        borderColor: '#e5e6eb'
      },
      headerStyle: {
        bgColor: '#f7f8fa',
        color: '#1d2129',
        fontSize: 13,
        fontWeight: 600,
        borderColor: '#e5e6eb'
      },
      frameStyle: {
        borderColor: '#e5e6eb',
        borderLineWidth: 1
      },
      selectionStyle: {
        cellBorderColor: '#165dff',
        cellBgColor: 'rgba(22, 93, 255, 0.08)'
      }
    })
  }

  if (tableInstance) {
    tableInstance.release()
    tableInstance = null
  }
  tableInstance = new VTable.ListTable(containerEl.value, option)

  tableInstance.on('click_cell', (args: any) => {
    if (stressMode.value) return
    if (args.row < (tableInstance?.columnHeaderLevelCount || 1)) return
    const rec = tableInstance?.getRecordByCell(args.col, args.row) as FlatRowRecord | undefined
    const field = tableInstance?.getHeaderField(args.col, args.row) as string | undefined
    if (rec?.__cells && field && rec.__cells[field]) {
      emit('cell-click', rec.__cells[field])
    }
  })

  renderMs.value = Math.max(1, Math.round(performance.now() - t0))
}

watch(
  () => [props.tableResult, displayMode.value, stressMode.value],
  async () => {
    await nextTick()
    renderVTable()
  },
  { deep: false }
)

onMounted(async () => {
  await nextTick()
  renderVTable()
  if (containerEl.value && typeof ResizeObserver !== 'undefined') {
    resizeObserver = new ResizeObserver(() => {
      tableInstance?.resize()
    })
    resizeObserver.observe(containerEl.value)
  }
})

onUnmounted(() => {
  resizeObserver?.disconnect()
  resizeObserver = null
  tableInstance?.release()
  tableInstance = null
})
</script>

<style scoped>
.vtable-wrapper {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.vtable-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
}

.vtable-tip {
  font-size: 12px;
  color: var(--mini-muted);
}

.vtable-canvas {
  width: 100%;
  height: 500px;
  border-radius: 6px;
  overflow: hidden;
}
</style>
