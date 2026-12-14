// Типи відповідей API SpendWise (див. /swagger-ui.html).

export type UUID = string

export interface User {
  id: UUID
  email: string
  displayName: string
  preferredCurrency: string
  role: 'USER' | 'ADMIN'
  emailVerified: boolean
  mlConsent: boolean
  monthlyBudget: number | null
  createdAt: string
}

export interface TokenResponse {
  accessToken: string
  tokenType: string
  expiresIn: number
  user: User
}

export interface ProfileDto {
  user: User
  stats: { personalExpenses: number; groups: number; customCategories: number }
}

export interface CategoryRef {
  id: UUID
  name: string
  color: string
  icon: string
}

export interface Category extends CategoryRef {
  system: boolean
  systemKey: string | null
  usageCount: number
}

export interface Prediction {
  suggestedCategoryId: UUID | null
  suggestedCategoryName: string | null
  confidence: number
  modelVersion: string
  accepted: boolean | null
}

export interface BudgetWarning {
  scope: 'TOTAL' | 'CATEGORY'
  categoryId: UUID | null
  categoryName: string | null
  budget: number
  spent: number
  percent: number
  level: 'WARNING' | 'EXCEEDED'
  message: string
}

export interface Expense {
  id: UUID
  amount: number
  currency: string
  description: string
  date: string
  categoryId: UUID | null
  category: CategoryRef | null
  version: number
  createdAt: string
  updatedAt: string
  prediction: Prediction | null
  classificationJobId: UUID | null
  budgetWarnings: BudgetWarning[] | null
}

export interface Page<T> {
  items: T[]
  total: number
  limit: number
  offset: number
}

export interface GroupShare {
  expenseId: UUID
  groupId: UUID
  groupName: string
  description: string
  date: string
  shareAmount: number
  fullAmount: number
  currency: string
  category: CategoryRef | null
  payerId: UUID
  payerName: string
}

export interface SuggestionAlternative {
  categoryId: UUID
  name: string
  color: string
  icon: string
  probability: number
}

export interface Suggestion {
  categoryId: UUID
  categoryName: string
  color: string
  icon: string
  confidence: number
  source: 'HISTORY' | 'ML'
  modelVersion: string
  alternatives: SuggestionAlternative[]
}

export interface NaturalDraft {
  description: string
  amount: number | null
  currency: string
  date: string
  sourceText: string
  suggestion: Suggestion | null
}

export interface ClassificationJob {
  jobId: UUID
  expenseId: UUID
  status: 'QUEUED' | 'RUNNING' | 'RETRY_WAIT' | 'DONE' | 'FAILED' | 'SUPERSEDED'
  attempts: number
  modelVersion: string
  resultCategoryId: UUID | null
  resultCategoryName: string | null
  resultConfidence: number | null
  applied: boolean
  lastError: string | null
}

export interface CategoryBudgetStatus {
  categoryId: UUID
  name: string
  color: string
  icon: string
  budget: number
  spent: number
  percent: number
  level: 'OK' | 'WARNING' | 'EXCEEDED'
}

export interface BudgetStatus {
  month: string
  currency: string
  monthlyBudget: number | null
  spent: number
  remaining: number | null
  percent: number
  level: 'NONE' | 'OK' | 'WARNING' | 'EXCEEDED'
  daysLeft: number
  dailyAllowance: number | null
  categories: CategoryBudgetStatus[]
  warnings: BudgetWarning[]
}

export interface Period {
  dateFrom: string
  dateTo: string
  days: number
}

export interface AnalyticsSummary {
  currency: string
  totalAmount: number
  expenseCount: number
  personalAmount: number
  groupShareAmount: number
  averagePerDay: number
  largestExpense: number
  previousPeriodTotal: number
  changePercent: number | null
  totalsByCurrency: Record<string, number>
  availableCurrencies: string[]
  period: Period
  previousPeriod: Period
}

export interface CategoryAmount {
  categoryId: UUID | null
  categoryName: string
  color: string
  icon: string
  totalAmount: number
  count: number
  percentage: number
}

export interface TimelinePoint {
  period: string
  amount: number
  personal: number
  group: number
}

export interface CompareRow {
  categoryId: UUID | null
  categoryName: string
  color: string
  icon: string
  current: number
  previous: number
  difference: number
  changePercent: number | null
}

export interface TopExpense {
  expenseId: UUID
  description: string
  date: string
  amount: number
  category: CategoryRef | null
  source: 'PERSONAL' | 'GROUP'
  groupId: UUID | null
}

export interface GroupBalanceOverview {
  groupId: UUID
  groupName: string
  currency: string
  status: 'ACTIVE' | 'CLOSED'
  balance: number
}

export interface Dashboard {
  summary: AnalyticsSummary
  byCategory: CategoryAmount[]
  timeline: TimelinePoint[]
  granularity: 'day' | 'week' | 'month'
  comparison: CompareRow[]
  topExpenses: TopExpense[]
  budget: BudgetStatus
  groups: { balances: GroupBalanceOverview[]; activeGroups: number; pendingConfirmations: number }
}

// ------------------------------------------------------------------ групи

export type GroupKind = 'TRIP' | 'EVENT' | 'HOUSEHOLD' | 'OTHER'
export type SplitType = 'EQUAL' | 'EXACT' | 'PERCENT' | 'SHARES'

export interface GroupSummary {
  id: UUID
  name: string
  description: string | null
  kind: GroupKind
  baseCurrency: string
  status: 'ACTIVE' | 'CLOSED'
  myRole: 'ADMIN' | 'MEMBER'
  memberCount: number
  myBalance: number
  totalSpent: number
  expenseCount: number
  pendingForMe: number
  createdAt: string
  closedAt: string | null
  memberNames: string[]
}

export interface Member {
  userId: UUID
  displayName: string
  email: string
  role: 'ADMIN' | 'MEMBER'
  status: 'ACTIVE' | 'LEFT'
  joinedAt: string
  paid: number
  share: number
  balance: number
}

export interface GroupDetail {
  group: GroupSummary
  members: Member[]
  canManage: boolean
  closedByName: string | null
}

export interface Invitation {
  id: UUID
  groupId: UUID
  groupName: string
  email: string
  status: 'PENDING' | 'ACCEPTED' | 'DECLINED' | 'REVOKED'
  invitedByName: string
  registeredUser: boolean
  createdAt: string
  expiresAt: string
  inviteUrl: string | null
}

export interface InvitationPreview {
  groupName: string
  groupKind: GroupKind
  baseCurrency: string
  invitedByName: string
  memberCount: number
  email: string
  status: string
  expired: boolean
}

export interface ShareDto {
  userId: UUID
  displayName: string
  amount: number
  percent: number | null
  weight: number | null
}

export interface GroupExpense {
  id: UUID
  groupId: UUID
  description: string
  amount: number
  currency: string
  date: string
  categoryId: UUID | null
  category: CategoryRef | null
  payerId: UUID
  payerName: string
  splitType: SplitType
  shares: ShareDto[]
  myShare: number | null
  createdBy: UUID
  createdByName: string
  canEdit: boolean
  version: number
  createdAt: string
  updatedAt: string
}

export interface Balance {
  userId: UUID
  displayName: string
  status: string
  paid: number
  share: number
  sent: number
  received: number
  balance: number
}

export interface Transfer {
  fromUserId: UUID
  fromName: string
  toUserId: UUID
  toName: string
  amount: number
  currency: string
  pendingSettlementId: UUID | null
}

export interface Settlement {
  id: UUID
  groupId: UUID
  debtorId: UUID
  debtorName: string
  creditorId: UUID
  creditorName: string
  amount: number
  currency: string
  status: 'PENDING' | 'CONFIRMED' | 'REJECTED' | 'CANCELLED'
  note: string | null
  createdBy: UUID
  createdAt: string
  resolvedAt: string | null
  resolvedByName: string | null
  canConfirm: boolean
  canCancel: boolean
}

export interface NamedAmount {
  id: UUID | null
  name: string
  color: string
  icon: string
  amount: number
  count: number
  percentage: number
}

export interface GroupStats {
  currency: string
  totalSpent: number
  expenseCount: number
  averageExpense: number
  byCategory: NamedAmount[]
  byMember: { userId: UUID; displayName: string; paid: number; share: number }[]
  timeline: { period: string; amount: number }[]
  firstDate: string | null
  lastDate: string | null
}

export interface AuditEntry {
  id: UUID
  action: string
  entityType: string
  entityId: UUID | null
  summary: string
  actorId: UUID | null
  actorName: string
  createdAt: string
  details: string | null
}

export interface GroupReport {
  group: GroupSummary
  balances: Balance[]
  transfers: Transfer[]
  settlements: Settlement[]
  allSettled: boolean
  outstanding: number
  stats: GroupStats
}

// ------------------------------------------------------------------ адмін / ML

export interface ClassMetrics {
  label: string
  precision: number
  recall: number
  f1: number
  support: number
}

export interface EvaluationReport {
  dataset: string
  size: number
  accuracy: number
  macroPrecision: number
  macroRecall: number
  macroF1: number
  labels: string[]
  perClass: ClassMetrics[]
  confusionMatrix: number[][]
}

export interface ModelInfo {
  version: string
  algorithm: string
  trainedAt: string
  trainingMillis: number
  trainSize: number
  feedbackSamples: number
  features: number
  labels: string[]
  syntheticTest: EvaluationReport
  handwrittenTest: EvaluationReport
}

export interface AdminOverview {
  usersTotal: number
  usersActive: number
  usersVerified: number
  groupsActive: number
  groupsClosed: number
  personalExpenses: number
  groupExpenses: number
  confirmedSettlements: number
  classificationJobs: Record<string, number>
  mlAccepted: number
  mlCorrected: number
  mlAcceptanceRate: number | null
  feedbackSamples: number
  modelVersion: string | null
}

export interface AdminUser {
  id: UUID
  email: string
  displayName: string
  role: 'USER' | 'ADMIN'
  status: 'ACTIVE' | 'DELETED'
  emailVerified: boolean
  mlConsent: boolean
  preferredCurrency: string
  createdAt: string
}

export interface MailboxEmail {
  id: UUID
  to: string
  subject: string
  body: string
  actionUrl: string | null
  actionLabel: string | null
  delivered: boolean
  createdAt: string
}

export interface BackupInfo {
  name: string
  sizeBytes: number
  createdAt: string
  verified: boolean
  verification: string
}

export interface BackupList {
  supported: boolean
  note: string
  items: BackupInfo[]
}
