<script setup lang="ts">
import { useRoute } from 'vue-router'
import { computed, onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowLeft, Delete, Download, Edit, Folder, FolderAdd, Refresh, Search, Upload, View } from '@element-plus/icons-vue'

import PageHeader from '@/components/PageHeader.vue'
import { listGroups, type GroupView } from '@/api/groups'
import {
  createFileFolder, listFileFolders, moveFileToFolder, type FileFolder,
  deleteFile, downloadFile, downloadTaskResults, getFileQuota, listFiles, listTrash, previewFile, purgeFile, renameFile,
  restoreFile, updateFileCategory, uploadFile, type FileCategory, type FileQuotaView, type FileView,
} from '@/api/files'
import { useSessionStore } from '@/stores/session'
import { apiErrorMessage, isDialogDismissal } from '@/api/errors'
import { fileBadgeInfo, formatDateTime24 } from '@/utils/ui'

const groups = ref<GroupView[]>([])
const route = useRoute()
const linkedGroupId = computed(() => typeof route.query.group === 'string' ? route.query.group : '')
const linkedItemId = computed(() => typeof route.query.item === 'string' ? route.query.item : '')
const linkedGroupUnavailable = computed(() => Boolean(linkedGroupId.value && !groups.value.some(group => group.id === linkedGroupId.value)))
const focusedId = computed(() => linkedGroupId.value === activeGroupId.value ? linkedItemId.value : '')
function selectLinkedGroup() {
  if (linkedGroupId.value && !linkedGroupUnavailable.value) activeGroupId.value = linkedGroupId.value
}
watch(linkedGroupId, selectLinkedGroup)

const files = ref<FileView[]>([])
const folders = ref<FileFolder[]>([])
const fileLoadError = ref('')
const folderLoadError = ref('')
const quotaUnavailable = ref(false)
const folderId = ref<string | null>(null)
const movingFile = ref<FileView>()
const moveTarget = ref('')
const moveVisible = ref(false)
const session = useSessionStore()
const activeGroupId = computed({
  get: () => session.activeGroupId ?? '',
  set: (value: string) => session.switchGroup(value || null),
})
const keyword = ref('')
const loading = ref(false)
const initializing = ref(true)
const uploading = ref(false)
const trashVisible = ref(false)
const trash = ref<FileView[]>([])
const quota = ref<FileQuotaView | null>(null)
const categoryFilter = ref<FileCategory | ''>('')
const uploadProgress = ref(0)
const fileInput = ref<HTMLInputElement>()
const previewVisible = ref(false)
const previewLoading = ref(false)
const previewName = ref('')
const previewUrl = ref('')
const previewText = ref('')
const previewKind = ref<'text' | 'image' | 'pdf' | 'other'>('other')

const activeGroup = computed(() => groups.value.find(g => g.id === activeGroupId.value))
const currentFolder = computed(() => folders.value.find(f => f.id === folderId.value) ?? null)

const filteredFiles = computed(() => {
  if (focusedId.value) return files.value.filter(file => file.id === focusedId.value)
  const query = keyword.value.trim().toLowerCase()
  return files.value.filter(file =>
    (folderLoadError.value ? folderId.value === null : (file.folderId ?? null) === folderId.value)
    && (!categoryFilter.value || file.category === categoryFilter.value)
    && (!query || file.name.toLowerCase().includes(query)),
  )
})

const quotaPercent = computed(() => quota.value ? Math.min(100, Math.round(quota.value.usedBytes * 100 / quota.value.limitBytes)) : 0)
const categoryText: Record<FileCategory, string> = {
  GENERAL: '通用', DOCUMENT: '文档', IMAGE: '图片', DATA: '数据', ARCHIVE: '压缩包', TASK_RESULT: '任务成果',
}

async function initialize() {
  try {
    groups.value = await listGroups()
    selectLinkedGroup()
    if (!groups.value.some(group => group.id === activeGroupId.value)) {
      activeGroupId.value = groups.value[0]?.id ?? ''
    } else if (activeGroupId.value) {
      await refresh(activeGroupId.value)
    }
  } catch { ElMessage.error('小组列表加载失败') }
  finally { initializing.value = false }
}

let loadVersion = 0

async function refresh(groupId = activeGroupId.value) {
  if (groupId !== activeGroupId.value) return
  const version = ++loadVersion
  loading.value = Boolean(groupId)
  if (!groupId) return
  const [fileResult, quotaResult, folderResult] = await Promise.allSettled([
    listFiles(groupId), getFileQuota(groupId), listFileFolders(groupId),
  ])
  if (version !== loadVersion || groupId !== activeGroupId.value) return

  fileLoadError.value = fileResult.status === 'rejected'
    ? apiErrorMessage(fileResult.reason, '文件列表加载失败，请重试') : ''
  folderLoadError.value = folderResult.status === 'rejected'
    ? '当前无法读取文件夹，暂时显示本组所有文件。' : ''
  quotaUnavailable.value = quotaResult.status === 'rejected'
  files.value = fileResult.status === 'fulfilled' ? fileResult.value : []
  folders.value = folderResult.status === 'fulfilled' ? folderResult.value : []
  quota.value = quotaResult.status === 'fulfilled' ? quotaResult.value : null
  if (folderId.value && !folders.value.some(folder => folder.id === folderId.value)) folderId.value = null
  loading.value = false
}

async function downloadResults() {
  if (!activeGroupId.value) return
  try { await downloadTaskResults(activeGroupId.value); ElMessage.success('已验收成果已打包下载') }
  catch { ElMessage.error('任务成果打包失败') }
}

async function chooseFile(event: Event) {
  const input = event.target as HTMLInputElement
  const selected = input.files?.[0]
  if (!selected) return
  uploading.value = true
  uploadProgress.value = 0
  try {
    await uploadFile(activeGroupId.value, selected, (percent) => uploadProgress.value = percent, folderId.value ?? undefined)
    ElMessage.success('文件上传成功')
    await refresh()
  } catch (error: unknown) { ElMessage.error(apiErrorMessage(error, '文件上传失败')) }
  finally { uploading.value = false; input.value = '' }
}

async function newFolder() {
  const groupId = activeGroupId.value
  try {
    const result = await ElMessageBox.prompt('输入文件夹名称', '新建文件夹', {
      inputValidator: value => Boolean(value?.trim()) && value.trim().length <= 80 || '请输入 1 至 80 字的名称',
    })
    const folder = await createFileFolder(groupId, result.value.trim())
    if (groupId !== activeGroupId.value) return
    await refresh(groupId)
    if (groupId === activeGroupId.value) folderId.value = folder.id
  } catch (error: unknown) {
    if (!isDialogDismissal(error)) ElMessage.error(apiErrorMessage(error, '新建文件夹失败'))
  }
}

function openMove(file: FileView) {
  movingFile.value = file
  moveTarget.value = file.folderId ?? ''
  moveVisible.value = true
}

async function saveMove() {
  const file = movingFile.value
  if (!file) return
  try {
    await moveFileToFolder(file.id, moveTarget.value || null)
    moveVisible.value = false
    await refresh(file.groupId)
    ElMessage.success('文件已移动')
  } catch (error: unknown) {
    ElMessage.error(apiErrorMessage(error, '移动文件失败'))
  }
}

async function editName(file: FileView) {
  try {
    const result = await ElMessageBox.prompt('输入新的显示名称', '重命名文件', {
      inputValue: file.name, inputValidator: (value) => Boolean(value?.trim()) || '文件名不能为空',
    })
    await renameFile(file.id, result.value)
    ElMessage.success('文件名已更新')
    await refresh()
  } catch (error: unknown) {
    if (!isDialogDismissal(error)) ElMessage.error(apiErrorMessage(error, '重命名失败'))
  }
}

async function remove(file: FileView) {
  try {
    await ElMessageBox.confirm(`将“${file.name}”移入回收站？`, '删除文件', { type: 'warning' })
    await deleteFile(file.id)
    ElMessage.success('文件已移入回收站')
    await refresh()
  } catch (error: unknown) {
    if (!isDialogDismissal(error)) ElMessage.error(apiErrorMessage(error, '删除失败'))
  }
}

async function changeCategory(file: FileView, category: FileCategory) {
  try { await updateFileCategory(file.id, category); await refresh() }
  catch (error: unknown) { ElMessage.error(apiErrorMessage(error, '分类更新失败')) }
}

function clearPreviewUrl() {
  if (previewUrl.value) URL.revokeObjectURL(previewUrl.value)
  previewUrl.value = ''
}

let previewVersion = 0

async function openPreview(file: FileView) {
  const version = ++previewVersion
  const current = () => version === previewVersion && previewVisible.value && activeGroupId.value === file.groupId
  clearPreviewUrl()
  previewName.value = file.name
  previewText.value = ''
  previewKind.value = file.contentType?.startsWith('image/') ? 'image'
    : file.contentType === 'application/pdf' ? 'pdf'
      : file.contentType?.startsWith('text/') || /\.(txt|md|csv)$/i.test(file.name) ? 'text' : 'other'
  previewVisible.value = true
  previewLoading.value = true
  try {
    const blob = await previewFile(file)
    if (!current()) return
    if (previewKind.value === 'text') {
      const content = await blob.text()
      if (current()) previewText.value = content
    } else if (previewKind.value === 'image' || previewKind.value === 'pdf') {
      previewUrl.value = URL.createObjectURL(blob)
    }
  } catch (error: unknown) {
    if (current()) {
      previewVisible.value = false
      ElMessage.error(apiErrorMessage(error, '文件预览失败'))
    }
  } finally {
    if (version === previewVersion) previewLoading.value = false
  }
}

function closePreview() {
  clearPreviewUrl()
  previewText.value = ''
}

async function openTrash() {
  if (!activeGroupId.value) return
  const groupId = activeGroupId.value
  try {
    const result = await listTrash(groupId)
    if (groupId !== activeGroupId.value) return
    trash.value = result
    trashVisible.value = true
  } catch {
    if (groupId === activeGroupId.value) ElMessage.error('回收站加载失败')
  }
}

async function restore(item: FileView) {
  try { await restoreFile(item.id); trash.value = await listTrash(activeGroupId.value); await refresh(); ElMessage.success('文件已恢复') }
  catch (error: unknown) { ElMessage.error(apiErrorMessage(error, '恢复失败')) }
}

async function purge(item: FileView) {
  try {
    await ElMessageBox.confirm(`永久删除“${item.name}”？此操作不可恢复。`, '永久删除', { type: 'error' })
    await purgeFile(item.id)
    trash.value = await listTrash(activeGroupId.value)
    ElMessage.success('文件已永久删除')
  } catch (error: unknown) {
    if (!isDialogDismissal(error)) ElMessage.error(apiErrorMessage(error, '永久删除失败'))
  }
}

function formatSize(bytes: number) {
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 ** 2) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / 1024 ** 2).toFixed(1)} MB`
}

watch(activeGroupId, groupId => {
  trashVisible.value = previewVisible.value = false
  previewVersion++
  closePreview()
  files.value = []
  folders.value = []
  fileLoadError.value = folderLoadError.value = ''
  quotaUnavailable.value = false
  folderId.value = null
  moveVisible.value = false
  quota.value = null
  void refresh(groupId)
}, { flush: 'sync' })
onMounted(initialize)
</script>

<template>
  <PageHeader
    title="共享资料库"
    subtitle="文件按小组隔离存储，支持文件夹整理、在线预览与已验收成果一键归档下载。"
  >
    <template #badge>
      <span v-if="activeGroup" class="tt-pill tt-pill--brand">{{ activeGroup.name }}</span>
    </template>
    <template #actions>
      <input ref="fileInput" class="hidden-input" type="file" @change="chooseFile">
      <el-button :icon="FolderAdd" :disabled="!activeGroupId || loading || !!folderLoadError" @click="newFolder">
        新建文件夹
      </el-button>
      <el-button :icon="Download" :disabled="!activeGroupId" @click="downloadResults">
        打包已验收成果
      </el-button>
      <el-button :icon="Delete" :disabled="!activeGroupId" @click="openTrash">
        回收站
      </el-button>
      <el-button type="primary" :icon="Upload" :loading="uploading" :disabled="!activeGroupId" @click="fileInput?.click()">
        上传文件
      </el-button>
    </template>
  </PageHeader>

  <div class="tt-alert-stack">
    <el-alert v-if="!initializing && linkedGroupUnavailable" title="链接对应的小组已无法访问" type="warning" :closable="false" />
    <div v-if="linkedItemId" class="tt-focus-bar">
      <span>当前正在定位查看指定文件</span>
      <router-link :to="$route.path">返回完整列表</router-link>
    </div>
    <el-progress v-if="uploading" :percentage="uploadProgress" class="upload-progress" />
    <el-alert v-if="!loading && folderLoadError" type="warning" :closable="false" :title="folderLoadError" />
    <div v-if="!loading && (folderLoadError || quotaUnavailable || fileLoadError)" style="display: flex; align-items: center; gap: 10px">
      <span v-if="quotaUnavailable" class="muted">容量信息暂不可用</span>
      <el-button size="small" :icon="Refresh" @click="refresh()">重新加载</el-button>
    </div>
  </div>

  <div v-if="!initializing && activeGroupId" class="file-top-meta">
    <nav class="folder-breadcrumb" aria-label="资料库目录路径">
      <button
        type="button"
        class="breadcrumb-btn"
        :class="{ 'is-current': !folderId }"
        :disabled="!folderId"
        @click="folderId = null"
      >
        <el-icon><Folder /></el-icon>
        <span>根目录</span>
      </button>
      <template v-if="currentFolder">
        <span class="breadcrumb-sep">/</span>
        <span class="breadcrumb-btn is-current">{{ currentFolder.name }}</span>
        <el-button size="small" text type="primary" :icon="ArrowLeft" @click="folderId = null">
          返回根目录
        </el-button>
      </template>
    </nav>

    <div v-if="quota" class="file-quota-inline">
      <span>已用 {{ formatSize(quota.usedBytes) }} / {{ formatSize(quota.limitBytes) }}</span>
      <el-progress :percentage="quotaPercent" :stroke-width="6" :show-text="false" />
    </div>
  </div>

  <div v-if="!initializing && activeGroupId && !focusedId" class="tt-filter-bar">
    <div class="tt-filter-inputs" style="flex-wrap: wrap">
      <el-select
        v-if="!folderLoadError"
        :model-value="folderId ?? ''"
        aria-label="切换文件夹"
        @change="folderId = $event || null"
      >
        <el-option label="根目录" value="" />
        <el-option v-for="folder in folders" :key="folder.id" :label="folder.name" :value="folder.id" />
      </el-select>
      <el-select v-model="categoryFilter" clearable placeholder="全部分类" aria-label="文件分类筛选">
        <el-option v-for="(label, value) in categoryText" :key="value" :label="label" :value="value" />
      </el-select>
    </div>
    <div class="tt-filter-inputs">
      <el-input v-model="keyword" clearable :prefix-icon="Search" placeholder="按文件名搜索" aria-label="按文件名搜索" />
    </div>
  </div>

  <section
    v-if="!initializing && !loading && !folderId && !focusedId && !folderLoadError && folders.length"
    class="folder-grid"
    aria-label="文件夹列表"
  >
    <button
      v-for="folder in folders"
      :key="folder.id"
      type="button"
      class="folder-card"
      @click="folderId = folder.id"
    >
      <span class="folder-card__icon"><el-icon><Folder /></el-icon></span>
      <span class="folder-card__name">{{ folder.name }}</span>
    </button>
  </section>

  <el-skeleton v-if="initializing || loading" :rows="5" animated class="tt-surface" style="padding: 20px" />
  <el-empty v-else-if="groups.length === 0" class="tt-surface" description="请先创建或加入小组" />
  <el-alert v-else-if="fileLoadError" type="error" :closable="false" :title="fileLoadError" />
  <el-empty
    v-else-if="filteredFiles.length === 0"
    class="tt-surface"
    :description="focusedId ? '该文件不存在或已无法访问' : '当前位置还没有匹配的文件'"
  />

  <template v-else>
    <div class="file-table-wrap desktop-file-table">
      <el-table :data="filteredFiles">
        <el-table-column label="文件名" min-width="260">
          <template #default="{ row }">
            <div class="file-cell-name">
              <span class="tt-file-badge" :class="fileBadgeInfo(row.name, row.category).tone">
                {{ fileBadgeInfo(row.name, row.category).ext }}
              </span>
              <strong>{{ row.name }}</strong>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="版本" width="76">
          <template #default="scope"><el-tag size="small" effect="plain">v{{ scope.row.versionNo }}</el-tag></template>
        </el-table-column>
        <el-table-column label="分类" width="132">
          <template #default="scope">
            <el-select
              v-if="scope.row.canManage"
              :model-value="scope.row.category"
              size="small"
              aria-label="修改文件分类"
              @change="changeCategory(scope.row, $event)"
            >
              <el-option v-for="(label, value) in categoryText" :key="value" :label="label" :value="value" />
            </el-select>
            <el-tag v-else size="small" type="info" effect="plain">{{ categoryText[scope.row.category as FileCategory] }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="大小" width="96">
          <template #default="scope">{{ formatSize(scope.row.sizeBytes) }}</template>
        </el-table-column>
        <el-table-column label="上传者" width="120">
          <template #default="{ row }">
            <router-link :to="{ name: 'member-profile', params: { groupId: row.groupId, userId: row.uploadedBy } }">
              {{ row.uploaderName }}
            </router-link>
          </template>
        </el-table-column>
        <el-table-column label="上传时间" width="175">
          <template #default="scope">{{ formatDateTime24(scope.row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="280" fixed="right">
          <template #default="scope">
            <el-button v-if="scope.row.previewable" size="small" text :icon="View" @click="openPreview(scope.row)">预览</el-button>
            <el-button size="small" text type="primary" :icon="Download" @click="downloadFile(scope.row)">下载</el-button>
            <el-button v-if="scope.row.canManage" size="small" text :icon="Edit" @click="editName(scope.row)">改名</el-button>
            <el-button v-if="scope.row.canManage && !folderLoadError" size="small" text @click="openMove(scope.row)">移动</el-button>
            <el-button v-if="scope.row.canManage" size="small" text type="danger" :icon="Delete" @click="remove(scope.row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <section class="mobile-file-list">
      <article v-for="file in filteredFiles" :key="file.id" class="mobile-file-card">
        <div class="mobile-file-title">
          <div class="file-cell-name">
            <span class="tt-file-badge" :class="fileBadgeInfo(file.name, file.category).tone">
              {{ fileBadgeInfo(file.name, file.category).ext }}
            </span>
            <strong>{{ file.name }}</strong>
          </div>
          <el-tag size="small" effect="plain">v{{ file.versionNo }}</el-tag>
        </div>
        <dl>
          <div><dt>分类</dt><dd>{{ categoryText[file.category] }}</dd></div>
          <div><dt>大小</dt><dd>{{ formatSize(file.sizeBytes) }}</dd></div>
          <div>
            <dt>上传者</dt>
            <dd>
              <router-link :to="{ name: 'member-profile', params: { groupId: file.groupId, userId: file.uploadedBy } }">
                {{ file.uploaderName }}
              </router-link>
            </dd>
          </div>
          <div><dt>上传时间</dt><dd>{{ formatDateTime24(file.createdAt) }}</dd></div>
        </dl>
        <div class="mobile-file-actions">
          <el-button v-if="file.previewable" size="small" :icon="View" @click="openPreview(file)">预览</el-button>
          <el-button size="small" type="primary" plain :icon="Download" @click="downloadFile(file)">下载</el-button>
          <el-button v-if="file.canManage && !folderLoadError" size="small" @click="openMove(file)">移动</el-button>
          <el-button v-if="file.canManage" size="small" :icon="Edit" @click="editName(file)">改名</el-button>
          <el-button v-if="file.canManage" size="small" type="danger" plain :icon="Delete" @click="remove(file)">删除</el-button>
        </div>
      </article>
    </section>
  </template>

  <el-dialog v-model="previewVisible" :title="`预览：${previewName}`" width="min(900px, 92vw)" destroy-on-close @closed="closePreview">
    <el-skeleton v-if="previewLoading" :rows="8" animated />
    <pre v-else-if="previewKind === 'text'" class="text-preview">{{ previewText }}</pre>
    <img v-else-if="previewKind === 'image' && previewUrl" class="image-preview" :src="previewUrl" :alt="previewName">
    <iframe v-else-if="previewKind === 'pdf' && previewUrl" class="pdf-preview" :src="previewUrl" :title="previewName" />
    <el-empty v-else description="该格式暂不支持在线预览，请下载后查看" />
    <template #footer><el-button @click="previewVisible = false">关闭</el-button></template>
  </el-dialog>

  <el-dialog v-model="trashVisible" title="资料库回收站" width="min(760px, 94vw)">
    <el-empty v-if="trash.length === 0" description="回收站为空" />
    <el-table v-else :data="trash" max-height="420">
      <el-table-column prop="name" label="文件名" min-width="200" />
      <el-table-column label="删除时间" width="175">
        <template #default="scope">{{ scope.row.deletedAt ? formatDateTime24(scope.row.deletedAt) : '-' }}</template>
      </el-table-column>
      <el-table-column label="操作" width="180">
        <template #default="scope">
          <el-button size="small" text type="primary" :icon="Refresh" @click="restore(scope.row)">恢复</el-button>
          <el-button size="small" text type="danger" :icon="Delete" @click="purge(scope.row)">永久删除</el-button>
        </template>
      </el-table-column>
    </el-table>
    <template #footer><el-button @click="trashVisible = false">关闭</el-button></template>
  </el-dialog>

  <el-dialog v-model="moveVisible" title="移动文件" width="min(420px, 92vw)">
    <el-form label-position="top">
      <el-form-item :label="`将“${movingFile?.name ?? ''}”移动至`">
        <el-select v-model="moveTarget" aria-label="目标文件夹" style="width: 100%">
          <el-option label="根目录" value="" />
          <el-option v-for="folder in folders" :key="folder.id" :label="folder.name" :value="folder.id" />
        </el-select>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="moveVisible = false">取消</el-button>
      <el-button type="primary" @click="saveMove">确认移动</el-button>
    </template>
  </el-dialog>
</template>
