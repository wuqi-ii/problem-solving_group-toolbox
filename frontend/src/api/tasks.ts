import { http, type ApiResponse } from './http'

export type TaskStatus = 'OPEN' | 'IN_PROGRESS' | 'SUBMITTED' | 'NEEDS_CHANGES' | 'COMPLETED' | 'CANCELLED'
export type TaskDeliveryMode = 'LEGACY' | 'INDIVIDUAL' | 'COLLABORATIVE'
export type TaskPriority = 'LOW' | 'NORMAL' | 'HIGH' | 'URGENT'
export type ReviewDecision = 'APPROVED' | 'CHANGES_REQUESTED'

export interface TaskAssignee {
  userId: string
  nickname: string
  progress: TaskStatus
}

export interface TaskSubmission {
  id: string
  versionNo: number
  finalDelivery: boolean
  canReview: boolean
  content: string
  attachmentFileId: string | null
  attachmentName: string | null
  submittedBy: string
  submittedAt: string
  reviewDecision: ReviewDecision | null
  reviewComment: string | null
  reviewedAt: string | null
}

export interface TaskView {
  id: string
  groupId: string
  title: string
  description: string | null
  priority: TaskPriority
  status: TaskStatus
  createdBy: string
  dueAt: string | null
  assignees: TaskAssignee[]
  historicalAssignees: TaskAssignee[]
  latestSubmission: TaskSubmission | null
  submissions: TaskSubmission[]
  deliveryMode: TaskDeliveryMode
  coordinatorId: string | null
  attachmentFileId: string | null
  attachmentName: string | null
  canFinalize: boolean
  canStart: boolean
  canSubmit: boolean
  canReview: boolean
  canEdit?: boolean
  canManage: boolean
  overdue: boolean
}

export interface CreateTaskPayload {
  title: string
  description: string
  priority: TaskPriority
  dueAt: string | null
  assigneeIds: string[]
  allMembers?: boolean
  deliveryMode?: TaskDeliveryMode
  coordinatorId?: string | null
  attachmentFileId?: string | null
  clearAttachment?: boolean
}

export async function listTasks(groupId: string) {
  const response = await http.get<ApiResponse<TaskView[]>>(`/groups/${groupId}/tasks`)
  return response.data.data.map(task => ({
    ...task,
    deliveryMode: task.deliveryMode ?? 'LEGACY',
    assignees: task.assignees.map(item => ({ ...item, progress: item.progress ?? 'OPEN' })),
    latestSubmission: task.latestSubmission && {
      ...task.latestSubmission,
      canReview: task.latestSubmission.canReview ?? task.canReview,
    },
  }))
}

export async function createTask(groupId: string, payload: CreateTaskPayload) {
  const response = await http.post<ApiResponse<TaskView>>(`/groups/${groupId}/tasks`, payload)
  return response.data.data
}

export async function updateTask(taskId: string, payload: CreateTaskPayload) {
  return (await http.patch<ApiResponse<TaskView>>(`/tasks/${taskId}`, payload)).data.data
}

export async function cancelTask(taskId: string) {
  return (await http.post<ApiResponse<TaskView>>(`/tasks/${taskId}/cancel`)).data.data
}

export async function submitTask(taskId: string, content: string, attachmentFileId: string, finalDelivery = false) {
  const response = await http.post<ApiResponse<TaskView>>(`/tasks/${taskId}/submissions`, { content, finalDelivery, attachmentFileId: attachmentFileId || null })
  return response.data.data
}

export async function reviewTask(taskId: string, decision: ReviewDecision, comment: string, submissionId: string) {
  const response = await http.post<ApiResponse<TaskView>>(`/tasks/${taskId}/reviews`, { decision, submissionId, comment: comment || null })
  return response.data.data
}

export async function reviewAdvice(taskId: string, submissionId: string) {
  const response = await http.post<ApiResponse<string>>(
    `/tasks/${taskId}/submissions/${submissionId}/review-advice`, null, { timeout: 45000 },
  )
  return response.data.data
}
