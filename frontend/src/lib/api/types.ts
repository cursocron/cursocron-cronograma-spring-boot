export type PlanStatus = "ATIVO" | "ARQUIVADO";
export type PlanOrigin = "MANUAL" | "AI_GENERATED";
export type ParetoBlock = "PRINCIPAL" | "BAIXO_RISCO";
export type TopicPriority = "ALTA" | "MEDIA" | "BAIXA";
export type TopicStatus = "NAO_INICIADO" | "EM_ANDAMENTO" | "DOMINADO";
export type ScheduleStatus = "ATIVO" | "PAUSADO" | "ARQUIVADO";
export type DayOfWeekIso =
  | "MONDAY"
  | "TUESDAY"
  | "WEDNESDAY"
  | "THURSDAY"
  | "FRIDAY"
  | "SATURDAY"
  | "SUNDAY";
export type CalendarExceptionType = "BLOCKED" | "AVAILABLE";
export type SessionStatus = "PENDENTE" | "CONCLUIDO" | "NAO_CONCLUIDO";
export type ExecutionSource = "SCHEDULED_SESSION" | "PUNCTUAL_STUDY";
export type ExecutionOutcome = "CONCLUIDO" | "NAO_CONCLUIDO";
export type RescheduleStrategy =
  | "PUSH_QUEUE"
  | "REABSORB_CIRCULAR"
  | "KEEP_AS_IS"
  | "MOVE_NEXT_DAY_CUSTOM_TIME";
export type KpiScope = "PRINCIPAL" | "CONSOLIDADO";

export interface FieldErrorItem {
  field: string;
  message: string;
}

export interface ProblemDetail {
  type?: string;
  title?: string;
  status?: number;
  detail?: string;
  code?: string;
  fieldErrors?: FieldErrorItem[];
  errors?: Record<string, string | string[]> | FieldErrorItem[];
}

export interface CreateTopicRequest {
  block: ParetoBlock;
  subject: string;
  title: string;
  priority: TopicPriority;
  displayOrder?: number;
  recommendedAction: string;
  questionGoal: number;
}

export interface UpdateTopicRequest {
  block: ParetoBlock;
  subject: string;
  title: string;
  priority: TopicPriority;
  displayOrder: number;
  recommendedAction: string;
  questionGoal: number;
  status: TopicStatus;
}

export interface CreatePlanRequest {
  title: string;
  targetExam: string;
  topics?: CreateTopicRequest[];
}

export interface UpdatePlanRequest {
  title: string;
  targetExam: string;
}

export interface UpdatePlanStatusRequest {
  status: PlanStatus;
}

export interface ReorderTopicsRequest {
  block: ParetoBlock;
  orderedTopicIds: string[];
}

export interface ArchiveTopicRequest {
  archived: boolean;
}

export interface PlanKpisResponse {
  planId: string;
  scope: KpiScope;
  metaTotalQuestoes: number;
  questoesRealizadas: number;
  progressoGeralPercent: number;
  mediaAcertosPercent: number;
  hasAnsweredQuestions: boolean;
}

export interface StudyTopicResponse {
  id: string;
  planId: string;
  block: ParetoBlock;
  subject: string;
  title: string;
  priority: TopicPriority;
  displayOrder: number;
  recommendedAction: string;
  questionGoal: number;
  status: TopicStatus;
  archived: boolean;
  questionsDone: number;
  questionsCorrect: number;
  accuracyPercent: number;
  hasAnsweredQuestions: boolean;
  hasExecutionHistory: boolean;
}

export interface StudyPlanSummaryResponse {
  id: string;
  title: string;
  targetExam: string;
  status: PlanStatus;
  origin: PlanOrigin;
  createdAt: string;
  principalTopicsCount: number;
  lowRiskTopicsCount: number;
}

export interface StudyPlanDetailResponse {
  id: string;
  title: string;
  targetExam: string;
  status: PlanStatus;
  origin: PlanOrigin;
  createdAt: string;
  kpis: PlanKpisResponse;
  principalTopics: StudyTopicResponse[];
  lowRiskTopics: StudyTopicResponse[];
}

export type ScheduleWarningCode = "END_DATE_IN_PAST" | string;

export interface DaySlotDto {
  startTime: string;
  endTime: string;
  crossesMidnight?: boolean;
  topicId: string;
}

export interface WeekDaySlotsDto {
  dayOfWeek: DayOfWeekIso;
  slots: DaySlotDto[];
}

export interface DaySlotTopicResponse {
  id: string;
  subject: string;
  title: string;
  block: ParetoBlock;
  priority: TopicPriority;
  status: TopicStatus;
  eligibleForProjection: boolean;
}

export interface DaySlotResponse {
  position: number;
  startTime: string;
  endTime: string;
  crossesMidnight: boolean;
  topic: DaySlotTopicResponse;
}

export interface WeekDaySlotsResponse {
  dayOfWeek: DayOfWeekIso;
  slots: DaySlotResponse[];
}

export interface CalendarExceptionDto {
  exceptionDate: string;
  exceptionType: CalendarExceptionType;
  reason?: string | null;
  sourceDayOfWeek?: DayOfWeekIso | null;
}

export interface CreateScheduleRequest {
  planId: string;
  name: string;
  startDate: string;
  endDate: string;
  timezone: string;
  weekDays: WeekDaySlotsDto[];
  calendarExceptions?: CalendarExceptionDto[];
}

export interface UpdateScheduleRequest {
  name: string;
  startDate: string;
  endDate: string;
  timezone: string;
  weekDays: WeekDaySlotsDto[];
  calendarExceptions?: CalendarExceptionDto[];
  referenceDate?: string;
}

export interface UpdateScheduleStatusRequest {
  status: ScheduleStatus;
  referenceDate?: string;
}

export interface CyclicScheduleResponse {
  id: string;
  planId: string;
  planTitle: string;
  name: string;
  status: ScheduleStatus;
  startDate: string;
  endDate: string;
  timezone: string;
  weeklySlotsCount: number;
  warnings: ScheduleWarningCode[];
}

export interface CyclicScheduleDetailResponse extends CyclicScheduleResponse {
  weekDays: WeekDaySlotsResponse[];
  calendarExceptions: CalendarExceptionDto[];
}

export interface UpdateSessionPeriodRequest {
  plannedStartAt: string;
  plannedEndAt: string;
}

export interface CompleteSessionRequest {
  actualStartAt: string;
  actualEndAt: string;
  questionsDone: number;
  questionsCorrect: number;
  resultingTopicStatus: "EM_ANDAMENTO" | "DOMINADO";
}

export interface PunctualCheckInRequest {
  actualStartAt: string;
  actualEndAt: string;
  questionsDone: number;
  questionsCorrect: number;
  resultingTopicStatus: "EM_ANDAMENTO" | "DOMINADO";
}

export interface ExecutionLogPageResponse {
  items: ExecutionLogResponse[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface CheckInResultResponse {
  executionLog: ExecutionLogResponse;
  updatedTopic: StudyTopicResponse;
  principalKpis: PlanKpisResponse;
  consolidatedKpis: PlanKpisResponse;
}

export interface MissSessionRequest {
  strategy: RescheduleStrategy;
  referenceDate?: string;
  plannedStartAt?: string;
  plannedEndAt?: string;
}

export interface UpdateSessionTimeRequest {
  plannedStartAt: string;
  plannedEndAt: string;
}

export interface CreateSessionRequest {
  scheduleId: string;
  topicId: string;
  plannedStartAt: string;
  plannedEndAt: string;
}

export interface MissSessionResultResponse {
  executionLog: ExecutionLogResponse;
  strategyApplied: RescheduleStrategy;
  affectedScheduleId: string;
  rescheduledSessions: ScheduledSessionResponse[];
  unplacedCount: number;
  noSlotAvailable: boolean;
}

export interface ReopenSessionRequest {
  referenceDate?: string;
}

export interface ReopenSessionResultResponse {
  session: ScheduledSessionResponse;
  updatedTopic: StudyTopicResponse;
  principalKpis: PlanKpisResponse;
  consolidatedKpis: PlanKpisResponse;
}

export interface ExecutionLogResponse {
  id: string;
  planId: string;
  scheduleId?: string | null;
  scheduleName?: string | null;
  scheduledSessionId?: string | null;
  topicId: string;
  topicSubject: string;
  topicTitle: string;
  topicBlock: ParetoBlock;
  executionSource: ExecutionSource;
  plannedStartAt?: string | null;
  plannedEndAt?: string | null;
  actualStartAt?: string | null;
  actualEndAt?: string | null;
  recordedAt: string;
  outcome: ExecutionOutcome;
  questionsDone: number;
  questionsCorrect: number;
  rescheduleStrategy?: RescheduleStrategy | null;
  resultingTopicStatus: TopicStatus;
}

export interface ScheduledSessionResponse {
  id: string;
  planId: string;
  scheduleId: string;
  scheduleName: string;
  topicId: string;
  subject: string;
  topicTitle: string;
  block: ParetoBlock;
  priority: TopicPriority;
  recommendedAction: string;
  topicStatus: TopicStatus;
  questionGoal: number;
  topicQuestionsDone: number;
  topicQuestionsCorrect: number;
  topicAccuracyPercent: number;
  scheduledDate: string;
  plannedStartAt: string;
  plannedEndAt: string;
  cycleRound: number;
  isReabsorbed: boolean;
  status: SessionStatus;
  hasTimeConflict: boolean;
  conflictingSessionIds: string[];
  recentExecutions?: ExecutionLogResponse[];
}

export interface TodayDashboardResponse {
  referenceDate: string;
  timezone: string;
  activePlan: StudyPlanSummaryResponse | null;
  kpis: PlanKpisResponse | null;
  activeSchedules: CyclicScheduleResponse[];
  overdueSessions: ScheduledSessionResponse[];
  todaySessions: ScheduledSessionResponse[];
  nextUpcomingSession: ScheduledSessionResponse | null;
}
