<template>
  <div class="model-list-page">
    <!-- 顶部工具栏 -->
    <div class="mini-card toolbar">
      <div class="toolbar-left">
        <span class="section-title page-title">数据模型</span>
        <span class="count-pill tabular-nums">{{ filteredModels.length }} 个语义模型</span>
      </div>

      <a-space wrap size="small">
        <a-input-search
          v-model="keyword"
          size="small"
          placeholder="搜索模型名称、主表或 ID..."
          style="width: 240px"
          allow-clear
        />
        <a-select
          v-if="isAdmin"
          v-model="dsFilter"
          size="small"
          placeholder="按数据源筛选"
          style="width: 170px"
          allow-clear
        >
          <a-option value="">全部数据源</a-option>
          <a-option v-for="ds in datasources" :key="ds.ds_id" :value="ds.ds_id">
            {{ ds.ds_name }}
          </a-option>
        </a-select>
        <a-button v-if="isAdmin" size="small" type="secondary" @click="router.push('/datasources')">
          数据源 / 导入 CSV
        </a-button>
        <a-button v-if="isAdmin" size="small" type="primary" @click="router.push('/models/new')">
          + 新建模型
        </a-button>
      </a-space>
    </div>

    <!-- 卡片网格区 -->
    <a-spin :loading="loading" style="width: 100%; display: block; min-height: 200px">
      <div v-if="pagedModels.length > 0" class="model-grid">
        <div
          v-for="m in pagedModels"
          :key="m.dset_id"
          class="mini-card model-card"
          @click="router.push({ path: '/explore', query: { modelId: m.dset_id } })"
        >
          <div class="mc-top">
            <span class="engine-badge">{{ (m.ds_type || 'duckdb').toUpperCase() }}</span>
            <span class="id-chip">{{ m.dset_id }}</span>
          </div>

          <div class="mc-title" :title="m.dset_name">{{ m.dset_name }}</div>

          <div class="mc-meta-row">
            <span class="meta-lbl">事实主表</span>
            <code class="code-pill">{{ m.master_table }}</code>
          </div>

          <div class="mc-footer">
            <span class="mc-time">{{ formatTime(m.updated_at) }}</span>
            <div class="mc-actions grid-card-actions" @click.stop>
              <a-button
                size="mini"
                type="primary"
                @click="router.push({ path: '/explore', query: { modelId: m.dset_id } })"
              >
                去探索
              </a-button>
              <a-button
                v-if="isAdmin"
                size="mini"
                type="secondary"
                @click="router.push(`/models/${m.dset_id}`)"
              >
                编辑
              </a-button>
              <a-popconfirm v-if="isAdmin" content="确认删除该语义模型？" @ok="handleDelete(m.dset_id)">
                <a-button size="mini" status="danger" type="text">删除</a-button>
              </a-popconfirm>
            </div>
          </div>
        </div>
      </div>

      <div v-else class="mini-card empty-box">
        <a-empty description="暂无匹配的语义模型" />
      </div>
    </a-spin>

    <!-- 轻量化底部分页 -->
    <div v-if="filteredModels.length > pagination.pageSize" class="pager-wrap">
      <a-pagination
        v-model:current="pagination.current"
        v-model:page-size="pagination.pageSize"
        :total="filteredModels.length"
        size="small"
        show-total
        show-page-size
        :page-size-options="[12, 24, 48]"
      />
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Message } from '@arco-design/web-vue'
import { getSavedUser } from '@/api/http'
import { deleteModel, listDataSources, listModels, type DataSourceItem } from '@/api/model'

const router = useRouter()
const isAdmin = computed(() => getSavedUser()?.role === 'ADMIN')
const loading = ref(false)
const keyword = ref('')
const dsFilter = ref('')
const models = ref<Array<Record<string, string>>>([])
const datasources = ref<DataSourceItem[]>([])

const pagination = reactive({
  current: 1,
  pageSize: 12
})

const filteredModels = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  return models.value.filter((m) => {
    const matchDs = !dsFilter.value || m.ds_id === dsFilter.value
    const matchKw =
      !kw ||
      (m.dset_name || '').toLowerCase().includes(kw) ||
      (m.master_table || '').toLowerCase().includes(kw) ||
      (m.dset_id || '').toLowerCase().includes(kw)
    return matchDs && matchKw
  })
})

const pagedModels = computed(() => {
  const start = (pagination.current - 1) * pagination.pageSize
  return filteredModels.value.slice(start, start + pagination.pageSize)
})

function formatTime(ts?: string) {
  if (!ts) return '刚刚更新'
  return ts.replace('T', ' ').slice(0, 16)
}

async function loadList() {
  loading.value = true
  try {
    const mRes = await listModels()
    models.value = mRes.models
    if (isAdmin.value) {
      const dsRes = await listDataSources()
      datasources.value = dsRes.datasources
    }
  } catch (e: unknown) {
    Message.error((e as Error).message)
  } finally {
    loading.value = false
  }
}

async function handleDelete(id: string) {
  try {
    await deleteModel(id)
    Message.success('模型已删除')
    await loadList()
  } catch (e: unknown) {
    Message.error((e as Error).message)
  }
}

onMounted(loadList)
</script>

<style scoped>
.model-list-page {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.toolbar {
  padding: 12px 18px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
}

.toolbar-left {
  display: flex;
  align-items: center;
  gap: 10px;
}

.page-title {
  font-size: 16px;
  font-weight: 600;
  color: var(--mini-text);
}

.count-pill {
  font-size: 12px;
  color: var(--mini-muted);
  background: var(--mini-surface-subtle);
  border: 1px solid var(--mini-border);
  padding: 2px 9px;
  border-radius: 999px;
}

.model-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(310px, 1fr));
  gap: 14px;
}

.model-card {
  padding: 16px 18px;
  cursor: pointer;
  display: flex;
  flex-direction: column;
  gap: 10px;
  transition: border-color 0.16s, box-shadow 0.16s, transform 0.16s;
}

.model-card:hover {
  border-color: var(--mini-primary);
  box-shadow: var(--mini-shadow-md);
  transform: translateY(-2px);
}

.model-card:hover .grid-card-actions {
  opacity: 1;
}

.mc-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.engine-badge {
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.4px;
  padding: 2px 8px;
  border-radius: calc(var(--mini-radius) * 0.5);
  background: var(--mini-primary-soft);
  color: var(--mini-primary);
}

.id-chip {
  font-size: 11px;
  color: var(--mini-muted);
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}

.mc-title {
  font-size: 16px;
  font-weight: 600;
  color: var(--mini-text);
  line-height: 1.4;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.mc-meta-row {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
}

.meta-lbl {
  color: var(--mini-muted);
}

.code-pill {
  background: var(--mini-surface-subtle);
  border: 1px solid var(--mini-border);
  padding: 2px 8px;
  border-radius: 4px;
  font-size: 12px;
  color: var(--mini-text);
}

.mc-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding-top: 10px;
  margin-top: auto;
  border-top: 1px dashed var(--mini-border);
}

.mc-time {
  font-size: 12px;
  color: var(--mini-muted);
}

.mc-actions {
  display: flex;
  align-items: center;
  gap: 6px;
}

.empty-box {
  padding: 48px 20px;
}

.pager-wrap {
  display: flex;
  justify-content: flex-end;
}
</style>
