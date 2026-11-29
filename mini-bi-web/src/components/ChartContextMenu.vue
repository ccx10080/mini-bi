<template>
  <Teleport to="body">
    <div
      v-if="visible"
      ref="menuEl"
      class="chart-ctx-menu"
      :style="menuStyle"
      @contextmenu.prevent
    >
      <div class="ctx-hdr">
        <span class="ctx-dim">{{ dimLabel }}</span>
        <strong class="ctx-val">{{ valueLabel }}</strong>
      </div>

      <div v-if="recommendedTarget" class="ctx-item primary" @click="onDrill(recommendedTarget.colName)">
        <span class="ctx-icon">↘</span>
        <span>下钻至：<strong>{{ recommendedTarget.label }}</strong></span>
      </div>

      <div v-if="otherTargets.length > 0" class="ctx-sub-group">
        <div class="ctx-sub-label">下钻至其他维度</div>
        <div class="ctx-chips">
          <button
            v-for="opt in otherTargets"
            :key="opt.colName"
            class="ctx-chip"
            @click="onDrill(opt.colName)"
          >
            {{ opt.label }}
          </button>
        </div>
      </div>

      <div v-if="showCrossFilter" class="ctx-item" @click="onCrossFilter">
        <span class="ctx-icon">⚡</span>
        <span>以此项交叉联动筛选</span>
      </div>

      <div class="ctx-item" @click="onDrillDetail">
        <span class="ctx-icon">☰</span>
        <span>查看底层明细数据</span>
      </div>
    </div>
  </Teleport>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import type { DrillTargetOption } from '@/utils/drillHierarchy'

const props = defineProps<{
  visible: boolean
  x: number
  y: number
  dimLabel: string
  valueLabel: string
  targets: DrillTargetOption[]
  showCrossFilter?: boolean
}>()

const emit = defineEmits<{
  (e: 'close'): void
  (e: 'drill', targetCol: string): void
  (e: 'cross-filter'): void
  (e: 'detail'): void
}>()

const menuEl = ref<HTMLElement | null>(null)

const recommendedTarget = computed(() => props.targets[0] || null)
const otherTargets = computed(() => props.targets.slice(1))

const menuStyle = computed(() => {
  const maxX = typeof window !== 'undefined' ? window.innerWidth - 236 : props.x
  const maxY = typeof window !== 'undefined' ? window.innerHeight - 240 : props.y
  return {
    left: `${Math.max(8, Math.min(props.x, maxX))}px`,
    top: `${Math.max(8, Math.min(props.y, maxY))}px`
  }
})

function onDrill(col: string) {
  emit('drill', col)
  emit('close')
}

function onCrossFilter() {
  emit('cross-filter')
  emit('close')
}

function onDrillDetail() {
  emit('detail')
  emit('close')
}

function handleGlobalDown(e: MouseEvent) {
  if (!props.visible) return
  if (menuEl.value && menuEl.value.contains(e.target as Node)) return
  emit('close')
}

function handleKeyDown(e: KeyboardEvent) {
  if (props.visible && e.key === 'Escape') emit('close')
}

onMounted(() => {
  window.addEventListener('mousedown', handleGlobalDown)
  window.addEventListener('keydown', handleKeyDown)
  window.addEventListener('scroll', () => props.visible && emit('close'), true)
})

onUnmounted(() => {
  window.removeEventListener('mousedown', handleGlobalDown)
  window.removeEventListener('keydown', handleKeyDown)
})
</script>

<style scoped>
.chart-ctx-menu {
  position: fixed;
  z-index: 2600;
  width: 224px;
  background: #ffffff;
  border: 1px solid #e5e6eb;
  border-radius: 8px;
  box-shadow: 0 10px 28px rgba(15, 23, 42, 0.16);
  padding: 6px;
  font-size: 13px;
  color: #1d2129;
}

.ctx-hdr {
  padding: 6px 8px 8px;
  border-bottom: 1px solid #f2f3f5;
  margin-bottom: 4px;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.ctx-dim {
  font-size: 11px;
  color: #86909c;
}

.ctx-val {
  font-size: 13px;
  color: #1d2129;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ctx-item {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 7px 8px;
  border-radius: 6px;
  cursor: pointer;
  transition: background-color 0.12s;
}

.ctx-item:hover {
  background: #f2f7ff;
  color: #165dff;
}

.ctx-item.primary {
  background: #f2f7ff;
  color: #165dff;
}

.ctx-item.primary:hover {
  background: #e8f3ff;
}

.ctx-icon {
  width: 16px;
  text-align: center;
  font-size: 13px;
  flex-shrink: 0;
}

.ctx-sub-group {
  padding: 6px 8px;
  border-bottom: 1px solid #f2f3f5;
  margin-bottom: 4px;
}

.ctx-sub-label {
  font-size: 11px;
  color: #86909c;
  margin-bottom: 5px;
}

.ctx-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
}

.ctx-chip {
  border: 1px solid #bedaff;
  background: #ffffff;
  color: #165dff;
  border-radius: 4px;
  padding: 2px 7px;
  font-size: 11px;
  cursor: pointer;
}

.ctx-chip:hover {
  background: #165dff;
  color: #ffffff;
}
</style>
