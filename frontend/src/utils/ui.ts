import type { PermissionType } from '@/api/groups'
import type { FileCategory } from '@/api/files'

export const PERMISSION_LABELS: Record<PermissionType, string> = {
  MEMBER_MANAGE: '成员管理',
  TASK_CREATE: '发布任务',
  TASK_REVIEW: '审核成果',
  FILE_MANAGE: '管理文件',
  GROUP_ANNOUNCE: '发布公告',
}

export function formatPermission(permission: string): string {
  return PERMISSION_LABELS[permission as PermissionType] ?? permission
}

const AVATAR_PALETTE = [
  { bg: '#e8f0ff', fg: '#245bdb' },
  { bg: '#e6f7f2', fg: '#0e7a5d' },
  { bg: '#fff3e6', fg: '#c25b0a' },
  { bg: '#f2ecff', fg: '#6236cc' },
  { bg: '#fdecee', fg: '#c62f40' },
  { bg: '#e8f6fb', fg: '#0c6d8c' },
]

export function avatarStyle(seed: string | null | undefined): { backgroundColor: string; color: string } {
  const str = seed || '协'
  let hash = 0
  for (let i = 0; i < str.length; i++) {
    hash = (hash * 31 + str.charCodeAt(i)) >>> 0
  }
  const item = AVATAR_PALETTE[hash % AVATAR_PALETTE.length]!
  return { backgroundColor: item.bg, color: item.fg }
}

export function avatarInitial(name: string | null | undefined): string {
  const trimmed = (name ?? '').trim()
  if (!trimmed) return '协'
  return trimmed.slice(0, 1).toUpperCase()
}

export function fileBadgeInfo(name: string, category?: FileCategory): { ext: string; tone: string } {
  const match = /\.([a-zA-Z0-9]{1,5})$/.exec(name)
  const ext = match ? match[1]!.toUpperCase() : ''
  if (category === 'IMAGE' || /^(PNG|JPG|JPEG|GIF|WEBP|SVG)$/.test(ext)) {
    return { ext: ext || 'IMG', tone: 'violet' }
  }
  if (/^PDF$/.test(ext)) {
    return { ext: 'PDF', tone: 'red' }
  }
  if (category === 'ARCHIVE' || /^(ZIP|RAR|7Z|TAR|GZ)$/.test(ext)) {
    return { ext: ext || 'ZIP', tone: 'amber' }
  }
  if (category === 'DATA' || /^(CSV|XLS|XLSX|JSON|SQL)$/.test(ext)) {
    return { ext: ext || 'DATA', tone: 'green' }
  }
  if (category === 'TASK_RESULT') {
    return { ext: ext || '成果', tone: 'teal' }
  }
  return { ext: ext || 'FILE', tone: 'blue' }
}

export function formatDateTime24(value: string | null | undefined, fallback = '未设置'): string {
  if (!value) return fallback
  return new Date(value).toLocaleString('zh-CN', { hour12: false })
}

export function formatShortDue(value: string | null | undefined): string {
  if (!value) return '无截止时间'
  const date = new Date(value)
  const month = String(date.getMonth() + 1).padStart(2, '0')
  const day = String(date.getDate()).padStart(2, '0')
  const hours = String(date.getHours()).padStart(2, '0')
  const minutes = String(date.getMinutes()).padStart(2, '0')
  return `${date.getFullYear()}-${month}-${day} ${hours}:${minutes}`
}
