<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { CopyDocument, Delete, Link, Refresh, Upload } from '@element-plus/icons-vue'
import PageHeader from '@/components/PageHeader.vue'
import { cancelTransfer, createTransfer, listTransfers, type TransferView } from '@/api/transfers'
import { apiErrorMessage, isDialogDismissal } from '@/api/errors'
import { formatDateTime24 } from '@/utils/ui'

const items = ref<TransferView[]>([])
const fileInput = ref<HTMLInputElement>()
const file = ref<File>()
const validHours = ref(24)
const maxDownloads = ref(1)
const loading = ref(false)
const listLoading = ref(false)
const newCode = ref('')
const newTransferId = ref('')
const isLocalAddress = ['localhost', '127.0.0.1', '[::1]'].includes(window.location.hostname)
const pickupLink = computed(() => newCode.value ? `${window.location.origin}/pickup/${newCode.value}` : '')

async function refresh() {
  listLoading.value = true
  try {
    items.value = await listTransfers()
  } catch {
    ElMessage.error('中转记录加载失败')
  } finally {
    listLoading.value = false
  }
}

function choose(event: Event) {
  file.value = (event.target as HTMLInputElement).files?.[0]
}

async function create() {
  if (!file.value) return ElMessage.warning('请先选择文件')
  loading.value = true
  try {
    const result = await createTransfer(file.value, validHours.value, maxDownloads.value)
    newTransferId.value = result.id
    newCode.value = result.pickupCode ?? ''
    ElMessage.success('取件码已生成')
    file.value = undefined
    if (fileInput.value) fileInput.value.value = ''
    await refresh()
  } catch (error: unknown) {
    ElMessage.error(apiErrorMessage(error, '创建失败'))
  } finally {
    loading.value = false
  }
}

async function copy(value: string, label: string) {
  try {
    await navigator.clipboard.writeText(value)
    ElMessage.success(`${label}已复制`)
  } catch {
    await ElMessageBox.alert(value, `请手动复制${label}`)
  }
}

async function cancel(item: TransferView) {
  try {
    await ElMessageBox.confirm('取消后取件码将立即失效，是否继续？', '取消中转', { type: 'warning' })
    await cancelTransfer(item.id)
    if (newTransferId.value === item.id) {
      newTransferId.value = ''
      newCode.value = ''
    }
    ElMessage.success('中转已取消')
    await refresh().catch(() => ElMessage.warning('中转已取消，记录刷新失败'))
  } catch (error: unknown) {
    if (!isDialogDismissal(error)) ElMessage.error(apiErrorMessage(error, '取消中转失败'))
  }
}

function formatFileSize(bytes: number) {
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`
}

const statusText: Record<string, string> = {
  ACTIVE: '可取件', CANCELLED: '已取消', EXPIRED: '已过期', EXHAUSTED: '次数用尽', CLEANED: '已清理',
}

void refresh()
</script>

<template>
  <PageHeader
    title="临时文件中转"
    subtitle="设置有效期和下载次数，将取件码或二维码发给接收方。持码者无需登录即可下载，请私下分享"
  >
    <template #actions>
      <el-button :icon="Link" @click="$router.push('/pickup')">前往取件页</el-button>
    </template>
  </PageHeader>

  <div class="tool-grid">
    <el-card class="tool-panel">
      <template #header>
        <div style="display: flex; align-items: center; justify-content: space-between">
          <strong>创建中转</strong>
          <span class="muted">单次私密传输</span>
        </div>
      </template>

      <input ref="fileInput" type="file" class="hidden-input" @change="choose">
      <button type="button" class="dropzone-btn" @click="fileInput?.click()">
        <el-icon size="24"><Upload /></el-icon>
        <strong>{{ file?.name ?? '点击选择要中转的文件' }}</strong>
        <span>{{ file ? `文件大小：${formatFileSize(file.size)} · 点击可重新选择` : '支持文档、压缩包、图片等任意常用文件' }}</span>
      </button>

      <div class="compact-form">
        <label>
          有效小时（1–168）
          <el-input-number v-model="validHours" :min="1" :max="168" />
        </label>
        <label>
          最多下载次数（1–100）
          <el-input-number v-model="maxDownloads" :min="1" :max="100" />
        </label>
      </div>

      <el-button type="primary" :loading="loading" class="full-button" @click="create">
        生成取件码
      </el-button>

      <div v-if="newCode" class="pickup-code">
        <span>本次取件码（仅展示一次，请及时保存或分享）</span>
        <strong>{{ newCode }}</strong>
        <el-button
          :icon="CopyDocument"
          circle
          aria-label="复制取件码"
          title="复制取件码"
          @click="copy(newCode, '取件码')"
        />
        <img class="pickup-qr" :src="`/api/v1/pickup/${newCode}/qr`" alt="取件二维码">
        <div style="grid-column: 1 / -1; display: flex; justify-content: center">
          <el-button text type="primary" :icon="Link" @click="copy(pickupLink, '取件链接')">
            复制匿名取件链接
          </el-button>
        </div>
        <p v-if="isLocalAddress" class="muted" style="grid-column: 1 / -1; margin: 0; text-align: center">
          给其他设备发送链接前，请通过本机局域网地址打开中转页。
        </p>
      </div>
    </el-card>

    <el-card class="tool-panel">
      <template #header>
        <div style="display: flex; align-items: center; justify-content: space-between; gap: 8px">
          <div style="display: flex; align-items: center; gap: 8px">
            <strong>中转记录</strong>
            <span class="tt-pill">{{ items.length }}</span>
          </div>
          <el-button size="small" text :icon="Refresh" :loading="listLoading" @click="refresh">刷新</el-button>
        </div>
      </template>

      <el-skeleton v-if="listLoading && !items.length" :rows="4" animated />
      <el-empty v-else-if="!items.length" description="还没有中转记录" />
      <div v-else>
        <div v-for="item in items" :key="item.id" class="utility-row">
          <div>
            <div style="display: flex; align-items: center; gap: 8px; flex-wrap: wrap">
              <strong>{{ item.fileName }}</strong>
              <span class="tt-pill" :class="item.status === 'ACTIVE' ? 'tt-pill--success' : ''">
                {{ statusText[item.status] ?? item.status }}
              </span>
            </div>
            <span>
              已下载 {{ item.downloadCount }}/{{ item.maxDownloads }} · {{ formatDateTime24(item.expiresAt) }} 到期
            </span>
          </div>
          <el-button
            v-if="item.status === 'ACTIVE'"
            size="small"
            text
            type="danger"
            :icon="Delete"
            @click="cancel(item)"
          >
            撤销
          </el-button>
        </div>
      </div>
    </el-card>
  </div>
</template>
