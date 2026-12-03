<script setup lang="ts">
import { ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Download, Search } from '@element-plus/icons-vue'
import { downloadPickup, inspectPickup, type PickupView } from '@/api/transfers'
import { apiErrorMessage } from '@/api/errors'
import { formatDateTime24 } from '@/utils/ui'

const route = useRoute()
const router = useRouter()
const code = ref('')
const result = ref<{ code: string; item: PickupView }>()
const loading = ref(false)
const downloading = ref(false)
let requestId = 0

watch(code, () => {
  requestId++
  result.value = undefined
  loading.value = false
}, { flush: 'sync' })

async function inspect() {
  const submittedCode = code.value.trim()
  if (!submittedCode || downloading.value) return
  const id = ++requestId
  loading.value = true
  result.value = undefined
  try {
    const item = await inspectPickup(submittedCode)
    if (id === requestId) result.value = { code: submittedCode, item }
  } catch (error: unknown) {
    if (id === requestId) ElMessage.error(apiErrorMessage(error, '取件码不可用'))
  } finally {
    if (id === requestId) loading.value = false
  }
}

async function download() {
  const selected = result.value
  if (!selected || downloading.value) return
  downloading.value = true
  try {
    await downloadPickup(selected.code, selected.item.fileName)
    const remaining = selected.item.remainingDownloads - 1
    if (result.value === selected) {
      if (remaining > 0) selected.item.remainingDownloads = remaining
      else result.value = undefined
    }
  } catch (error: unknown) {
    ElMessage.error(apiErrorMessage(error, '下载失败'))
  } finally {
    downloading.value = false
  }
}

watch(() => route.params.code, value => {
  code.value = String(value ?? '')
  if (code.value) void inspect()
}, { immediate: true })
</script>

<template>
  <main class="pickup-page">
    <div class="pickup-shell">
      <div style="display: flex; align-items: center; gap: 10px">
        <div class="brand-mark">取</div>
        <span class="tt-pill tt-pill--brand">免登录匿名取件</span>
      </div>
      <h1>凭取件码提取文件</h1>
      <p>输入发送方分享的 10 位取件码，核对文件信息后即可在有效期内直接下载。</p>

      <div class="pickup-search">
        <el-input
          v-model="code"
          maxlength="10"
          size="large"
          clearable
          placeholder="请输入 10 位取件码"
          aria-label="10 位取件码"
          @keyup.enter="inspect"
        />
        <el-button type="primary" size="large" :icon="Search" :loading="loading" @click="inspect">
          查询文件
        </el-button>
      </div>

      <div v-if="result" class="pickup-result">
        <div>
          <strong>{{ result.item.fileName }}</strong>
          <div style="margin-top: 4px">
            <span>剩余可下载 {{ result.item.remainingDownloads }} 次 · {{ formatDateTime24(result.item.expiresAt) }} 到期</span>
          </div>
        </div>
        <el-button type="primary" :loading="downloading" :icon="Download" @click="download">
          立即下载文件
        </el-button>
      </div>

      <el-button text class="back-login" @click="router.push('/')">
        返回协作工作台
      </el-button>
    </div>
  </main>
</template>
