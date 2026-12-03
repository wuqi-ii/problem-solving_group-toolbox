<script setup lang="ts">
import { reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { useRoute, useRouter } from 'vue-router'

import { login, register } from '@/api/auth'
import { apiErrorMessage } from '@/api/errors'
import { useSessionStore } from '@/stores/session'

const route = useRoute()
const router = useRouter()
const session = useSessionStore()
const mode = ref<'login' | 'register'>('login')
const submitting = ref(false)
const form = reactive({ account: '', password: '', nickname: '' })

async function submit() {
  if (submitting.value) return
  if (!form.account || !form.password || (mode.value === 'register' && !form.nickname)) {
    ElMessage.warning('请完整填写表单')
    return
  }
  submitting.value = true
  try {
    const auth = mode.value === 'login'
      ? await login(form.account, form.password)
      : await register(form.account, form.password, form.nickname)
    session.setAuth(auth.accessToken, auth.user)
    ElMessage.success(mode.value === 'login' ? '登录成功' : '注册成功')
    await router.replace(String(route.query.redirect ?? '/'))
  } catch (error: unknown) {
    ElMessage.error(apiErrorMessage(error, '暂时无法完成操作'))
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <main class="auth-page">
    <section class="auth-intro">
      <div class="auth-brand-row">
        <div class="brand-mark">协</div>
        <span>小组协作工具箱 · Team Workspace</span>
      </div>
      <h1>小组协作<span>工作台</span></h1>
      <img class="studio-art" src="@/assets/team-studio.webp" alt="同学们围着一本打开的项目手册协作">
      <p>在同一个工作台分配任务、提交成果、整理小组资料。</p>
    </section>

    <section class="auth-form-pane">
      <el-segmented
        v-model="mode"
        :options="[
          { label: '账号登录', value: 'login' },
          { label: '注册新账号', value: 'register' },
        ]"
      />
      <div class="auth-heading">
        <h2>{{ mode === 'login' ? '欢迎回来' : '创建协作账号' }}</h2>
        <p>{{ mode === 'login' ? '登录以进入你的小组协作工作台。' : '账号支持字母、数字与下划线，注册后自动登录。' }}</p>
      </div>
      <el-form label-position="top" @submit.prevent="submit">
        <el-form-item label="账号">
          <el-input v-model="form.account" maxlength="32" placeholder="请输入账号（至少 4 位）" autofocus />
        </el-form-item>
        <el-form-item v-if="mode === 'register'" label="个人昵称">
          <el-input v-model="form.nickname" maxlength="30" placeholder="团队成员看到的展示名称" />
        </el-form-item>
        <el-form-item label="密码">
          <el-input
            v-model="form.password"
            type="password"
            show-password
            placeholder="请输入密码（至少 8 位）"
            
          />
        </el-form-item>
        <el-button type="primary" size="large" :loading="submitting" class="submit-button" native-type="submit">
          {{ mode === 'login' ? '登录工作台' : '注册并进入工作台' }}
        </el-button>
        <el-button text class="back-login" @click="router.push('/pickup')">
          仅需接收临时文件？前往匿名取件
        </el-button>
      </el-form>
    </section>
  </main>
</template>
