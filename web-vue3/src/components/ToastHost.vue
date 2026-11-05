<script setup>
import { useToastStore } from '../stores/toast'

const toast = useToastStore()
</script>

<template>
  <div class="toast-host">
    <div
      v-for="item in toast.items"
      :key="item.id"
      class="alert"
      :class="`alert-${item.type}`"
      @click="toast.remove(item.id)"
    >
      {{ item.message }}
    </div>
  </div>
</template>
