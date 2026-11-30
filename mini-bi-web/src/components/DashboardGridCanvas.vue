<template>
  <div
    ref="canvasEl"
    class="grid-canvas"
    :class="{ 'is-editing': editMode, 'is-interacting': Boolean(activeOp) }"
    :style="canvasStyle"
  >
    <!-- 拖拽/缩放时的实时栅格吸附预览框 -->
    <div v-if="activeOp && placeholderRect" class="grid-placeholder" :style="placeholderStyle">
      <span class="placeholder-badge tabular-nums">
        X:{{ placeholderRect.x }} Y:{{ placeholderRect.y }} · {{ placeholderRect.w }}×{{ placeholderRect.h }}
      </span>
    </div>

    <!-- 卡片节点 -->
    <div
      v-for="(card, idx) in cards"
      :key="card.cardId"
      class="mini-card grid-card"
      :class="{
        'is-editing': editMode,
        'is-active': activeOp?.cardId === card.cardId,
        'is-cross-source': crossFilterSourceId === card.cardId
      }"
      :style="cardStyle(card)"
    >
      <!-- 卡片顶部栏：编辑模式下可按住拖拽换位 -->
      <div
        class="grid-card-hdr"
        :class="{ 'is-draggable': editMode }"
        @pointerdown="onDragStart($event, card)"
      >
        <div class="card-title-wrap">
          <span v-if="editMode" class="drag-grip" title="按住拖拽卡片换位">⋮⋮</span>
          <a-input
            v-if="editMode"
            v-model="card.title"
            size="mini"
            style="width: 170px"
            @pointerdown.stop
          />
          <span v-else class="card-title" :title="card.title">{{ card.title }}</span>
          <a-tag size="small" :color="cardTagColor(card.viewType)">
            {{ cardTagLabel(card.viewType) }}
          </a-tag>
        </div>

        <a-space v-if="editMode" size="mini" class="grid-card-actions" @pointerdown.stop>
          <span class="coord-pill tabular-nums" title="当前栅格宽×高">
            {{ card.w ?? card.span ?? 6 }}×{{ card.h ?? defaultH(card) }}
          </span>
          <a-button size="mini" status="danger" type="text" @click="emit('remove', idx)">移除</a-button>
        </a-space>

        <a-link v-else class="grid-card-actions" style="font-size: 12px; flex-shrink: 0" @click="emit('explore', card)">
          去探索 →
        </a-link>
      </div>

      <!-- 卡片主体插槽（自动撑满剩余高度） -->
      <div class="grid-card-body">
        <slot :card="card" :index="idx" />
      </div>

      <!-- 编辑模式：右侧边、底部边、右下角三个自由缩放手柄 -->
      <template v-if="editMode">
        <div
          class="resize-handle resize-e"
          title="拖动调整宽度"
          @pointerdown.stop="onResizeStart($event, card, 'e')"
        />
        <div
          class="resize-handle resize-s"
          title="拖动调整高度"
          @pointerdown.stop="onResizeStart($event, card, 's')"
        />
        <div
          class="resize-handle resize-se"
          title="拖动边角自由缩放宽高"
          @pointerdown.stop="onResizeStart($event, card, 'se')"
        >
          <svg viewBox="0 0 12 12" width="11" height="11" aria-hidden="true">
            <path d="M10 2L2 10M10 6L6 10M10 10L10 10" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" />
          </svg>
        </div>
      </template>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import type { DashboardCardConfig } from '@/api/dashboard'
import {
  clamp,
  compactVertical,
  defaultCardHeight as defaultH,
  ensureCardCoordinates,
  GRID_COLS,
  GRID_GAP,
  MAX_H,
  MIN_H,
  MIN_W,
  rectOf,
  rectsOverlap,
  ROW_HEIGHT,
  type GridRect
} from '@/utils/gridLayout'

type ResizeDir = 'e' | 's' | 'se'

interface ActiveOp {
  type: 'drag' | 'resize'
  dir?: ResizeDir
  cardId: string
  startClientX: number
  startClientY: number
  orig: GridRect
  curPxLeft: number
  curPxTop: number
  curPxW: number
  curPxH: number
}

const props = defineProps<{
  cards: DashboardCardConfig[]
  editMode: boolean
  crossFilterSourceId?: string | null
}>()

const emit = defineEmits<{
  (e: 'remove', idx: number): void
  (e: 'explore', card: DashboardCardConfig): void
}>()

const canvasEl = ref<HTMLElement | null>(null)
const containerWidth = ref(1160)
const activeOp = ref<ActiveOp | null>(null)
const placeholderRect = ref<GridRect | null>(null)

let resizeObserver: ResizeObserver | null = null

const colWidth = computed(() => {
  const inner = Math.max(360, containerWidth.value - (props.editMode ? 24 : 0))
  return (inner - (GRID_COLS - 1) * GRID_GAP) / GRID_COLS
})

const canvasPadding = computed(() => (props.editMode ? 12 : 0))

/** 将与移动/缩放目标重叠的其余卡片顺滑向下避让 */
function resolveCollisions(movedId: string) {
  const moved = props.cards.find((c) => c.cardId === movedId)
  if (!moved) return
  const queue: DashboardCardConfig[] = [moved]
  const visited = new Set<string>()
  let guard = 0

  while (queue.length > 0 && guard++ < 120) {
    const current = queue.shift()!
    const curRect = rectOf(current)
    for (const other of props.cards) {
      if (other.cardId === current.cardId || other.cardId === movedId) continue
      const oRect = rectOf(other)
      if (rectsOverlap(curRect, oRect)) {
        other.y = curRect.y + curRect.h
        if (!visited.has(other.cardId)) {
          visited.add(other.cardId)
          queue.push(other)
        }
      }
    }
  }
  compactVertical(props.cards, movedId)
}

function gridToPx(rect: GridRect) {
  const cw = colWidth.value
  const pad = canvasPadding.value
  return {
    left: pad + rect.x * (cw + GRID_GAP),
    top: pad + rect.y * (ROW_HEIGHT + GRID_GAP),
    width: rect.w * cw + (rect.w - 1) * GRID_GAP,
    height: rect.h * ROW_HEIGHT + (rect.h - 1) * GRID_GAP
  }
}

const totalRows = computed(() => {
  let maxRow = 8
  for (const c of props.cards) {
    const r = rectOf(c)
    if (r.y + r.h > maxRow) maxRow = r.y + r.h
  }
  if (placeholderRect.value) {
    const pr = placeholderRect.value
    if (pr.y + pr.h > maxRow) maxRow = pr.y + pr.h
  }
  return maxRow
})

const canvasStyle = computed(() => {
  const extra = props.editMode ? 90 : 8
  const h = canvasPadding.value * 2 + totalRows.value * (ROW_HEIGHT + GRID_GAP) - GRID_GAP + extra
  const stepX = colWidth.value + GRID_GAP
  const stepY = ROW_HEIGHT + GRID_GAP
  return {
    height: `${Math.max(260, h)}px`,
    '--grid-step-x': `${stepX}px`,
    '--grid-step-y': `${stepY}px`
  } as Record<string, string>
})

const placeholderStyle = computed(() => {
  if (!placeholderRect.value) return {}
  const px = gridToPx(placeholderRect.value)
  return {
    transform: `translate3d(${px.left}px, ${px.top}px, 0)`,
    width: `${px.width}px`,
    height: `${px.height}px`
  }
})

function cardStyle(card: DashboardCardConfig) {
  if (activeOp.value && activeOp.value.cardId === card.cardId) {
    return {
      transform: `translate3d(${activeOp.value.curPxLeft}px, ${activeOp.value.curPxTop}px, 0)`,
      width: `${activeOp.value.curPxW}px`,
      height: `${activeOp.value.curPxH}px`,
      zIndex: '30'
    }
  }
  const px = gridToPx(rectOf(card))
  return {
    transform: `translate3d(${px.left}px, ${px.top}px, 0)`,
    width: `${px.width}px`,
    height: `${px.height}px`
  }
}

function onDragStart(e: PointerEvent, card: DashboardCardConfig) {
  if (!props.editMode || e.button !== 0) return
  const target = e.target as HTMLElement | null
  if (target && target.closest('input, button, a, .arco-input-wrapper')) return

  e.preventDefault()
  const orig = rectOf(card)
  const px = gridToPx(orig)
  activeOp.value = {
    type: 'drag',
    cardId: card.cardId,
    startClientX: e.clientX,
    startClientY: e.clientY,
    orig,
    curPxLeft: px.left,
    curPxTop: px.top,
    curPxW: px.width,
    curPxH: px.height
  }
  placeholderRect.value = { ...orig }
  window.addEventListener('pointermove', onPointerMove)
  window.addEventListener('pointerup', onPointerUp)
}

function onResizeStart(e: PointerEvent, card: DashboardCardConfig, dir: ResizeDir) {
  if (!props.editMode || e.button !== 0) return
  e.preventDefault()
  const orig = rectOf(card)
  const px = gridToPx(orig)
  activeOp.value = {
    type: 'resize',
    dir,
    cardId: card.cardId,
    startClientX: e.clientX,
    startClientY: e.clientY,
    orig,
    curPxLeft: px.left,
    curPxTop: px.top,
    curPxW: px.width,
    curPxH: px.height
  }
  placeholderRect.value = { ...orig }
  window.addEventListener('pointermove', onPointerMove)
  window.addEventListener('pointerup', onPointerUp)
}

function onPointerMove(e: PointerEvent) {
  const op = activeOp.value
  if (!op) return
  const card = props.cards.find((c) => c.cardId === op.cardId)
  if (!card) return

  const dx = e.clientX - op.startClientX
  const dy = e.clientY - op.startClientY
  const stepX = colWidth.value + GRID_GAP
  const stepY = ROW_HEIGHT + GRID_GAP
  const origPx = gridToPx(op.orig)

  if (op.type === 'drag') {
    const maxLeft = canvasPadding.value + (GRID_COLS - op.orig.w) * stepX
    op.curPxLeft = clamp(origPx.left + dx, canvasPadding.value, maxLeft)
    op.curPxTop = Math.max(canvasPadding.value, origPx.top + dy)

    const nx = clamp(Math.round((op.curPxLeft - canvasPadding.value) / stepX), 0, GRID_COLS - op.orig.w)
    const ny = Math.max(0, Math.round((op.curPxTop - canvasPadding.value) / stepY))

    if (nx !== card.x || ny !== card.y) {
      card.x = nx
      card.y = ny
      placeholderRect.value = { x: nx, y: ny, w: op.orig.w, h: op.orig.h }
      resolveCollisions(card.cardId)
    }
  } else {
    const maxW = GRID_COLS - op.orig.x
    const minPxW = MIN_W * colWidth.value + (MIN_W - 1) * GRID_GAP
    const maxPxW = maxW * colWidth.value + (maxW - 1) * GRID_GAP
    const minPxH = MIN_H * ROW_HEIGHT + (MIN_H - 1) * GRID_GAP
    const maxPxH = MAX_H * ROW_HEIGHT + (MAX_H - 1) * GRID_GAP

    if (op.dir === 'e' || op.dir === 'se') {
      op.curPxW = clamp(origPx.width + dx, minPxW, maxPxW)
    }
    if (op.dir === 's' || op.dir === 'se') {
      op.curPxH = clamp(origPx.height + dy, minPxH, maxPxH)
    }

    const nw =
      op.dir === 's'
        ? op.orig.w
        : clamp(Math.round((op.curPxW + GRID_GAP) / stepX), MIN_W, maxW)
    const nh =
      op.dir === 'e'
        ? op.orig.h
        : clamp(Math.round((op.curPxH + GRID_GAP) / stepY), MIN_H, MAX_H)

    if (nw !== card.w || nh !== card.h) {
      card.w = nw
      card.span = nw
      card.h = nh
      placeholderRect.value = { x: op.orig.x, y: op.orig.y, w: nw, h: nh }
      resolveCollisions(card.cardId)
    }
  }
}

function onPointerUp() {
  window.removeEventListener('pointermove', onPointerMove)
  window.removeEventListener('pointerup', onPointerUp)
  activeOp.value = null
  placeholderRect.value = null
}

function cardTagLabel(vt: string) {
  if (vt === 'kpi') return 'KPI'
  if (vt === 'chart') return '图表'
  return '交叉表'
}

function cardTagColor(vt: string) {
  if (vt === 'kpi') return 'green'
  if (vt === 'chart') return 'arcoblue'
  return 'purple'
}

watch(
  () => props.cards.length,
  () => {
    ensureCardCoordinates(props.cards)
  },
  { immediate: true }
)

onMounted(() => {
  if (canvasEl.value) {
    containerWidth.value = canvasEl.value.clientWidth || 1160
    if (typeof ResizeObserver !== 'undefined') {
      resizeObserver = new ResizeObserver((entries) => {
        const w = entries[0]?.contentRect?.width
        if (w && w > 0) containerWidth.value = w
      })
      resizeObserver.observe(canvasEl.value)
    }
  }
})

onUnmounted(() => {
  window.removeEventListener('pointermove', onPointerMove)
  window.removeEventListener('pointerup', onPointerUp)
  resizeObserver?.disconnect()
  resizeObserver = null
})

defineExpose({
  compact: () => compactVertical(props.cards),
  ensureCoords: () => ensureCardCoordinates(props.cards)
})
</script>

<style scoped>
.grid-canvas {
  position: relative;
  width: 100%;
  min-height: 260px;
  transition: height 0.16s ease;
}

.grid-canvas.is-editing {
  border-radius: 10px;
  border: 1.5px dashed #94bfff;
  background-color: rgba(232, 243, 255, 0.22);
  background-image: radial-gradient(rgba(22, 93, 255, 0.18) 1px, transparent 1px);
  background-size: var(--grid-step-x, 96px) var(--grid-step-y, 52px);
  background-position: 12px 12px;
}

.grid-canvas.is-interacting {
  user-select: none;
}

.grid-placeholder {
  position: absolute;
  top: 0;
  left: 0;
  border-radius: 10px;
  border: 2px dashed #165dff;
  background: rgba(22, 93, 255, 0.1);
  z-index: 5;
  pointer-events: none;
  transition: transform 0.12s ease, width 0.12s ease, height 0.12s ease;
  display: flex;
  align-items: flex-end;
  justify-content: flex-end;
  padding: 6px 8px;
}

.placeholder-badge {
  font-size: 11px;
  font-weight: 600;
  color: #165dff;
  background: rgba(255, 255, 255, 0.92);
  padding: 2px 6px;
  border-radius: 4px;
  box-shadow: 0 1px 4px rgba(22, 93, 255, 0.15);
}

.grid-card {
  position: absolute;
  top: 0;
  left: 0;
  padding: 12px 16px 14px;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  box-sizing: border-box;
  transition: transform 0.16s ease, width 0.16s ease, height 0.16s ease, box-shadow 0.16s, border-color 0.16s;
  z-index: 10;
}

.grid-card.is-active {
  transition: box-shadow 0.12s, border-color 0.12s;
  border-color: #165dff;
  box-shadow: 0 12px 28px rgba(22, 93, 255, 0.18);
  opacity: 0.96;
}

.grid-card:hover {
  border-color: #bedaff;
  box-shadow: var(--mini-shadow-md);
}

.grid-card.is-cross-source {
  border-color: #165dff;
  box-shadow: 0 0 0 2px rgba(22, 93, 255, 0.14);
}

.grid-card-hdr {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 8px;
  gap: 8px;
  flex-shrink: 0;
}

.grid-card-hdr.is-draggable {
  cursor: grab;
  padding: 2px 4px;
  margin: -2px -4px 8px;
  border-radius: 6px;
}

.grid-card-hdr.is-draggable:hover {
  background: #f2f7ff;
}

.grid-card.is-active .grid-card-hdr.is-draggable {
  cursor: grabbing;
}

.drag-grip {
  color: #86909c;
  font-size: 14px;
  letter-spacing: -2px;
  user-select: none;
  padding-right: 2px;
}

.card-title-wrap {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.card-title {
  font-size: 15px;
  font-weight: 600;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.coord-pill {
  font-size: 11px;
  color: #4e5969;
  background: #f2f3f5;
  padding: 1px 6px;
  border-radius: 4px;
}

.grid-card-body {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

/* 自由缩放手柄 */
.resize-handle {
  position: absolute;
  z-index: 20;
}

.resize-e {
  top: 12px;
  right: 0;
  bottom: 18px;
  width: 7px;
  cursor: ew-resize;
}

.resize-e:hover {
  background: linear-gradient(90deg, transparent, rgba(22, 93, 255, 0.25));
}

.resize-s {
  left: 12px;
  right: 18px;
  bottom: 0;
  height: 7px;
  cursor: ns-resize;
}

.resize-s:hover {
  background: linear-gradient(180deg, transparent, rgba(22, 93, 255, 0.25));
}

.resize-se {
  right: 2px;
  bottom: 2px;
  width: 18px;
  height: 18px;
  cursor: nwse-resize;
  color: #86909c;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 4px;
  transition: color 0.12s, background 0.12s;
}

.resize-se:hover {
  color: #165dff;
  background: rgba(22, 93, 255, 0.12);
}
</style>
