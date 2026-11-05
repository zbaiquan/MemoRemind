/** 日期时间工具：与后端 parse_datetime_str 接受的格式保持一致 */

/** 'YYYY-MM-DD HH:mm:ss' -> 'YYYY-MM-DDTHH:mm'（datetime-local 输入值） */
export function toLocalInput(dtStr) {
  if (!dtStr) return ''
  return String(dtStr).replace(' ', 'T').substring(0, 16)
}

/** 'YYYY-MM-DDTHH:mm' -> 'YYYY-MM-DD HH:mm:00'（后端可解析格式） */
export function fromLocalInput(value) {
  if (!value) return ''
  return `${String(value).replace('T', ' ')}:00`
}

/** 展示用：'YYYY-MM-DD HH:mm:ss' -> 'YYYY-MM-DD HH:mm' */
export function formatDisplay(dtStr) {
  if (!dtStr) return ''
  return String(dtStr).replace('T', ' ').substring(0, 16)
}

/** 展示用：仅月-日 时分 */
export function formatShort(dtStr) {
  if (!dtStr) return ''
  const s = String(dtStr).replace('T', ' ')
  return s.length >= 16 ? s.substring(5, 16) : s
}
