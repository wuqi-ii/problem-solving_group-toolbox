<script setup lang="ts">
defineProps<{
  title: string
  subtitle?: string
}>()
</script>

<template>
  <header class="tt-page-header">
    <div class="tt-page-header__main">
      <div class="tt-page-header__title-row">
        <h2>{{ title }}</h2>
        <slot name="badge" />
      </div>
      <p v-if="subtitle" class="tt-page-header__desc">{{ subtitle }}</p>
    </div>
    <div v-if="$slots.actions" class="tt-page-header__actions">
      <slot name="actions" />
    </div>
  </header>
</template>
