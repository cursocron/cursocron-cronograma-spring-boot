"use client";

import { useCallback, useEffect, useMemo, useState } from "react";
import toast from "react-hot-toast";
import { AlertTriangle, Archive } from "lucide-react";
import { ApiError } from "@/lib/api/client";
import { getPlanDetail, listPlans } from "@/lib/api/plans";
import {
  createSchedule,
  deleteSchedule,
  getScheduleDetail,
  listSchedules,
  updateSchedule,
  updateScheduleStatus,
} from "@/lib/api/schedules";
import {
  createSession,
  deleteSession,
  listSessions,
  missSession,
  reopenSession,
  updateSessionPeriod,
  updateSessionTime,
} from "@/lib/api/sessions";
import type {
  CreateScheduleRequest,
  CyclicScheduleDetailResponse,
  CyclicScheduleResponse,
  RescheduleStrategy,
  ScheduledSessionResponse,
  StudyPlanDetailResponse,
  StudyPlanSummaryResponse,
  UpdateScheduleRequest,
} from "@/lib/api/types";
import { getLocalReferenceDate } from "@/lib/date/formatters";
import { ScheduleManagerPanel } from "@/components/calendar/ScheduleManagerPanel";
import { AddSessionSlotDialog } from "@/components/calendar/AddSessionSlotDialog";
import {
  CalendarAgendaView,
  type CalendarViewMode,
} from "@/components/calendar/CalendarAgendaView";
import { EditSessionPeriodDialog } from "@/components/calendar/EditSessionPeriodDialog";
import { MissedSessionModal } from "@/components/today/MissedSessionModal";

interface ScheduleConflictState {
  scheduleId: string;
  scheduleName: string;
  message: string;
}

function parseIsoDateUtc(dateStr: string): Date {
  const [y, m, d] = dateStr.split("-").map(Number);
  return new Date(Date.UTC(y, m - 1, d, 12, 0, 0));
}

function toIsoDateUtc(date: Date): string {
  const y = date.getUTCFullYear();
  const m = String(date.getUTCMonth() + 1).padStart(2, "0");
  const d = String(date.getUTCDate()).padStart(2, "0");
  return `${y}-${m}-${d}`;
}

function addDaysIso(dateStr: string, delta: number): string {
  const d = parseIsoDateUtc(dateStr);
  d.setUTCDate(d.getUTCDate() + delta);
  return toIsoDateUtc(d);
}

function addMonthsIso(dateStr: string, delta: number): string {
  const d = parseIsoDateUtc(dateStr);
  d.setUTCMonth(d.getUTCMonth() + delta, 1);
  return toIsoDateUtc(d);
}

function getMondayOfWeek(dateStr: string): string {
  const d = parseIsoDateUtc(dateStr);
  const dow = d.getUTCDay();
  const diffToMonday = dow === 0 ? -6 : 1 - dow;
  d.setUTCDate(d.getUTCDate() + diffToMonday);
  return toIsoDateUtc(d);
}

function computeVisibleDateRange(
  viewMode: CalendarViewMode,
  selectedDate: string
): { from: string; to: string } {
  if (viewMode === "day") {
    return { from: selectedDate, to: selectedDate };
  }
  if (viewMode === "week") {
    const monday = getMondayOfWeek(selectedDate);
    return { from: monday, to: addDaysIso(monday, 6) };
  }
  const anchor = parseIsoDateUtc(selectedDate);
  const firstOfMonth = new Date(
    Date.UTC(anchor.getUTCFullYear(), anchor.getUTCMonth(), 1, 12, 0, 0)
  );
  const lastOfMonth = new Date(
    Date.UTC(anchor.getUTCFullYear(), anchor.getUTCMonth() + 1, 0, 12, 0, 0)
  );
  const gridStart = getMondayOfWeek(toIsoDateUtc(firstOfMonth));
  const lastIso = toIsoDateUtc(lastOfMonth);
  let gridEnd = lastIso;
  while (parseIsoDateUtc(gridEnd).getUTCDay() !== 0) {
    gridEnd = addDaysIso(gridEnd, 1);
  }
  return { from: gridStart, to: gridEnd };
}

export default function CalendarPage() {
  const [plans, setPlans] = useState<StudyPlanSummaryResponse[]>([]);
  const [planDetailsById, setPlanDetailsById] = useState<
    Record<string, StudyPlanDetailResponse>
  >({});

  const [schedules, setSchedules] = useState<CyclicScheduleResponse[]>([]);
  const [selectedScheduleId, setSelectedScheduleId] = useState<string | null>(
    null
  );
  const [selectedScheduleDetail, setSelectedScheduleDetail] =
    useState<CyclicScheduleDetailResponse | null>(null);

  const [viewMode, setViewMode] = useState<CalendarViewMode>("month");
  const [selectedDate, setSelectedDate] = useState<string>(() =>
    getLocalReferenceDate()
  );
  const [filterScheduleId, setFilterScheduleId] = useState<string | "ALL">(
    "ALL"
  );
  const [includePausedSchedules, setIncludePausedSchedules] = useState(false);

  const [sessions, setSessions] = useState<ScheduledSessionResponse[]>([]);
  const [loadingSessions, setLoadingSessions] = useState(true);
  const [busyScheduleId, setBusyScheduleId] = useState<string | null>(null);
  const [addSlotDate, setAddSlotDate] = useState<string | null>(null);
  const [addSlotSubmitting, setAddSlotSubmitting] = useState(false);
  const [addSlotError, setAddSlotError] = useState<string | null>(null);
  const [globalError, setGlobalError] = useState<string | null>(null);
  const [conflictAlert, setConflictAlert] =
    useState<ScheduleConflictState | null>(null);

  // Edit session period modal
  const [editingSession, setEditingSession] =
    useState<ScheduledSessionResponse | null>(null);
  const [periodSubmitting, setPeriodSubmitting] = useState(false);
  const [periodError, setPeriodError] = useState<string | null>(null);

  // Missed session reschedule modal
  const [sessionToMiss, setSessionToMiss] =
    useState<ScheduledSessionResponse | null>(null);
  const [missingSession, setMissingSession] = useState(false);
  const [missError, setMissError] = useState<string | null>(null);
  const [feedbackNotice, setFeedbackNotice] = useState<string | null>(null);

  useEffect(() => {
    if (globalError) toast.error(globalError);
  }, [globalError]);

  useEffect(() => {
    if (feedbackNotice) toast.success(feedbackNotice);
  }, [feedbackNotice]);

  const visibleRange = useMemo(
    () => computeVisibleDateRange(viewMode, selectedDate),
    [viewMode, selectedDate]
  );

  const ensurePlanDetail = useCallback(
    async (planId: string): Promise<StudyPlanDetailResponse | null> => {
      if (planDetailsById[planId]) {
        return planDetailsById[planId];
      }
      try {
        const detail = await getPlanDetail(planId, {
          scope: "PRINCIPAL",
          includeArchivedTopics: false,
        });
        setPlanDetailsById((prev) => ({ ...prev, [planId]: detail }));
        return detail;
      } catch (err) {
        setGlobalError(
          err instanceof Error
            ? err.message
            : "Não foi possível carregar os tópicos do plano."
        );
        return null;
      }
    },
    [planDetailsById]
  );

  const fetchPlansAndSchedules = useCallback(
    async (preferredScheduleId?: string | null) => {
      setGlobalError(null);
      try {
        const [plansRes, schedulesRes] = await Promise.all([
          listPlans(),
          listSchedules(),
        ]);
        setPlans(plansRes);
        setSchedules(schedulesRes);
        setSelectedScheduleId((current) => {
          const candidate =
            preferredScheduleId !== undefined ? preferredScheduleId : current;
          if (candidate && schedulesRes.some((s) => s.id === candidate)) {
            return candidate;
          }
          const firstActive = schedulesRes.find((s) => s.status === "ATIVO");
          return firstActive?.id ?? schedulesRes[0]?.id ?? null;
        });
      } catch (err) {
        setGlobalError(
          err instanceof Error
            ? err.message
            : "Não foi possível carregar cronogramas e planos."
        );
      }
    },
    []
  );

  const fetchSelectedScheduleDetail = useCallback(
    async (scheduleId: string) => {
      try {
        const detail = await getScheduleDetail(scheduleId);
        setSelectedScheduleDetail(detail);
      } catch (err) {
        setGlobalError(
          err instanceof Error
            ? err.message
            : "Não foi possível carregar detalhes do cronograma."
        );
      }
    },
    []
  );

  const fetchSessions = useCallback(async () => {
    setLoadingSessions(true);
    setGlobalError(null);
    try {
      const data = await listSessions({
        from: visibleRange.from,
        to: visibleRange.to,
        scheduleId: filterScheduleId === "ALL" ? undefined : filterScheduleId,
        includePausedSchedules,
      });
      setSessions(data);
    } catch (err) {
      setGlobalError(
        err instanceof Error
          ? err.message
          : "Não foi possível carregar os eventos do calendário."
      );
    } finally {
      setLoadingSessions(false);
    }
  }, [
    visibleRange.from,
    visibleRange.to,
    filterScheduleId,
    includePausedSchedules,
  ]);

  useEffect(() => {
    void fetchPlansAndSchedules();
  }, [fetchPlansAndSchedules]);

  useEffect(() => {
    if (!selectedScheduleId) {
      setSelectedScheduleDetail(null);
      return;
    }
    void fetchSelectedScheduleDetail(selectedScheduleId);
  }, [selectedScheduleId, fetchSelectedScheduleDetail]);

  useEffect(() => {
    void fetchSessions();
  }, [fetchSessions]);

  async function handleCreateSchedule(payload: CreateScheduleRequest) {
    const created = await createSchedule(payload);
    setConflictAlert(null);
    await fetchPlansAndSchedules(created.id);
    setSelectedScheduleDetail(created);
    await fetchSessions();
  }

  async function handleUpdateSchedule(
    scheduleId: string,
    payload: UpdateScheduleRequest
  ) {
    const updated = await updateSchedule(scheduleId, payload);
    setConflictAlert(null);
    await fetchPlansAndSchedules(updated.id);
    setSelectedScheduleDetail(updated);
    await fetchSessions();
  }

  async function handleChangeScheduleStatus(
    scheduleId: string,
    status: "ATIVO" | "PAUSADO" | "ARQUIVADO"
  ) {
    setBusyScheduleId(scheduleId);
    setGlobalError(null);
    setConflictAlert(null);
    try {
      await updateScheduleStatus(scheduleId, {
        status,
        referenceDate: getLocalReferenceDate(),
      });
      await fetchPlansAndSchedules(scheduleId);
      if (selectedScheduleId === scheduleId) {
        await fetchSelectedScheduleDetail(scheduleId);
      }
      await fetchSessions();
    } catch (err) {
      setGlobalError(
        err instanceof Error
          ? err.message
          : "Não foi possível alterar o status do cronograma."
      );
    } finally {
      setBusyScheduleId(null);
    }
  }

  async function handleDeleteSchedule(schedule: CyclicScheduleResponse) {
    setBusyScheduleId(schedule.id);
    setGlobalError(null);
    setConflictAlert(null);
    try {
      await deleteSchedule(schedule.id);
      if (filterScheduleId === schedule.id) {
        setFilterScheduleId("ALL");
      }
      await fetchPlansAndSchedules(null);
      await fetchSessions();
    } catch (err) {
      if (err instanceof ApiError && err.isHistoricalProtection) {
        setConflictAlert({
          scheduleId: schedule.id,
          scheduleName: schedule.name,
          message: err.message,
        });
      } else {
        setGlobalError(
          err instanceof Error
            ? err.message
            : "Não foi possível excluir o cronograma."
        );
      }
    } finally {
      setBusyScheduleId(null);
    }
  }

  function handleNavigatePeriod(direction: -1 | 1) {
    if (viewMode === "month") {
      setSelectedDate((curr) => addMonthsIso(curr, direction));
    } else if (viewMode === "week") {
      setSelectedDate((curr) => addDaysIso(curr, direction * 7));
    } else {
      setSelectedDate((curr) => addDaysIso(curr, direction));
    }
  }

  function handleJumpToday() {
    setSelectedDate(getLocalReferenceDate());
  }

  async function handleSubmitSessionPeriod(
    sessionId: string,
    payload: { plannedStartAt: string; plannedEndAt: string }
  ) {
    setPeriodSubmitting(true);
    setPeriodError(null);
    try {
      await updateSessionTime(sessionId, payload);
      setEditingSession(null);
      await fetchSessions();
    } catch (err) {
      setPeriodError(
        err instanceof Error
          ? err.message
          : "Não foi possível atualizar o período do evento."
      );
    } finally {
      setPeriodSubmitting(false);
    }
  }

  async function handleConfirmMissSession(
    sessionId: string,
    strategy: RescheduleStrategy,
    customPeriod?: { plannedStartAt: string; plannedEndAt: string }
  ) {
    setMissingSession(true);
    setMissError(null);
    setFeedbackNotice(null);
    try {
      const result = await missSession(sessionId, {
        strategy,
        referenceDate: getLocalReferenceDate(),
        ...(customPeriod ?? {}),
      });
      setSessionToMiss(null);
      const strategyLabel =
        strategy === "MOVE_NEXT_DAY_CUSTOM_TIME"
          ? "Jogar para o próximo dia (horário personalizado)"
          : strategy === "PUSH_QUEUE"
            ? "Empurrar fila (+1 dia)"
            : strategy === "REABSORB_CIRCULAR"
              ? "Reabsorver no ciclo (Fila Circular)"
              : "Manter como está";
      if (result.noSlotAvailable) {
        setFeedbackNotice(
          `Sessão registrada como não concluída (${strategyLabel}). Não houve slot livre disponível até a data fim do cronograma — agenda futura mantida sem alterações.`
        );
      } else if (result.unplacedCount > 0) {
        setFeedbackNotice(
          `Sessão registrada como não concluída (${strategyLabel}). Atenção: ${result.unplacedCount} item(ns) ficaram além da data fim do cronograma e não foram criados.`
        );
      } else {
        setFeedbackNotice(
          `Sessão registrada como não concluída (${strategyLabel}). Histórico preservado e agenda atualizada.`
        );
      }
      await fetchSessions();
    } catch (err) {
      setMissError(
        err instanceof Error
          ? err.message
          : "Não foi possível aplicar a estratégia de reagendamento."
      );
    } finally {
      setMissingSession(false);
    }
  }

  return (
    <div className="flex flex-col gap-5">
      <header className="flex flex-col gap-1">
        <h1 className="text-2xl font-semibold tracking-tight text-on-canvas">
          Cronograma Cíclico &amp; Calendário
        </h1>
        <p className="text-sm text-muted">
          Gerencie múltiplos cronogramas cíclicos simultâneos com horários
          definidos, detecção visual de sobreposição e preservação total do
          histórico.
        </p>
      </header>

      {conflictAlert && (
        <div
          role="alert"
          className="flex flex-col gap-3 rounded-xl border border-warning/50 bg-warning-container px-4 py-3 text-xs text-warning-on-container sm:flex-row sm:items-center sm:justify-between"
        >
          <div className="flex items-start gap-2">
            <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" />
            <div>
              <p className="font-semibold">
                Histórico protegido: &ldquo;{conflictAlert.scheduleName}&rdquo;
              </p>
              <p className="mt-0.5">{conflictAlert.message}</p>
            </div>
          </div>
          <div className="flex shrink-0 items-center gap-2">
            <button
              type="button"
              onClick={() =>
                void handleChangeScheduleStatus(
                  conflictAlert.scheduleId,
                  "ARQUIVADO"
                )
              }
              className="inline-flex items-center gap-1.5 rounded-lg bg-warning px-3 py-1.5 text-xs font-semibold text-warning-foreground hover:opacity-90"
            >
              <Archive className="h-3.5 w-3.5" />
              <span>Arquivar cronograma</span>
            </button>
            <button
              type="button"
              onClick={() => setConflictAlert(null)}
              className="rounded-lg border border-warning/40 px-2.5 py-1.5 text-xs font-medium hover:bg-warning/10"
            >
              Dispensar
            </button>
          </div>
        </div>
      )}

      {/* 12-column responsive layout matching Stitch prototype */}
      <div className="grid grid-cols-1 items-start gap-6 lg:grid-cols-12">
        <div className="lg:col-span-4">
          <ScheduleManagerPanel
            plans={plans}
            planDetailsById={planDetailsById}
            onEnsurePlanDetail={ensurePlanDetail}
            schedules={schedules}
            selectedScheduleDetail={selectedScheduleDetail}
            selectedScheduleId={selectedScheduleId}
            onSelectSchedule={(id) => setSelectedScheduleId(id)}
            onCreateSchedule={handleCreateSchedule}
            onUpdateSchedule={handleUpdateSchedule}
            onChangeStatus={handleChangeScheduleStatus}
            onDeleteSchedule={handleDeleteSchedule}
            busyScheduleId={busyScheduleId}
          />
        </div>

        <div className="lg:col-span-8">
          <CalendarAgendaView
            viewMode={viewMode}
            onViewModeChange={setViewMode}
            selectedDate={selectedDate}
            onSelectDate={setSelectedDate}
            onNavigatePeriod={handleNavigatePeriod}
            onJumpToday={handleJumpToday}
            schedules={schedules}
            filterScheduleId={filterScheduleId}
            onFilterScheduleChange={setFilterScheduleId}
            includePausedSchedules={includePausedSchedules}
            onToggleIncludePaused={setIncludePausedSchedules}
            sessions={sessions}
            loading={loadingSessions}
            onEditSessionPeriod={(session) => {
              setPeriodError(null);
              setEditingSession(session);
            }}
            onMissSession={(session) => {
              setMissError(null);
              setFeedbackNotice(null);
              setSessionToMiss(session);
            }}
            onReopenSession={async (session) => {
              setFeedbackNotice(null);
              try {
                const result = await reopenSession(session.id);
                setSessions((prev) =>
                  prev.map((s) => (s.id === session.id ? result.session : s))
                );
                setFeedbackNotice("Status da sessão revertido para pendente.");
              } catch (err) {
                toast.error(
                  err instanceof Error
                    ? err.message
                    : "Não foi possível desfazer o status da sessão."
                );
              }
            }}
            onDeleteSession={async (session) => {
              setFeedbackNotice(null);
              try {
                await deleteSession(session.id);
                setSessions((prev) => prev.filter((s) => s.id !== session.id));
                setFeedbackNotice("Slot excluído.");
              } catch (err) {
                toast.error(
                  err instanceof Error
                    ? err.message
                    : "Não foi possível excluir o slot."
                );
              }
            }}
            onAddForDate={(date) => {
              setAddSlotError(null);
              setAddSlotDate(date);
            }}
          />
        </div>
      </div>

      <AddSessionSlotDialog
        open={addSlotDate !== null}
        selectedDate={addSlotDate}
        schedules={schedules}
        planDetailsById={planDetailsById}
        onEnsurePlanDetail={ensurePlanDetail}
        submitting={addSlotSubmitting}
        serverError={addSlotError}
        onClose={() => {
          setAddSlotDate(null);
          setAddSlotError(null);
        }}
        onSubmit={async (payload) => {
          setAddSlotSubmitting(true);
          setAddSlotError(null);
          try {
            const created = await createSession(payload);
            setSessions((prev) => [...prev, created]);
            setAddSlotDate(null);
            setFeedbackNotice("Slot adicionado.");
          } catch (err) {
            setAddSlotError(
              err instanceof Error
                ? err.message
                : "Não foi possível adicionar o slot."
            );
          } finally {
            setAddSlotSubmitting(false);
          }
        }}
      />

      <EditSessionPeriodDialog
        open={editingSession !== null}
        session={editingSession}
        submitting={periodSubmitting}
        serverError={periodError}
        onClose={() => {
          setEditingSession(null);
          setPeriodError(null);
        }}
        onSubmit={handleSubmitSessionPeriod}
      />

      <MissedSessionModal
        open={sessionToMiss !== null}
        session={sessionToMiss}
        submitting={missingSession}
        serverError={missError}
        onClose={() => {
          if (missingSession) return;
          setSessionToMiss(null);
          setMissError(null);
        }}
        onConfirm={handleConfirmMissSession}
      />
    </div>
  );
}
