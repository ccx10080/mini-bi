import { getModel, type SemanticField } from '@/api/model'

export interface DrillStep {
  dimCol: string
  dimLabel: string
  value: string
  valueLabel: string
}

export interface DrillTargetOption {
  colName: string
  label: string
  isRecommended?: boolean
}

const modelDimCache = new Map<string, SemanticField[]>()

/** 缓存获取模型的可用维度列表，避免每张卡片重复请求 */
export async function getModelDimensionsCached(modelId: string): Promise<SemanticField[]> {
  if (!modelId) return []
  const cached = modelDimCache.get(modelId)
  if (cached) return cached
  try {
    const res = await getModel(modelId)
    const dims = (res.model.fields || []).filter(
      (f) => f.semanticType === 'dimension' && f.enabled !== false
    )
    modelDimCache.set(modelId, dims)
    return dims
  } catch {
    return []
  }
}

/** 常见层级链定义（按优先级匹配） */
const BUILTIN_CHAINS: string[][] = [
  ['year', 'quarter', 'month', 'day'],
  ['region_id', 'city', 'cat_id', 'ym'],
  ['region', 'city', 'category', 'ym'],
  ['cat_id', 'region_id', 'city'],
  ['ym', 'region_id', 'city']
]

/** 根据当前维度与已下钻路径，推断默认下一层级与所有可选下钻维度 */
export function resolveDrillTargets(
  currentDim: string,
  usedDims: string[],
  modelDims: SemanticField[]
): { recommended: DrillTargetOption | null; options: DrillTargetOption[] } {
  const usedSet = new Set([currentDim, ...usedDims])
  const available = modelDims.filter((d) => !usedSet.has(d.colName))
  if (available.length === 0) {
    return { recommended: null, options: [] }
  }

  let recommendedCol: string | null = null

  // 1. 优先按时间维度类型（year -> quarter -> month -> day）推导
  const curField = modelDims.find((d) => d.colName === currentDim)
  const timeOrder = ['year', 'quarter', 'month', 'day']
  if (curField && timeOrder.includes(curField.dimType)) {
    const idx = timeOrder.indexOf(curField.dimType)
    for (let i = idx + 1; i < timeOrder.length; i++) {
      const match = available.find((d) => d.dimType === timeOrder[i])
      if (match) {
        recommendedCol = match.colName
        break
      }
    }
  }

  // 2. 按内置业务层级链推导（如 region_id -> city -> cat_id）
  if (!recommendedCol) {
    for (const chain of BUILTIN_CHAINS) {
      const idx = chain.indexOf(currentDim)
      if (idx >= 0) {
        for (let i = idx + 1; i < chain.length; i++) {
          if (available.some((d) => d.colName === chain[i])) {
            recommendedCol = chain[i]
            break
          }
        }
        if (recommendedCol) break
      }
    }
  }

  // 3. 兜底取模型中第一个未使用的维度
  if (!recommendedCol) {
    recommendedCol = available[0].colName
  }

  const options: DrillTargetOption[] = available.map((d) => ({
    colName: d.colName,
    label: d.label || d.colName,
    isRecommended: d.colName === recommendedCol
  }))
  // 推荐下钻维度排首位
  options.sort((a, b) => (a.isRecommended ? -1 : b.isRecommended ? 1 : 0))

  return {
    recommended: options[0] || null,
    options
  }
}

export function getDimLabel(colName: string, modelDims: SemanticField[]): string {
  const f = modelDims.find((d) => d.colName === colName)
  return f ? f.label : colName
}
