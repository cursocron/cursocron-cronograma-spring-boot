"use client";

import { useCallback, useEffect, useMemo, useState } from "react";
import Link from "next/link";
import toast from "react-hot-toast";
import {
  ArrowRight,
  BookOpen,
  Calendar,
  CalendarCheck2,
  Clock,
  Layers,
  Sparkles,
} from "lucide-react";
import { recordPunctualCheckIn } from "@/lib/api/history";
import { getPlanDetail, listPlans } from "@/lib/api/plans";
import {
  completeSession,
  deleteSession,
  missSession,
  reopenSession,
} from "@/lib/api/sessions";
import { getTodayDashboard } from "@/lib/api/today";
import type {
  CompleteSessionRequest,
  KpiScope,
  PunctualCheckInRequest,
  RescheduleStrategy,
  ScheduledSessionResponse,
  StudyPlanSummaryResponse,
  StudyTopicResponse,
  TodayDashboardResponse,
} from "@/lib/api/types";
import {
  formatDatePtBr,
  formatTimeRange,
  getLocalReferenceDate,
  getLocalTimezone,
} from "@/lib/date/formatters";
import { PlanFocusSelector } from "@/components/layout/PlanFocusSelector";
import { KpiScopeToggle } from "@/components/kpi/KpiScopeToggle";
import { KpiHeaderGrid } from "@/components/kpi/KpiHeaderGrid";
import { OverdueSessionsBanner } from "@/components/today/OverdueSessionsBanner";
import { SessionEventCard } from "@/components/today/SessionEventCard";
import { CheckInBottomSheet } from "@/components/today/CheckInBottomSheet";
import { MissedSessionModal } from "@/components/today/MissedSessionModal";
import { PunctualStudySheet } from "@/components/plans/PunctualStudySheet";

const STRATEGY_FEEDBACK_LABELS: Record<RescheduleStrategy, string> = {
  PUSH_QUEUE:
    "Sessão registrada como não concluída. Fila empurrada (+1 dia disponível) com histórico preservado.",
  REABSORB_CIRCULAR:
    "Sessão registrada como não concluída. Tópico reabsorvido na fila circular sem alterar datas da volta atual.",
  KEEP_AS_IS:
    "Sessão registrada como não concluída no histórico imutável. Agenda futura mantida intacta.",
  MOVE_NEXT_DAY_CUSTOM_TIME:
    "Sessão registrada como não concluída e reagendada para o próximo dia no horário personalizado.",
};

function formatLongDatePtBr(isoDate: string): string {
  try {
    const date = new Date(`${isoDate}T12:00:00Z`);
    return new Intl.DateTimeFormat("pt-BR", {
      weekday: "long",
      day: "2-digit",
      month: "long",
      timeZone: "UTC",
    }).format(date);
  } catch {
    return isoDate;
  }
}

export default function TodayPage() {
  const [plans, setPlans] = useState<StudyPlanSummaryResponse[]>([]);
  const [selectedPlanId, setSelectedPlanId] = useState<string | undefined>(
    undefined
  );
  const [selectedScheduleId, setSelectedScheduleId] = useState<
    string | undefined
  >(undefined);
  const [scope, setScope] = useState<KpiScope>("PRINCIPAL");
  const [dashboard, setDashboard] = useState<TodayDashboardResponse | null>(
    null
  );
  const [loading, setLoading] = useState(true);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [sessionToComplete, setSessionToComplete] =
    useState<ScheduledSessionResponse | null>(null);
  const [completingSession, setCompletingSession] = useState(false);
  const [checkInError, setCheckInError] = useState<string | null>(null);
  const [sessionToMiss, setSessionToMiss] =
    useState<ScheduledSessionResponse | null>(null);
  const [missingSession, setMissingSession] = useState(false);
  const [missError, setMissError] = useState<string | null>(null);
  const [punctualSheetOpen, setPunctualSheetOpen] = useState(false);
  const [punctualLowRiskTopics, setPunctualLowRiskTopics] = useState<
    StudyTopicResponse[]
  >([]);
  const [loadingPunctualTopics, setLoadingPunctualTopics] = useState(false);
  const [punctualSubmitting, setPunctualSubmitting] = useState(false);
  const [punctualError, setPunctualError] = useState<string | null>(null);

  const loadDashboard = useCallback(
    async (opts?: {
      planId?: string;
      scheduleId?: string;
      scope?: KpiScope;
    }) => {
      setLoading(true);
      setErrorMessage(null);
      try {
        const effectivePlanId = opts?.planId ?? selectedPlanId;
        const effectiveScheduleId =
          opts && "scheduleId" in opts ? opts.scheduleId : selectedScheduleId;
        const effectiveScope = opts?.scope ?? scope;

        const [activePlans, todayPayload] = await Promise.all([
          listPlans("ATIVO"),
          getTodayDashboard({
            planId: effectivePlanId,
            scheduleId: effectiveScheduleId,
            scope: effectiveScope,
            referenceDate: getLocalReferenceDate(),
            timezone: getLocalTimezone(),
          }),
        ]);

        setPlans(activePlans);
        setDashboard(todayPayload);
        if (!effectivePlanId && todayPayload.activePlan) {
          setSelectedPlanId(todayPayload.activePlan.id);
        }
      } catch (err) {
        const message =
          err instanceof Error
            ? err.message
            : "Não foi possível carregar a Tela do Dia.";
        setErrorMessage(message);
      } finally {
        setLoading(false);
      }
    },
    [scope, selectedPlanId, selectedScheduleId]
  );

  useEffect(() => {
    void loadDashboard();
  }, [loadDashboard]);

  useEffect(() => {
    if (!errorMessage) return;
    toast.error(
      (notification) => (
        <div className="flex w-full flex-col gap-2 sm:flex-row sm:items-center sm:justify-between">
          <span className="min-w-0 break-words">{errorMessage}</span>
          <button
            type="button"
            onClick={() => {
              toast.dismiss(notification.id);
              void loadDashboard();
            }}
            className="shrink-0 rounded-lg border border-current/20 px-3 py-1.5 text-xs font-semibold hover:bg-black/5 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2"
          >
            Tentar novamente
          </button>
        </div>
      ),
      { duration: Infinity }
    );
  }, [errorMessage, loadDashboard]);

  function handlePlanChange(nextPlanId: string) {
    setSelectedPlanId(nextPlanId);
  }

  function handleScopeChange(nextScope: KpiScope) {
    setScope(nextScope);
  }

  function handleScheduleFilter(nextScheduleId: string | undefined) {
    setSelectedScheduleId(nextScheduleId);
  }

  function handleRequestCompleteSession(session: ScheduledSessionResponse) {
    setCheckInError(null);
    setSessionToComplete(session);
  }

  async function handleReopenSession(session: ScheduledSessionResponse) {
    try {
      const result = await reopenSession(session.id, {
        referenceDate: dashboard?.referenceDate,
      });

      setDashboard((prev) => {
        if (!prev) return prev;
        const updatedKpis =
          prev.activePlan && prev.activePlan.id === result.principalKpis.planId
            ? scope === "CONSOLIDADO"
              ? result.consolidatedKpis
              : result.principalKpis
            : prev.kpis;

        return {
          ...prev,
          kpis: updatedKpis,
          todaySessions: prev.todaySessions.map((s) =>
            s.id === session.id ? result.session : s
          ),
        };
      });
      toast.success("Status da sessão revertido para pendente.");
      void loadDashboard({ scope });
    } catch (err) {
      toast.error(
        err instanceof Error
          ? err.message
          : "Não foi possível desfazer o status da sessão."
      );
    }
  }

  async function handleDeleteSession(session: ScheduledSessionResponse) {
    try {
      await deleteSession(session.id);
      setDashboard((prev) => {
        if (!prev) return prev;
        return {
          ...prev,
          todaySessions: prev.todaySessions.filter((s) => s.id !== session.id),
          overdueSessions: prev.overdueSessions.filter(
            (s) => s.id !== session.id
          ),
        };
      });
      toast.success("Slot excluído.");
      void loadDashboard({ scope });
    } catch (err) {
      toast.error(
        err instanceof Error ? err.message : "Não foi possível excluir o slot."
      );
    }
  }

  function handleCloseCheckIn() {
    if (completingSession) return;
    setSessionToComplete(null);
    setCheckInError(null);
  }

  async function handleConfirmCheckIn(
    sessionId: string,
    payload: CompleteSessionRequest
  ) {
    setCompletingSession(true);
    setCheckInError(null);
    try {
      const result = await completeSession(sessionId, payload);

      // Update KPIs and session state immediately before full dashboard refresh
      setDashboard((prev) => {
        if (!prev) return prev;
        const updatedKpis =
          prev.activePlan && prev.activePlan.id === result.principalKpis.planId
            ? scope === "CONSOLIDADO"
              ? result.consolidatedKpis
              : result.principalKpis
            : prev.kpis;

        return {
          ...prev,
          kpis: updatedKpis,
          overdueSessions: prev.overdueSessions.filter(
            (s) => s.id !== sessionId
          ),
          todaySessions: prev.todaySessions.map((s) =>
            s.id === sessionId
              ? {
                  ...s,
                  status: "CONCLUIDO",
                  topicStatus: result.updatedTopic.status,
                  topicQuestionsDone: result.updatedTopic.questionsDone,
                  topicQuestionsCorrect: result.updatedTopic.questionsCorrect,
                  topicAccuracyPercent: result.updatedTopic.accuracyPercent,
                }
              : s
          ),
        };
      });

      setSessionToComplete(null);
      toast.success("Sessão registrada e KPIs atualizados.");
      await loadDashboard();
    } catch (err) {
      const message =
        err instanceof Error
          ? err.message
          : "Não foi possível registrar o check-in da sessão.";
      setCheckInError(message);
    } finally {
      setCompletingSession(false);
    }
  }

  function handleRequestMissSession(session: ScheduledSessionResponse) {
    setMissError(null);
    setSessionToMiss(session);
  }

  function handleCloseMissModal() {
    if (missingSession) return;
    setSessionToMiss(null);
    setMissError(null);
  }

  async function handleOpenPunctualShortcut() {
    if (!activePlan) return;
    setLoadingPunctualTopics(true);
    setPunctualError(null);
    try {
      const detail = await getPlanDetail(activePlan.id, { scope });
      setPunctualLowRiskTopics(detail.lowRiskTopics.filter((t) => !t.archived));
      setPunctualSheetOpen(true);
    } catch (err) {
      toast.error(
        err instanceof Error
          ? err.message
          : "Não foi possível carregar os tópicos de Baixo Risco."
      );
    } finally {
      setLoadingPunctualTopics(false);
    }
  }

  function handleClosePunctualSheet() {
    if (punctualSubmitting) return;
    setPunctualSheetOpen(false);
    setPunctualError(null);
  }

  async function handleConfirmPunctualFromToday(
    topicId: string,
    payload: PunctualCheckInRequest
  ) {
    setPunctualSubmitting(true);
    setPunctualError(null);
    try {
      const result = await recordPunctualCheckIn(topicId, payload);
      setDashboard((prev) => {
        if (!prev) return prev;
        const updatedKpis =
          prev.activePlan && prev.activePlan.id === result.principalKpis.planId
            ? scope === "CONSOLIDADO"
              ? result.consolidatedKpis
              : result.principalKpis
            : prev.kpis;
        return { ...prev, kpis: updatedKpis };
      });
      setPunctualSheetOpen(false);
      toast.success(
        scope === "CONSOLIDADO"
          ? "Consulta pontual salva no histórico imutável e KPIs consolidados atualizados."
          : "Consulta pontual salva no histórico imutável. KPIs do Bloco Principal (80/20) mantidos isolados."
      );
      await loadDashboard();
    } catch (err) {
      setPunctualError(
        err instanceof Error
          ? err.message
          : "Não foi possível registrar a consulta pontual."
      );
    } finally {
      setPunctualSubmitting(false);
    }
  }

  async function handleConfirmMissSession(
    sessionId: string,
    strategy: RescheduleStrategy,
    customPeriod?: { plannedStartAt: string; plannedEndAt: string }
  ) {
    setMissingSession(true);
    setMissError(null);
    try {
      const result = await missSession(sessionId, {
        strategy,
        referenceDate: dashboard?.referenceDate ?? getLocalReferenceDate(),
        ...(customPeriod ?? {}),
      });

      setDashboard((prev) => {
        if (!prev) return prev;
        return {
          ...prev,
          overdueSessions: prev.overdueSessions.filter(
            (s) => s.id !== sessionId
          ),
          todaySessions: prev.todaySessions.map((s) =>
            s.id === sessionId ? { ...s, status: "NAO_CONCLUIDO" } : s
          ),
        };
      });

      setSessionToMiss(null);
      if (result.noSlotAvailable) {
        toast.success(
          "Sessão registrada como não concluída. Não há slot livre disponível até a data fim do cronograma; a agenda futura foi mantida intacta."
        );
      } else if (result.unplacedCount > 0) {
        toast.success(
          `Sessão registrada como não concluída (Empurrar fila). Atenção: ${result.unplacedCount} item(ns) excederam a data fim do cronograma e não foram agendados fora do período.`
        );
      } else {
        toast.success(STRATEGY_FEEDBACK_LABELS[strategy]);
      }
      await loadDashboard();
    } catch (err) {
      const message =
        err instanceof Error
          ? err.message
          : "Não foi possível aplicar a estratégia de reagendamento.";
      setMissError(message);
    } finally {
      setMissingSession(false);
    }
  }

  const formattedTodayDate = useMemo(() => {
    const refDate = dashboard?.referenceDate ?? getLocalReferenceDate();
    return formatLongDatePtBr(refDate);
  }, [dashboard?.referenceDate]);

  const activePlan = dashboard?.activePlan ?? null;
  const activeSchedules = dashboard?.activeSchedules ?? [];
  const overdueSessions = dashboard?.overdueSessions ?? [];
  const todaySessions = useMemo(
    () => dashboard?.todaySessions ?? [],
    [dashboard?.todaySessions]
  );
  const nextUpcoming = dashboard?.nextUpcomingSession ?? null;
  const firstPendingTodayId = useMemo(
    () => todaySessions.find((s) => s.status === "PENDENTE")?.id ?? null,
    [todaySessions]
  );

  return (
    <div className="flex flex-col gap-5 sm:gap-6">
      {/* Top Header: Active Plan Selector + Scope Toggle */}
      <header className="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-3">
        <PlanFocusSelector
          plans={plans}
          activePlan={activePlan}
          onSelectPlan={handlePlanChange}
          formattedDateLabel={formattedTodayDate}
        />

        {activePlan ? (
          <KpiScopeToggle
            scope={scope}
            onChange={handleScopeChange}
            disabled={loading}
          />
        ) : null}
      </header>

      {/* Top 4 Deterministic KPIs */}
      {activePlan || loading ? (
        <KpiHeaderGrid kpis={dashboard?.kpis ?? null} loading={loading} />
      ) : null}

      {/* No Active Plan Onboarding Empty State */}
      {!loading && !errorMessage && !activePlan ? (
        <section className="pareto-principal-card rounded-xl p-6 flex flex-col sm:flex-row sm:items-center justify-between gap-4">
          <div className="flex items-start gap-3">
            <div className="w-10 h-10 rounded-md bg-primary-container text-primary-on-container flex items-center justify-center shrink-0">
              <Layers className="w-5 h-5" aria-hidden="true" />
            </div>
            <div className="flex flex-col gap-1">
              <h2 className="text-base font-semibold text-on-surface">
                Comece estruturando seu Plano Pareto 80/20
              </h2>
              <p className="text-sm text-muted">
                Cadastre os tópicos decisivos no Bloco Principal e mantenha
                assuntos acessórios em Baixo Risco para ativar os KPIs e o
                cronograma cíclico.
              </p>
            </div>
          </div>
          <Link
            href="/plans"
            className="inline-flex items-center justify-center gap-2 px-4 py-2.5 rounded-full bg-primary text-primary-foreground text-sm font-medium hover:opacity-90 transition-opacity shrink-0"
          >
            <span>Criar Plano Pareto</span>
            <ArrowRight className="w-4 h-4" aria-hidden="true" />
          </Link>
        </section>
      ) : null}

      {/* Active Plan Exists: Schedule Filter + Overdue + Today Sessions or Day Off */}
      {activePlan ? (
        <>
          {/* Schedule Filter Chips (when multiple active schedules exist) */}
          {activeSchedules.length > 0 ? (
            <section
              aria-label="Filtro por cronograma ativo"
              className="flex flex-wrap items-center gap-2"
            >
              <span className="text-xs font-medium text-muted mr-1">
                Cronogramas:
              </span>
              <button
                type="button"
                aria-pressed={!selectedScheduleId}
                onClick={() => handleScheduleFilter(undefined)}
                className={`px-3 py-1 rounded-full text-xs font-medium tabular-nums transition-colors duration-100 ${
                  !selectedScheduleId
                    ? "bg-secondary text-secondary-foreground"
                    : "bg-surface border border-outline text-on-surface-subtle hover:bg-surface-subtle"
                }`}
              >
                Todos ({activeSchedules.length})
              </button>
              {activeSchedules.map((sch) => {
                const isSelected = selectedScheduleId === sch.id;
                return (
                  <button
                    key={sch.id}
                    type="button"
                    aria-pressed={isSelected}
                    onClick={() => handleScheduleFilter(sch.id)}
                    className={`inline-flex flex-wrap items-center gap-1.5 px-3 py-1 rounded-full text-xs font-medium transition-colors duration-100 ${
                      isSelected
                        ? "bg-primary text-primary-foreground"
                        : "bg-surface border border-outline text-on-surface-subtle hover:bg-surface-subtle"
                    }`}
                  >
                    <span>{sch.name}</span>
                    <span className="font-mono text-[10px] opacity-80 tabular-nums">
                      ({formatDatePtBr(sch.startDate)} –{" "}
                      {formatDatePtBr(sch.endDate)})
                    </span>
                  </button>
                );
              })}
            </section>
          ) : null}

          {/* Overdue Pending Sessions Banner (FR-019) */}
          <OverdueSessionsBanner
            sessions={overdueSessions}
            timezone={dashboard?.timezone}
            onCompleteSession={handleRequestCompleteSession}
            onMissSession={handleRequestMissSession}
          />

          {/* Main Daily Execution List */}
          <section
            aria-label="Sessões de estudo de hoje"
            className="flex flex-col gap-3.5"
          >
            <div className="flex items-center justify-between gap-2">
              <h2 className="text-base font-semibold text-on-canvas">
                Agenda de Hoje
                {todaySessions.length > 0 ? (
                  <span className="ml-2 text-xs font-mono font-medium text-muted tabular-nums">
                    ({todaySessions.length})
                  </span>
                ) : null}
              </h2>
              <Link
                href="/calendar"
                className="inline-flex items-center gap-1 text-xs font-medium text-primary hover:underline"
              >
                <Calendar className="w-3.5 h-3.5" aria-hidden="true" />
                <span>Ver calendário</span>
              </Link>
            </div>

            {loading && !dashboard ? (
              <div className="h-52 rounded-xl bg-surface border border-outline animate-pulse" />
            ) : activeSchedules.length === 0 ? (
              /* Plan exists, no active schedule yet */
              <div className="bg-surface border border-outline rounded-xl p-6 flex flex-col sm:flex-row sm:items-center justify-between gap-4">
                <div className="flex items-start gap-3">
                  <div className="w-10 h-10 rounded-md bg-primary-container text-primary-on-container flex items-center justify-center shrink-0">
                    <Calendar className="w-5 h-5" aria-hidden="true" />
                  </div>
                  <div className="flex flex-col gap-1">
                    <h3 className="text-sm sm:text-base font-semibold text-on-surface">
                      Nenhum cronograma cíclico ativo
                    </h3>
                    <p className="text-sm text-muted">
                      Configure seus dias disponíveis, horários padrão e ordem
                      do ciclo para receber as sessões guiadas aqui.
                    </p>
                  </div>
                </div>
                <Link
                  href="/calendar"
                  className="inline-flex items-center justify-center gap-2 px-4 py-2.5 rounded-full bg-primary text-primary-foreground text-sm font-medium hover:opacity-90 transition-opacity shrink-0"
                >
                  <span>Configurar Cronograma</span>
                  <ArrowRight className="w-4 h-4" aria-hidden="true" />
                </Link>
              </div>
            ) : todaySessions.length > 0 ? (
              /* Chronological List of Today's Events */
              <div className="flex flex-col gap-4">
                {todaySessions.map((session) => (
                  <SessionEventCard
                    key={session.id}
                    session={session}
                    timezone={dashboard?.timezone}
                    isHero={session.id === firstPendingTodayId}
                    onCompleteClick={handleRequestCompleteSession}
                    onMissClick={handleRequestMissSession}
                    onReopenClick={handleReopenSession}
                    onDeleteClick={handleDeleteSession}
                  />
                ))}
              </div>
            ) : (
              /* Explicit Day Off State with Next Upcoming Session & Punctual Study Shortcut */
              <div className="bg-surface border border-outline rounded-xl p-5 sm:p-6 flex flex-col gap-4 shadow-sm">
                <div className="flex items-start gap-3">
                  <div className="w-10 h-10 rounded-full bg-success-container text-success-on-container flex items-center justify-center shrink-0">
                    <CalendarCheck2 className="w-5 h-5" aria-hidden="true" />
                  </div>
                  <div className="flex flex-col gap-1">
                    <h3 className="text-base font-semibold text-on-surface">
                      Dia livre no cronograma
                    </h3>
                    <p className="text-sm text-muted">
                      Não há sessões programadas para hoje. Aproveite para
                      descansar ou fazer uma consulta pontual em tópicos de
                      Baixo Risco sem impactar o Bloco Principal.
                    </p>
                  </div>
                </div>

                {nextUpcoming ? (
                  <div className="rounded-lg bg-surface-subtle border border-outline p-4 flex flex-col gap-2">
                    <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
                      <span className="inline-flex items-center gap-1.5 font-semibold text-primary">
                        <Sparkles className="w-3.5 h-3.5" aria-hidden="true" />
                        <span>Próxima sessão prevista</span>
                      </span>
                      <span className="font-mono text-on-surface-subtle tabular-nums inline-flex items-center gap-1.5">
                        <Clock className="w-3.5 h-3.5" aria-hidden="true" />
                        <span>
                          {formatDatePtBr(
                            nextUpcoming.scheduledDate,
                            dashboard?.timezone
                          )}{" "}
                          ·{" "}
                          {
                            formatTimeRange(
                              nextUpcoming.plannedStartAt,
                              nextUpcoming.plannedEndAt,
                              dashboard?.timezone
                            ).label
                          }
                        </span>
                      </span>
                    </div>
                    <p className="text-sm font-semibold text-on-surface">
                      {nextUpcoming.subject}: {nextUpcoming.topicTitle}
                    </p>
                    <p className="text-xs text-muted">
                      {nextUpcoming.scheduleName} · Ação recomendada:{" "}
                      {nextUpcoming.recommendedAction}
                    </p>
                  </div>
                ) : null}

                <div className="flex flex-wrap items-center gap-2.5 pt-1">
                  <button
                    type="button"
                    disabled={loadingPunctualTopics}
                    onClick={() => void handleOpenPunctualShortcut()}
                    className="inline-flex items-center gap-2 px-4 py-2 rounded-full bg-primary text-primary-foreground text-xs sm:text-sm font-medium hover:opacity-90 transition-opacity disabled:opacity-50"
                  >
                    <BookOpen className="w-4 h-4" aria-hidden="true" />
                    <span>
                      {loadingPunctualTopics
                        ? "Carregando Baixo Risco..."
                        : "Consulta Pontual (Baixo Risco)"}
                    </span>
                  </button>
                  <Link
                    href="/calendar"
                    className="inline-flex items-center gap-2 px-4 py-2 rounded-full border border-outline bg-surface text-on-surface-subtle hover:bg-surface-subtle text-xs sm:text-sm font-medium transition-colors"
                  >
                    <Calendar className="w-4 h-4" aria-hidden="true" />
                    <span>Abrir Calendário</span>
                  </Link>
                </div>
              </div>
            )}
          </section>
        </>
      ) : null}

      <CheckInBottomSheet
        open={Boolean(sessionToComplete)}
        session={sessionToComplete}
        submitting={completingSession}
        serverError={checkInError}
        onClose={handleCloseCheckIn}
        onSubmit={handleConfirmCheckIn}
      />

      <MissedSessionModal
        open={Boolean(sessionToMiss)}
        session={sessionToMiss}
        timezone={dashboard?.timezone}
        submitting={missingSession}
        serverError={missError}
        onClose={handleCloseMissModal}
        onConfirm={handleConfirmMissSession}
      />

      <PunctualStudySheet
        open={punctualSheetOpen}
        topic={null}
        availableTopics={punctualLowRiskTopics}
        submitting={punctualSubmitting}
        serverError={punctualError}
        onClose={handleClosePunctualSheet}
        onSubmit={handleConfirmPunctualFromToday}
      />
    </div>
  );
}
