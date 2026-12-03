<script setup lang="ts">
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import { getSessionToken } from '@/utils/browserSession'

const router = useRouter()
const authenticated = computed(() => Boolean(getSessionToken()))
</script>

<template>
  <main class="not-found-page">
    <section class="not-found-card">
      <span class="tt-pill tt-pill--warning">404 页面不存在</span>
      <h1>未找到你访问的页面</h1>
      <p>链接地址可能输入有误、已过期或对应页面已迁移。你可以返回工作台继续操作。</p>
      <el-button type="primary" @click="router.replace(authenticated ? '/' : '/login')">
        {{ authenticated ? '返回个人工作台' : '前往登录页' }}
      </el-button>
    </section>
  </main>
</template>
