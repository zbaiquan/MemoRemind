<script setup>
import { computed } from 'vue'

const props = defineProps({
  page: { type: Number, default: 1 },
  pageSize: { type: Number, default: 20 },
  total: { type: Number, default: 0 },
})

const emit = defineEmits(['update:page'])

const totalPages = computed(() =>
  props.total > 0 ? Math.ceil(props.total / props.pageSize) : 1,
)

const pages = computed(() => {
  const list = []
  for (let i = 1; i <= totalPages.value; i += 1) list.push(i)
  return list
})

function go(p) {
  if (p < 1 || p > totalPages.value || p === props.page) return
  emit('update:page', p)
}
</script>

<template>
  <div v-if="total > pageSize" class="pagination">
    <button type="button" :disabled="page <= 1" @click="go(page - 1)">上一页</button>

    <button
      v-for="p in pages"
      :key="p"
      type="button"
      :class="{ active: p === page }"
      @click="go(p)"
    >
      {{ p }}
    </button>

    <button type="button" :disabled="page >= totalPages" @click="go(page + 1)">下一页</button>
  </div>
</template>
