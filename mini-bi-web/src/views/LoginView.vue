<template>
  <div class="login-page">
    <div class="mini-card login-card">
      <div class="login-logo">
        <MiniBiLogo />
        <div class="login-sub">轻量级单 JAR 自助多维分析平台</div>
      </div>

      <a-form :model="form" layout="vertical" @submit="handleLogin">
        <a-form-item label="用户名" required>
          <a-input v-model="form.username" placeholder="请输入用户名" size="large" allow-clear />
        </a-form-item>
        <a-form-item label="密码" required>
          <a-input-password v-model="form.password" placeholder="请输入密码" size="large" @press-enter="handleLogin" />
        </a-form-item>
        <a-button type="primary" long size="large" :loading="loading" @click="handleLogin">
          登录 Mini BI
        </a-button>
      </a-form>

      <div class="demo-box">
        <div class="demo-title">一键切换内置演示账号（体验真实行级数据权限 RLS）：</div>
        <div class="demo-list">
          <div class="demo-pill" @click="quickFill('admin', 'admin123')">
            <strong>admin</strong>
            <span>系统管理员 · 全量数据 + 权限管理</span>
          </div>
          <div class="demo-pill" @click="quickFill('east_mgr', '123456')">
            <strong>east_mgr</strong>
            <span>华东区经理 · 仅可见华东 (R1)</span>
          </div>
          <div class="demo-pill" @click="quickFill('north_mgr', '123456')">
            <strong>north_mgr</strong>
            <span>只读查看员 · 华东/华北 (R1,R2)</span>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Message } from '@arco-design/web-vue'
import MiniBiLogo from '@/components/MiniBiLogo.vue'
import { loginApi } from '@/api/auth'

const router = useRouter()
const loading = ref(false)
const form = reactive({
  username: 'admin',
  password: ''
})

function quickFill(u: string, p: string) {
  form.username = u
  form.password = p
}

async function handleLogin() {
  if (!form.username.trim() || !form.password) {
    Message.warning('请输入用户名和密码')
    return
  }
  loading.value = true
  try {
    const res = await loginApi(form.username.trim(), form.password)
    Message.success(`欢迎回来，${res.user.displayName}`)
    router.replace('/workbench')
  } catch (e: unknown) {
    Message.error((e as Error).message)
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.login-page {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #edf4ff 0%, #f5f8fc 100%);
  padding: 20px;
}

.login-card {
  width: 420px;
  max-width: 100%;
  padding: 32px 30px 26px;
}

.login-logo {
  display: flex;
  flex-direction: column;
  align-items: center;
  margin-bottom: 24px;
}

.login-sub {
  font-size: 13px;
  color: var(--mini-muted);
  margin-top: 8px;
}

.demo-box {
  margin-top: 22px;
  padding-top: 16px;
  border-top: 1px solid var(--mini-border);
}

.demo-title {
  font-size: 12px;
  color: var(--mini-muted);
  margin-bottom: 10px;
}

.demo-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.demo-pill {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 8px 12px;
  border-radius: 6px;
  background: #f5f8ff;
  border: 1px solid #dbe7fb;
  font-size: 12px;
  cursor: pointer;
  transition: background 0.15s, border-color 0.15s;
}

.demo-pill:hover {
  background: #e8f3ff;
  border-color: #94bfff;
}

.demo-pill strong {
  color: #165dff;
}

.demo-pill span {
  color: #4e5969;
}
</style>
