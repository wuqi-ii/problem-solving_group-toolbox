<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { Lock, MagicStick } from '@element-plus/icons-vue'
import PageHeader from '@/components/PageHeader.vue'
import { getAgentCapabilities, type AgentCapabilitiesView } from '@/api/agent'

const capabilities = ref<AgentCapabilitiesView>()
onMounted(async () => {
  capabilities.value = await getAgentCapabilities().catch(() => undefined)
})
</script>

<template>
  <PageHeader
    title="AI 协作助手"
    subtitle="审核辅助已接入任务审核弹窗，其余协作工具仍在规划中"
  >
    <template #badge>
      <span class="tt-pill tt-pill--warning">通用助手预留</span>
    </template>
  </PageHeader>

  <div class="agent-reserved-grid">
    <el-card class="tool-panel agent-intro">
      <div style="display: flex; align-items: center; gap: 12px">
        <div class="wb-metric-icon indigo" style="width: 40px; height: 40px; font-size: 20px">
          <el-icon><MagicStick /></el-icon>
        </div>
        <div>
          <h3>审核任务成果时可生成 AI 建议</h3>
          <span class="muted">DeepSeek Flash</span>
        </div>
      </div>
      <p>
        在待审核成果中点击「生成审核建议」，可将任务要求与该版本的提交说明发送给模型。
        未来 Agent 仅能通过经过权限校验的工具调用现有业务服务，并遵循最小权限与人工确认机制。
      </p>
      <el-alert
        title="审核决定由审核人确认，模型建议可追加到审核意见后编辑。"
        type="info"
        :closable="false"
        show-icon
      />
    </el-card>

    <el-card class="tool-panel">
      <template #header>
        <div style="display: flex; align-items: center; justify-content: space-between">
          <strong>已预留的工具契约</strong>
          <span class="tt-pill">{{ capabilities?.plannedTools?.length ?? 0 }} 项</span>
        </div>
      </template>

      <el-empty v-if="!(capabilities?.plannedTools?.length)" description="暂无工具契约信息" />
      <div v-else>
        <div v-for="tool in capabilities.plannedTools" :key="tool.name" class="agent-tool-row">
          <div style="min-width: 0">
            <strong>{{ tool.description }}</strong>
            <code>{{ tool.name }}</code>
          </div>
          <div class="agent-tool-row__tags">
            <el-tag size="small" effect="plain">{{ tool.riskLevel }}</el-tag>
            <el-icon
              v-if="tool.confirmationRequired"
              style="color: var(--tt-warning-fg)"
              title="执行前需人工确认"
              aria-label="执行前需人工确认"
            >
              <Lock />
            </el-icon>
          </div>
        </div>
      </div>
    </el-card>
  </div>
</template>
