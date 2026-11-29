<template>
  <a-modal
    :visible="visible"
    :title="`分享${assetType === 'REPORT' ? '多维探索' : '数据看板'} — ${assetName}`"
    ok-text="保存分享设置"
    :ok-loading="saving"
    @ok="handleSave"
    @cancel="emit('update:visible', false)"
  >
    <a-spin :loading="loading" style="width: 100%; display: block">
      <a-form :model="form" layout="vertical">
        <a-form-item label="可见范围">
          <a-radio-group v-model="form.shareScope" type="button">
            <a-radio value="PRIVATE">仅自己可见</a-radio>
            <a-radio value="USERS">指定成员可见</a-radio>
            <a-radio value="ALL">全员可见</a-radio>
          </a-radio-group>
        </a-form-item>

        <a-form-item v-if="form.shareScope === 'USERS'" label="选择分享对象">
          <a-select
            v-model="form.targetUsers"
            multiple
            allow-search
            allow-clear
            placeholder="勾选可以查看该内容的成员"
          >
            <a-option
              v-for="u in candidateUsers"
              :key="u.user_id"
              :value="u.user_id"
            >
              {{ u.display_name }} ({{ u.username }} · {{ u.role }})
            </a-option>
          </a-select>
        </a-form-item>

        <a-alert type="info" :show-icon="true">
          被分享人查看数据时，系统仍会严格按其自身的行级数据权限（RLS）自动过滤底层数据。
        </a-alert>
      </a-form>
    </a-spin>
  </a-modal>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { Message } from '@arco-design/web-vue'
import {
  getAssetShares,
  listShareableUsers,
  saveAssetShares,
  type AssetType,
  type ShareScope,
  type ShareableUser
} from '@/api/workbench'

const props = defineProps<{
  visible: boolean
  assetType: AssetType
  assetId: string
  assetName: string
}>()

const emit = defineEmits<{
  (e: 'update:visible', v: boolean): void
  (e: 'saved'): void
}>()

const loading = ref(false)
const saving = ref(false)
const users = ref<ShareableUser[]>([])
const ownerId = ref('')

const form = reactive<{ shareScope: ShareScope; targetUsers: string[] }>({
  shareScope: 'PRIVATE',
  targetUsers: []
})

const candidateUsers = computed(() => users.value.filter((u) => u.user_id !== ownerId.value))

watch(
  () => [props.visible, props.assetId, props.assetType],
  async ([vis]) => {
    if (!vis || !props.assetId) return
    loading.value = true
    try {
      const [uRes, sRes] = await Promise.all([
        listShareableUsers(),
        getAssetShares(props.assetType, props.assetId)
      ])
      users.value = uRes.users
      ownerId.value = sRes.share.ownerId
      form.shareScope = sRes.share.shareScope
      form.targetUsers = [...(sRes.share.targetUsers || [])]
    } catch (e: unknown) {
      Message.error((e as Error).message)
    } finally {
      loading.value = false
    }
  }
)

async function handleSave() {
  if (form.shareScope === 'USERS' && form.targetUsers.length === 0) {
    Message.warning('请至少选择一位分享成员，或改为「仅自己可见」')
    return false
  }
  saving.value = true
  try {
    await saveAssetShares({
      assetType: props.assetType,
      assetId: props.assetId,
      shareScope: form.shareScope,
      targetUsers: form.targetUsers
    })
    Message.success('分享设置已保存')
    emit('update:visible', false)
    emit('saved')
  } catch (e: unknown) {
    Message.error((e as Error).message)
    return false
  } finally {
    saving.value = false
  }
}
</script>
