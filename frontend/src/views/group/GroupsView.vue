<script setup lang="ts">
import { useRoute, useRouter } from 'vue-router'
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Delete, Edit, Key, Plus, Promotion, Setting } from '@element-plus/icons-vue'

import PageHeader from '@/components/PageHeader.vue'
import { avatarInitial, avatarStyle, formatDateTime24, formatPermission } from '@/utils/ui'
import {
  cancelInvitation, createGroup, createInvitation, grantPermission, joinGroup, leaveGroup,
  listGroups, listInvitations, listMembers, removeMember, revokePermission, transferLeadership, updateMyGroupNickname,
  type GroupView, type InvitationView, type MemberView, type PermissionType,
} from '@/api/groups'
import { useSessionStore } from '@/stores/session'
import { apiErrorMessage, isDialogDismissal } from '@/api/errors'

const loading = ref(true)
const creating = ref(false)
const dialogVisible = ref(false)
const joinVisible = ref(false)
const invitationDeadline = ref<Date | null>(null)
const invitationVisible = ref(false)
const permissionVisible = ref(false)
const invitations = ref<InvitationView[]>([])
const invitationGroupId = ref('')
const joinCode = ref('')
const permissionTarget = ref<{ groupId: string; member: MemberView } | null>(null)
const selectedPermissions = ref<PermissionType[]>([])
const groups = ref<GroupView[]>([])
const session = useSessionStore()
const members = ref<Record<string, MemberView[]>>({})
const router = useRouter()
const detailId = String(useRoute().params.groupId ?? '')
const current = computed(() => groups.value.find(group => group.id === detailId))
const query = ref('')
const memberError = ref(false)
const results = computed(() => {
  const term = query.value.trim().toLowerCase()
  return (members.value[detailId] ?? []).filter(member =>
    [member.groupNickname, member.nickname, member.account].some(value => value?.toLowerCase().includes(term)))
})
const form = reactive({ name: '', description: '' })
const permissionOptions: { value: PermissionType; label: string }[] = [
  { value: 'MEMBER_MANAGE', label: '成员管理' },
  { value: 'TASK_CREATE', label: '发布任务' },
  { value: 'TASK_REVIEW', label: '审核成果' },
  { value: 'FILE_MANAGE', label: '管理文件' },
  { value: 'GROUP_ANNOUNCE', label: '发布公告' },
]

function announceGroupChange() {
  window.dispatchEvent(new Event('groups-changed'))
}

function canManageMembers(group: GroupView) {
  return group.myRole === 'LEADER' || group.myPermissions.includes('MEMBER_MANAGE')
}

async function refresh() {
  loading.value = true
  try { groups.value = await listGroups() }
  catch { ElMessage.error('小组列表加载失败') }
  finally { loading.value = false }
}

async function submitGroup() {
  if (!form.name.trim()) return ElMessage.warning('请输入小组名称')
  creating.value = true
  try {
    await createGroup(form.name, form.description)
    Object.assign(form, { name: '', description: '' })
    dialogVisible.value = false
    ElMessage.success('小组创建成功')
    await refresh()
    announceGroupChange()
  } catch (error: unknown) {
    ElMessage.error(apiErrorMessage(error, '创建失败'))
  } finally { creating.value = false }
}

async function editMyNickname(groupId: string, member: MemberView) {
  try {
    const result = await ElMessageBox.prompt('留空时使用个人昵称。', '修改组内昵称', {
      inputValue: member.groupNickname ?? '',
      inputValidator: (value) => (value ?? '').trim().length <= 30 || '组内昵称最多 30 字',
    })
    await updateMyGroupNickname(groupId, (result.value ?? '').trim())
    members.value[groupId] = await listMembers(groupId)
    ElMessage.success('组内昵称已更新')
  } catch (error: unknown) {
    if (!isDialogDismissal(error)) ElMessage.error(apiErrorMessage(error, '更新组内昵称失败'))
  }
}

async function loadRoster() {
  memberError.value = false
  try { members.value[detailId] = await listMembers(detailId) }
  catch { memberError.value = true }
}

onMounted(async () => {
  await refresh()
  if (current.value && router.currentRoute.value.params.groupId === detailId) {
    session.switchGroup(detailId)
    await loadRoster()
  }
})

async function showInvitations(groupId: string) {
  invitationDeadline.value = new Date(Date.now() + 72 * 3600000)
  invitationGroupId.value = groupId
  invitationVisible.value = true
  try {
    invitations.value = await listInvitations(groupId)
  } catch (error: unknown) { ElMessage.error(apiErrorMessage(error, '邀请码加载失败')) }
}

async function addInvitation() {
  try {
    if (!invitationDeadline.value || invitationDeadline.value.getTime() <= Date.now()) {
      return ElMessage.warning('请选择未来的截止时间')
    }
    await createInvitation(invitationGroupId.value, invitationDeadline.value.toISOString())
    invitations.value = await listInvitations(invitationGroupId.value)
    ElMessage.success('新邀请码已生成')
  } catch (error: unknown) { ElMessage.error(apiErrorMessage(error, '无法创建邀请码')) }
}

async function cancelInvite(invitation: InvitationView) {
  try {
    await ElMessageBox.confirm(`取消邀请码 ${invitation.code}？`, '取消邀请', { type: 'warning' })
    await cancelInvitation(invitationGroupId.value, invitation.id)
    invitations.value = await listInvitations(invitationGroupId.value)
  } catch (error: unknown) {
    if (!isDialogDismissal(error)) ElMessage.error(apiErrorMessage(error, '取消失败'))
  }
}

async function submitJoin() {
  if (!joinCode.value.trim()) return
  try {
    await joinGroup(joinCode.value)
    joinVisible.value = false
    joinCode.value = ''
    ElMessage.success('已加入小组')
    await refresh()
    announceGroupChange()
  } catch (error: unknown) { ElMessage.error(apiErrorMessage(error, '加入失败')) }
}

function openPermissions(groupId: string, member: MemberView) {
  permissionTarget.value = { groupId, member }
  selectedPermissions.value = [...member.permissions] as PermissionType[]
  permissionVisible.value = true
}

async function savePermissions() {
  if (!permissionTarget.value) return
  const { groupId, member } = permissionTarget.value
  const previous = member.permissions as PermissionType[]
  try {
    await Promise.all([
      ...selectedPermissions.value.filter((item) => !previous.includes(item)).map((item) => grantPermission(groupId, member.userId, item)),
      ...previous.filter((item) => !selectedPermissions.value.includes(item)).map((item) => revokePermission(groupId, member.userId, item)),
    ])
    members.value[groupId] = await listMembers(groupId)
    permissionVisible.value = false
    await refresh()
    announceGroupChange()
    ElMessage.success('权限已更新')
  } catch (error: unknown) { ElMessage.error(apiErrorMessage(error, '权限更新失败')) }
}

async function remove(groupId: string, member: MemberView) {
  try {
    await ElMessageBox.confirm(`确定将“${member.nickname}”移出小组？其历史提交仍会保留。`, '移除成员', { type: 'warning' })
    await removeMember(groupId, member.userId)
    members.value[groupId] = await listMembers(groupId)
    ElMessage.success('成员已移除')
  } catch (error: unknown) {
    if (!isDialogDismissal(error)) ElMessage.error(apiErrorMessage(error, '移除失败'))
  }
}

async function transfer(groupId: string, member: MemberView) {
  try {
    await ElMessageBox.confirm(`将组长转让给“${member.nickname}”？转让后你将成为普通成员。`, '转让组长', { type: 'warning', confirmButtonText: '确认转让' })
    await transferLeadership(groupId, member.userId)
    delete members.value[groupId]
    await refresh()
    members.value[groupId] = await listMembers(groupId)
    announceGroupChange()
    ElMessage.success('组长已转让')
  } catch (error: unknown) {
    if (!isDialogDismissal(error)) ElMessage.error(apiErrorMessage(error, '转让失败'))
  }
}

async function leave(group: GroupView) {
  try {
    await ElMessageBox.confirm(`确定退出“${group.name}”？退出后将无法访问小组内容。`, '退出小组', { type: 'warning' })
    await leaveGroup(group.id)
    if (detailId) void router.replace('/groups')
    delete members.value[group.id]
    await refresh()
    if (session.activeGroupId === group.id) session.switchGroup(groups.value[0]?.id ?? null)
    announceGroupChange()
    ElMessage.success('已退出小组')
  } catch (error: unknown) {
    if (!isDialogDismissal(error)) ElMessage.error(apiErrorMessage(error, '退出失败'))
  }
}

const invitationStatus: Record<string, string> = { ACTIVE: '有效', EXPIRED: '已过期', CANCELLED: '已取消' }
</script>

<template>
  <PageHeader
    :title="current?.name || '小组与成员'"
    :subtitle="current ? current.description || '暂无小组简介' : '选择小组查看成员、角色与权限'"
  >
    <template #actions>
      <el-button v-if="detailId" @click="router.push('/groups')">返回全部小组</el-button>
      <template v-else>
      <el-button :icon="Key" @click="joinVisible = true">使用邀请码</el-button>
      <el-button type="primary" :icon="Plus" @click="dialogVisible = true">创建小组</el-button>
      </template>
    </template>
  </PageHeader>

  <el-skeleton v-if="loading" :rows="4" animated />
  <div v-else-if="groups.length === 0" class="tt-surface">
    <el-empty description="还没有加入任何小组">
      <el-button type="primary" @click="dialogVisible = true">创建第一个小组</el-button>
    </el-empty>
  </div>
  <div v-else-if="!detailId" class="group-list">
    <router-link v-for="group in groups" :key="group.id" class="group-title group-link"
      :to="{ name: 'group-detail', params: { groupId: group.id } }">
      <div class="tt-avatar tt-avatar--lg" :style="avatarStyle(group.id)">{{ avatarInitial(group.name) }}</div>
      <div class="group-title__info">
        <strong>{{ group.name }}</strong>
        <span>{{ group.description || '暂无小组简介' }}</span>
      </div>
      <span class="tt-pill">{{ group.myRole === 'LEADER' ? '组长' : '成员' }}</span>
      <span>查看详情 ›</span>
    </router-link>
  </div>
  <el-empty v-else-if="!current" description="小组不存在或已无法访问" />
  <section v-else class="tt-surface">
    <template v-for="group in [current]" :key="group.id">
      <div class="roster-tools">
        <strong>小组成员 {{ results.length }} / {{ members[group.id]?.length ?? 0 }}</strong>
        <el-input v-model="query" clearable placeholder="搜索组内昵称、个人昵称或账号" aria-label="搜索小组成员" style="max-width: 280px"/>
        <el-button v-if="canManageMembers(group)" @click="showInvitations(group.id)">邀请管理</el-button>
        <el-button v-if="group.myRole !== 'LEADER'" type="danger" plain @click="leave(group)">退出小组</el-button>
      </div>
      <el-button v-if="memberError" @click="loadRoster">加载失败，点击重试</el-button>
      <el-skeleton v-else-if="!members[group.id]" animated :rows="3" />
      <el-empty v-else-if="!results.length" description="没有匹配的成员" />
      <template v-else>
      <div class="desktop-member-table">
        <el-table :data="results" empty-text="正在加载成员">
          <el-table-column label="成员" min-width="200">
            <template #default="{ row }">
              <div style="display: inline-flex; align-items: center; gap: 8px; flex-wrap: wrap">
                <span class="tt-avatar tt-avatar--sm" :style="avatarStyle(row.userId)">
                  {{ avatarInitial(row.groupNickname || row.nickname) }}
                </span>
                <router-link :to="{ name: 'member-profile', params: { groupId: group.id, userId: row.userId } }">
                  {{ row.groupNickname || row.nickname }}
                </router-link>
                <span v-if="row.userId === session.user?.id" class="tt-pill">我</span>
                <el-button
                  v-if="row.userId === session.user?.id"
                  size="small"
                  text
                  type="primary"
                  :icon="Edit"
                  @click="editMyNickname(group.id, row)"
                >
                  修改组内昵称
                </el-button>
              </div>
            </template>
          </el-table-column>
          <el-table-column prop="account" label="账号" min-width="130" />
          <el-table-column label="角色" width="100">
            <template #default="scope">
              <span class="tt-pill" :class="scope.row.role === 'LEADER' ? 'tt-pill--brand' : ''">
                {{ scope.row.role === 'LEADER' ? '组长' : '成员' }}
              </span>
            </template>
          </el-table-column>
          <el-table-column label="权限" min-width="220">
            <template #default="scope">
              <span v-if="scope.row.role === 'LEADER'" class="tt-pill tt-pill--success">全部权限</span>
              <template v-else>
                <el-tag
                  v-for="permission in scope.row.permissions"
                  :key="permission"
                  size="small"
                  effect="plain"
                  class="permission-tag"
                >
                  {{ formatPermission(permission) }}
                </el-tag>
                <span v-if="scope.row.permissions.length === 0" class="muted">基础成员</span>
              </template>
            </template>
          </el-table-column>
          <el-table-column v-if="canManageMembers(group)" label="操作" width="240">
            <template #default="scope">
              <template v-if="scope.row.role !== 'LEADER'">
                <el-button v-if="group.myRole === 'LEADER'" size="small" text type="primary" :icon="Setting" @click="openPermissions(group.id, scope.row)">授权</el-button>
                <el-button v-if="group.myRole === 'LEADER'" size="small" text :icon="Promotion" @click="transfer(group.id, scope.row)">转让组长</el-button>
                <el-button v-if="scope.row.userId !== session.user?.id" size="small" text type="danger" :icon="Delete" @click="remove(group.id, scope.row)">移除</el-button>
              </template>
            </template>
          </el-table-column>
        </el-table>
      </div>

      <div class="mobile-member-list">
        <article v-for="row in results" :key="row.userId" class="mobile-member-card">
          <div class="mobile-member-card__top">
            <div style="display: flex; align-items: center; gap: 8px; min-width: 0">
              <span class="tt-avatar tt-avatar--sm" :style="avatarStyle(row.userId)">
                {{ avatarInitial(row.groupNickname || row.nickname) }}
              </span>
              <div style="min-width: 0">
                <router-link :to="{ name: 'member-profile', params: { groupId: group.id, userId: row.userId } }" style="font-weight: 600">
                  {{ row.groupNickname || row.nickname }}
                </router-link>
                <div class="muted">@{{ row.account }}</div>
              </div>
            </div>
            <span class="tt-pill" :class="row.role === 'LEADER' ? 'tt-pill--brand' : ''">
              {{ row.role === 'LEADER' ? '组长' : '成员' }}
            </span>
          </div>
          <div>
            <span v-if="row.role === 'LEADER'" class="tt-pill tt-pill--success">全部权限</span>
            <template v-else>
              <el-tag
                v-for="permission in row.permissions"
                :key="permission"
                size="small"
                effect="plain"
                class="permission-tag"
              >
                {{ formatPermission(permission) }}
              </el-tag>
              <span v-if="row.permissions.length === 0" class="muted">基础成员</span>
            </template>
          </div>
          <div
            v-if="row.userId === session.user?.id || (canManageMembers(group) && row.role !== 'LEADER')"
            class="mobile-member-card__actions"
          >
            <el-button v-if="row.userId === session.user?.id" size="small" plain :icon="Edit" @click="editMyNickname(group.id, row)">修改组内昵称</el-button>
            <template v-if="canManageMembers(group) && row.role !== 'LEADER'">
              <el-button v-if="group.myRole === 'LEADER'" size="small" type="primary" plain :icon="Setting" @click="openPermissions(group.id, row)">授权</el-button>
              <el-button v-if="group.myRole === 'LEADER'" size="small" plain :icon="Promotion" @click="transfer(group.id, row)">转让组长</el-button>
              <el-button v-if="row.userId !== session.user?.id" size="small" type="danger" plain :icon="Delete" @click="remove(group.id, row)">移除</el-button>
            </template>
          </div>
        </article>
      </div>
      </template>
    </template>
  </section>

  <el-dialog v-model="dialogVisible" title="创建小组" width="480px">
    <el-form label-position="top">
      <el-form-item label="小组名称"><el-input v-model="form.name" maxlength="50" show-word-limit placeholder="例如：软件工程第 4 组" /></el-form-item>
      <el-form-item label="小组简介"><el-input v-model="form.description" type="textarea" :rows="4" maxlength="500" show-word-limit placeholder="简要说明小组目标或课程项目" /></el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="dialogVisible = false">取消</el-button>
      <el-button type="primary" :loading="creating" @click="submitGroup">创建</el-button>
    </template>
  </el-dialog>

  <el-dialog v-model="joinVisible" title="使用邀请码加入" width="420px">
    <el-form label-position="top">
      <el-form-item label="小组邀请码">
        <el-input v-model="joinCode" maxlength="16" placeholder="输入 8 位邀请码" @keyup.enter="submitJoin" />
      </el-form-item>
    </el-form>
    <template #footer><el-button @click="joinVisible = false">取消</el-button><el-button type="primary" @click="submitJoin">加入小组</el-button></template>
  </el-dialog>

  <el-dialog v-model="invitationVisible" title="邀请码管理" width="680px">
    <div class="invitation-toolbar"><label>截止时间 <el-date-picker v-model="invitationDeadline" type="datetime" format="YYYY年MM月DD日 HH:mm" aria-label="邀请码截止时间" /></label><el-button type="primary" :icon="Plus" @click="addInvitation">生成邀请码</el-button></div>
    <el-empty v-if="invitations.length === 0" description="还没有邀请码" />
    <el-table v-else :data="invitations" max-height="360">
      <el-table-column prop="code" label="邀请码" width="140">
        <template #default="scope"><strong style="font-family: ui-monospace, Consolas, monospace; letter-spacing: 0.08em">{{ scope.row.code }}</strong></template>
      </el-table-column>
      <el-table-column label="状态" width="95"><template #default="scope"><el-tag size="small" :type="scope.row.status === 'ACTIVE' ? 'success' : 'info'">{{ invitationStatus[scope.row.status] ?? scope.row.status }}</el-tag></template></el-table-column>
      <el-table-column label="到期时间" min-width="175"><template #default="scope">{{ formatDateTime24(scope.row.expiresAt) }}</template></el-table-column>
      <el-table-column label="操作" width="90"><template #default="scope"><el-button v-if="scope.row.status === 'ACTIVE'" size="small" text type="danger" @click="cancelInvite(scope.row)">取消</el-button></template></el-table-column>
    </el-table>
    <template #footer><el-button @click="invitationVisible = false">关闭</el-button></template>
  </el-dialog>

  <el-dialog v-model="permissionVisible" title="设置成员权限" width="460px">
    <el-checkbox-group v-model="selectedPermissions" class="permission-options">
      <el-checkbox v-for="option in permissionOptions" :key="option.value" :value="option.value">{{ option.label }}</el-checkbox>
    </el-checkbox-group>
    <template #footer><el-button @click="permissionVisible = false">取消</el-button><el-button type="primary" @click="savePermissions">保存权限</el-button></template>
  </el-dialog>
</template>
