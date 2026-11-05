import { defineStore } from 'pinia'

let seq = 0

export const useToastStore = defineStore('toast', {
  state: () => ({
    items: [],
  }),
  actions: {
    push(message, type = 'info', duration = 3000) {
      if (!message) return
      const id = ++seq
      this.items.push({ id, message: String(message), type })
      if (duration > 0) {
        setTimeout(() => this.remove(id), duration)
      }
    },
    success(msg) {
      this.push(msg, 'success')
    },
    error(msg) {
      this.push(msg, 'error', 4000)
    },
    warning(msg) {
      this.push(msg, 'warning')
    },
    info(msg) {
      this.push(msg, 'info')
    },
    remove(id) {
      this.items = this.items.filter((i) => i.id !== id)
    },
  },
})
