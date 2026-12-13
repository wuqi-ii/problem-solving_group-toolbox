<script setup lang="ts">
import { ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ArrowLeft } from '@element-plus/icons-vue'
import PageHeader from '@/components/PageHeader.vue'
import { listMembers, type MemberView } from '@/api/groups'
import { apiErrorMessage } from '@/api/errors'
import { avatarInitial, avatarStyle, formatPermission } from '@/utils/ui'

const route = useRoute()
const member = ref<MemberView>()
const loading = ref(true)
const errorMessage = ref('')

watch(() => [String(route.params.groupId), String(route.params.userId)] as const,
  async ([groupId, userId], _, onCleanup) => {
    let current = true
    onCleanup(() => { current = false })
    member.value = undefined
    errorMessage.value = ''
    loading.value = true
    try {
      const roster = await listMembers(groupId)
      if (current) member.value = roster.find(item => item.userId === userId)
    } catch (error: unknown) {
      if (current) errorMessage.value = apiErrorMessage(error, '暂时无法查看成员主页')
    } finally {
      if (current) loading.value = false
    }
  }, { immediate: true })
</script>

<template>
  <PageHeader title="成员主页" subtitle="按共同小组权限读取成员资料">
    <template #actions>
      <el-button :icon="ArrowLeft" @click="$router.push({ name: 'group-detail', params: { groupId: route.params.groupId } })">返回小组详情</el-button>
    </template>
  </PageHeader>

  <el-skeleton v-if="loading" :rows="4" animated />
  <section v-else-if="member" class="profile-card">
    <div class="profile-head">
      <div class="tt-avatar tt-avatar--xl" :style="avatarStyle(member.userId)">
        {{ avatarInitial(member.groupNickname || member.nickname) }}
      </div>
      <div>
        <div style="display: flex; align-items: center; gap: 8px; flex-wrap: wrap">
          <h3>{{ member.groupNickname || member.nickname }}</h3>
          <span class="tt-pill" :class="member.role === 'LEADER' ? 'tt-pill--brand' : ''">
            {{ member.role === 'LEADER' ? '组长' : '成员' }}
          </span>
        </div>
        <p>@{{ member.account }}</p>
      </div>
    </div>

    <dl class="profile-grid">
      <div class="profile-field">
        <dt>个人昵称</dt>
        <dd>{{ member.nickname }}</dd>
      </div>
      <div class="profile-field">
        <dt>组内昵称</dt>
        <dd>{{ member.groupNickname || '使用个人昵称' }}</dd>
      </div>
      <div class="profile-field">
        <dt>账号</dt>
        <dd>{{ member.account }}</dd>
      </div>
      <div class="profile-field">
        <dt>加入时间</dt>
        <dd>{{ new Date(member.joinedAt).toLocaleDateString('zh-CN') }}</dd>
      </div>
      <div class="profile-field" style="grid-column: 1 / -1">
        <dt>小组权限</dt>
        <dd style="margin-top: 6px">
          <span v-if="member.role === 'LEADER'" class="tt-pill tt-pill--success">全部权限</span>
          <template v-else-if="member.permissions.length">
            <el-tag
              v-for="permission in member.permissions"
              :key="permission"
              size="small"
              effect="plain"
              class="permission-tag"
            >
              {{ formatPermission(permission) }}
            </el-tag>
          </template>
          <span v-else class="muted">基础成员</span>
        </dd>
      </div>
    </dl>
  </section>
  <div v-else class="tt-surface">
    <el-empty :description="errorMessage || '该成员已离组或不存在'" />
  </div>
</template>
