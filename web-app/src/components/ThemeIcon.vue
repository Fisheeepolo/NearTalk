<script setup lang="ts">
defineProps<{ dark: boolean }>()
</script>

<template>
  <svg width="20" height="20" viewBox="0 0 24 24" aria-hidden="true"
       fill="none" stroke="var(--brand)" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round">
    <g v-if="dark">
      <circle cx="12" cy="12" r="5" />
      <path d="M12 2v2m0 16v2M2 12h2m16 0h2M5 5l1.4 1.4m11.2 11.2L19 19M5 19l1.4-1.4M17.6 6.4 19 5" />
    </g>
    <path v-else d="M20.8 14.3A9 9 0 0 1 9.7 3.2a7.4 7.4 0 0 0 11.1 11.1Z" />
  </svg>
</template>
