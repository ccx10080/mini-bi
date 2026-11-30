import { ref } from 'vue'

export type ThemeStyle = 'modern' | 'business'
export type ColorMode = 'light' | 'dark'

const STYLE_KEY = 'mini_bi_theme_style'
const MODE_KEY = 'mini_bi_color_mode'

const themeStyle = ref<ThemeStyle>('modern')
const colorMode = ref<ColorMode>('light')

function syncDomAttributes() {
  if (typeof document === 'undefined') return
  const root = document.documentElement
  root.setAttribute('data-theme', themeStyle.value)
  root.setAttribute('data-mode', colorMode.value)
  if (colorMode.value === 'dark') {
    document.body.setAttribute('arco-theme', 'dark')
  } else {
    document.body.removeAttribute('arco-theme')
  }
}

export function initTheme() {
  if (typeof window !== 'undefined') {
    const savedStyle = window.localStorage.getItem(STYLE_KEY)
    const savedMode = window.localStorage.getItem(MODE_KEY)
    if (savedStyle === 'modern' || savedStyle === 'business') {
      themeStyle.value = savedStyle
    }
    if (savedMode === 'light' || savedMode === 'dark') {
      colorMode.value = savedMode
    }
  }
  syncDomAttributes()
}

export function setThemeStyle(style: ThemeStyle) {
  themeStyle.value = style
  if (typeof window !== 'undefined') {
    window.localStorage.setItem(STYLE_KEY, style)
  }
  syncDomAttributes()
}

export function setColorMode(mode: ColorMode) {
  colorMode.value = mode
  if (typeof window !== 'undefined') {
    window.localStorage.setItem(MODE_KEY, mode)
  }
  syncDomAttributes()
}

export function toggleColorMode() {
  setColorMode(colorMode.value === 'dark' ? 'light' : 'dark')
}

export function useTheme() {
  return {
    themeStyle,
    colorMode,
    setThemeStyle,
    setColorMode,
    toggleColorMode
  }
}

/** 现代极简：靛蓝/天青色板；经典商务：皇家蓝/深海蓝/琥珀商务色板 */
export function getChartPalette(style: ThemeStyle = themeStyle.value): string[] {
  if (style === 'business') {
    return ['#1D4ED8', '#0F4C81', '#D97706', '#059669', '#64748B', '#B91C1C']
  }
  return ['#4F46E5', '#06B6D4', '#3B82F6', '#8B5CF6', '#10B981', '#F59E0B']
}

export function getSparklineAccent(style: ThemeStyle = themeStyle.value): { line: string; areaTop: string; areaBottom: string } {
  if (style === 'business') {
    return {
      line: '#1D4ED8',
      areaTop: 'rgba(29, 78, 216, 0.22)',
      areaBottom: 'rgba(29, 78, 216, 0.01)'
    }
  }
  return {
    line: '#4F46E5',
    areaTop: 'rgba(79, 70, 229, 0.24)',
    areaBottom: 'rgba(6, 182, 212, 0.02)'
  }
}

/** 为 ECharts Option 动态注入当前主题色板、柱形圆角（现代圆角 vs 商务直角）与浅深色坐标轴配色 */
export function decorateEChartsOption(rawOption: Record<string, any>): Record<string, any> {
  const isDark = colorMode.value === 'dark'
  const isBiz = themeStyle.value === 'business'
  const palette = getChartPalette(themeStyle.value)

  const textColor = isDark ? '#CBD5E1' : '#4E5969'
  const axisLineColor = isDark ? '#334155' : (isBiz ? '#CBD5E1' : '#E5E8EF')
  const splitLineColor = isDark ? 'rgba(148, 163, 184, 0.14)' : (isBiz ? '#E2E8F0' : '#F1F5F9')

  const cloned: Record<string, any> = {
    ...rawOption,
    color: palette,
    backgroundColor: 'transparent',
    textStyle: {
      ...(rawOption.textStyle || {}),
      color: textColor
    },
    tooltip: {
      ...(rawOption.tooltip || {}),
      backgroundColor: isDark ? 'rgba(15, 23, 42, 0.94)' : 'rgba(255, 255, 255, 0.96)',
      borderColor: isDark ? '#334155' : '#E2E8F0',
      textStyle: { color: isDark ? '#F1F5F9' : '#1D2129', fontSize: 12 }
    }
  }

  if (rawOption.legend) {
    cloned.legend = {
      ...rawOption.legend,
      textStyle: { ...(rawOption.legend.textStyle || {}), color: textColor }
    }
  }

  if (rawOption.xAxis) {
    const patchAxis = (ax: any) => ({
      ...ax,
      axisLabel: { ...(ax.axisLabel || {}), color: textColor },
      axisLine: { ...(ax.axisLine || {}), lineStyle: { color: axisLineColor } },
      splitLine: isBiz
        ? { show: true, lineStyle: { color: splitLineColor, type: 'dashed' } }
        : ax.splitLine
    })
    cloned.xAxis = Array.isArray(rawOption.xAxis) ? rawOption.xAxis.map(patchAxis) : patchAxis(rawOption.xAxis)
  }

  if (rawOption.yAxis) {
    const patchAxis = (ax: any) => ({
      ...ax,
      axisLabel: { ...(ax.axisLabel || {}), color: textColor },
      axisLine: { ...(ax.axisLine || {}), lineStyle: { color: axisLineColor } },
      splitLine: {
        show: true,
        lineStyle: { color: splitLineColor, type: isBiz ? 'solid' : 'dashed' }
      }
    })
    cloned.yAxis = Array.isArray(rawOption.yAxis) ? rawOption.yAxis.map(patchAxis) : patchAxis(rawOption.yAxis)
  }

  if (Array.isArray(rawOption.series)) {
    cloned.series = rawOption.series.map((s: any) => {
      if (s.type === 'bar') {
        return {
          ...s,
          barMaxWidth: isBiz ? 28 : 34,
          itemStyle: {
            ...(s.itemStyle || {}),
            borderRadius: isBiz ? [0, 0, 0, 0] : [6, 6, 0, 0]
          }
        }
      }
      if (s.type === 'line') {
        return {
          ...s,
          smooth: !isBiz,
          symbolSize: isBiz ? 5 : 6
        }
      }
      if (s.type === 'pie') {
        return {
          ...s,
          itemStyle: {
            ...(s.itemStyle || {}),
            borderRadius: isBiz ? 2 : 6,
            borderColor: isDark ? '#151E31' : '#FFFFFF',
            borderWidth: 2
          },
          label: {
            ...(s.label || {}),
            color: textColor
          }
        }
      }
      return s
    })
  }

  return cloned
}

/** 获取 VTable 交叉表的主题与行高密度配置 */
export function getVTableVisualTokens() {
  const isDark = colorMode.value === 'dark'
  const isBiz = themeStyle.value === 'business'
  return {
    isDark,
    isBiz,
    rowHeight: isBiz ? 30 : 36,
    headerRowHeight: isBiz ? 30 : 34,
    fontSize: isBiz ? 12 : 13,
    bgColor: isDark ? (isBiz ? '#111C2D' : '#151E31') : '#FFFFFF',
    headerBg: isDark ? (isBiz ? '#17273E' : '#1B273D') : (isBiz ? '#EFF3F8' : '#F7F8FA'),
    rowHeaderBg: isDark ? (isBiz ? '#142236' : '#172236') : (isBiz ? '#F8FAFC' : '#FAFBFC'),
    textColor: isDark ? '#E2E8F0' : '#1D2129',
    borderColor: isDark ? '#2A3A54' : (isBiz ? '#CBD5E1' : '#E5E8EF'),
    grandBg: isDark ? 'rgba(59, 130, 246, 0.22)' : (isBiz ? '#DBEAFE' : '#E8F3FF'),
    groupBg: isDark ? 'rgba(59, 130, 246, 0.12)' : (isBiz ? '#EFF6FF' : '#F2F7FF'),
    groupText: isDark ? '#93C5FD' : (isBiz ? '#1D4ED8' : '#4F46E5'),
    selectionBorder: isBiz ? '#1D4ED8' : '#4F46E5',
    selectionBg: isBiz ? 'rgba(29, 78, 216, 0.12)' : 'rgba(79, 70, 229, 0.10)',
    heatRgb: isBiz ? '29, 78, 216' : '79, 70, 229',
    posBg: isDark ? 'rgba(16, 185, 129, 0.16)' : '#F0FFF4',
    posColor: isDark ? '#34D399' : '#009A29',
    negBg: isDark ? 'rgba(239, 68, 68, 0.16)' : '#FFF1F0',
    negColor: isDark ? '#F87171' : '#F53F3F'
  }
}
