<template>
  <div class="model-list-page">
    <!-- 顶部搜索与筛选条（支持上百个模型快速检索与分页） -->
    <div class="mini-card toolbar">
      <a-space wrap size="medium">
        <a-input-search
          v-model="keyword"
          placeholder="搜索模型名称、事实主表或 ID..."
          style="width: 280px"
          allow-clear
        />
        <a-select v-if="isAdmin" v-model="dsFilter" placeholder="按数据源筛选" style="width: 190px" allow-clear>
          <a-option value="">全部数据源</a-option>
          <a-option v-for="ds in datasources" :key="ds.ds_id" :value="ds.ds_id">
            {{ ds.ds_name }}
          </a-option>
        </a-select>
        <span class="count-tip">共 {{ filteredModels.length }} 个语义模型</span>
      </a-space>

      <a-space v-if="isAdmin">
        <a-button @click="router.push('/datasources')">管理数据源 / 导入 CSV</a-button>
        <a-button type="primary" @click="router.push('/models/new')">+ 新建数据模型</a-button>
      </a-space>
    </div>

    <!-- 全宽分页模型列表 -->
    <div class="mini-card table-card">
      <a-table
        :columns="columns"
        :data="filteredModels"
        :loading="loading"
        :pagination="pagination"
        :bordered="{ cell: true }"
        size="medium"
        @page-change="onPageChange"
        @page-size-change="onPageSizeChange"
      >
        <template #dset_name="{ record }">
          <a-link
            v-if="isAdmin"
            style="font-weight: 500"
            @click="router.push(`/models/${record.dset_id}`)"
          >
            {{ record.dset_name }}
          </a-link>
          <span v-else style="font-weight: 500">{{ record.dset_name }}</span>
        </template>
        <template #ds_type="{ record }">
          <a-tag color="arcoblue" size="small">{{ record.ds_type }}</a-tag>
        </template>
        <template #master_table="{ record }">
          <code class="tbl-code">{{ record.master_table }}</code>
        </template>
        <template #actions="{ record }">
          <a-space>
            <a-link v-if="isAdmin" @click="router.push(`/models/${record.dset_id}`)">编辑模型</a-link>
            <a-link @click="router.push({ path: '/explore', query: { modelId: record.dset_id } })">去探索</a-link>
            <a-popconfirm v-if="isAdmin" content="确认删除该语义模型？" @ok="handleDelete(record.dset_id)">
              <a-link status="danger">删除</a-link>
            </a-popconfirm>
          </a-space>
        </template>
      </a-table>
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
  pageSize: 10,
  pageSizeOptions: [10, 20, 50, 100],
  showTotal: true,
  showPageSize: true
})

function onPageChange(page: number) {
  pagination.current = page
}

function onPageSizeChange(size: number) {
  pagination.pageSize = size
  pagination.current = 1
}

const columns = [
  { title: '模型名称', slotName: 'dset_name', minWidth: 220 },
  { title: '模型 ID', dataIndex: 'dset_id', width: 170 },
  { title: '引擎类型', slotName: 'ds_type', width: 110, align: 'center' as const },
  { title: '事实主表', slotName: 'master_table', width: 190 },
  { title: '最近更新', dataIndex: 'updated_at', width: 200 },
  { title: '操作', slotName: 'actions', width: 210, align: 'center' as const }
]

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
  gap: 16px;
}

.toolbar {
  padding: 14px 20px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
}

.count-tip {
  font-size: 13px;
  color: var(--mini-muted);
}

.table-card {
  padding: 16px 20px;
}

.tbl-code {
  background: #f2f5fa;
  padding: 2px 6px;
  border-radius: 4px;
  font-size: 12px;
  color: #1d2129;
}
</style>
