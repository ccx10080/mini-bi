import type { DashboardCardConfig } from '@/api/dashboard'

export const GRID_COLS = 12
export const ROW_HEIGHT = 38
export const GRID_GAP = 14
export const MIN_W = 3
export const MIN_H = 3
export const MAX_H = 22

export interface GridRect {
  x: number
  y: number
  w: number
  h: number
}

export function defaultCardHeight(card: DashboardCardConfig): number {
  return card.viewType === 'kpi' ? 4 : 8
}

export function clamp(v: number, min: number, max: number): number {
  return Math.max(min, Math.min(max, v))
}

export function rectsOverlap(a: GridRect, b: GridRect): boolean {
  return a.x < b.x + b.w && a.x + a.w > b.x && a.y < b.y + b.h && a.y + a.h > b.y
}

export function rectOf(c: DashboardCardConfig): GridRect {
  const w = clamp(Math.round(c.w ?? c.span ?? 6), MIN_W, GRID_COLS)
  const h = clamp(Math.round(c.h ?? defaultCardHeight(c)), MIN_H, MAX_H)
  const x = clamp(Math.round(c.x ?? 0), 0, GRID_COLS - w)
  const y = Math.max(0, Math.round(c.y ?? 0))
  return { x, y, w, h }
}

/** 兼容旧版仅存 span 的看板数据，为缺失坐标的卡片自动计算不重叠位置 */
export function ensureCardCoordinates(cards: DashboardCardConfig[]) {
  const placed: GridRect[] = []
  for (const c of cards) {
    const w = clamp(Math.round(c.w ?? c.span ?? 6), MIN_W, GRID_COLS)
    const h = clamp(Math.round(c.h ?? defaultCardHeight(c)), MIN_H, MAX_H)
    c.w = w
    c.span = w
    c.h = h
    if (typeof c.x === 'number' && typeof c.y === 'number' && !Number.isNaN(c.x) && !Number.isNaN(c.y)) {
      c.x = clamp(Math.round(c.x), 0, GRID_COLS - w)
      c.y = Math.max(0, Math.round(c.y))
      placed.push({ x: c.x, y: c.y, w, h })
      continue
    }
    let found = false
    for (let y = 0; y < 200 && !found; y++) {
      for (let x = 0; x <= GRID_COLS - w; x++) {
        const candidate: GridRect = { x, y, w, h }
        if (!placed.some((p) => rectsOverlap(candidate, p))) {
          c.x = x
          c.y = y
          placed.push(candidate)
          found = true
          break
        }
      }
    }
  }
}

/** 垂直紧凑整理：保持横向相对位置，消除纵向多余空白 */
export function compactVertical(cards: DashboardCardConfig[], pinnedId?: string) {
  const ordered = [...cards].sort((a, b) => {
    const ya = a.y ?? 0
    const yb = b.y ?? 0
    if (ya !== yb) return ya - yb
    return (a.x ?? 0) - (b.x ?? 0)
  })

  const settled: DashboardCardConfig[] = []
  if (pinnedId) {
    const pinned = cards.find((c) => c.cardId === pinnedId)
    if (pinned) settled.push(pinned)
  }

  for (const c of ordered) {
    if (c.cardId === pinnedId) continue
    let curY = c.y ?? 0
    while (curY > 0) {
      const test: GridRect = { x: c.x ?? 0, y: curY - 1, w: c.w ?? 6, h: c.h ?? defaultCardHeight(c) }
      if (settled.some((s) => rectsOverlap(test, rectOf(s)))) {
        break
      }
      curY--
    }
    c.y = curY
    settled.push(c)
  }
}
