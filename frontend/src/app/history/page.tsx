"use client";

import { useCallback, useEffect, useMemo, useState } from "react";
import Link from "next/link";
import toast from "react-hot-toast";
import {
  ArrowRight,
  BookOpen,
  Calendar,
  CheckCircle2,
  ChevronLeft,
  ChevronRight,
  Clock,
  Filter,
  History as HistoryIcon,
  Layers,
  RefreshCw,
  RotateCcw,
  ShieldCheck,
  XCircle,
} from "lucide-react";
import { getPlanHistory } from "@/lib/api/history";
import { getPlanDetail, listPlans } from "@/lib/api/plans";
import { listSchedules } from "@/lib/api/schedules";
import type {
  CyclicScheduleResponse,
  ExecutionLogPageResponse,
  ExecutionLogResponse,
  ExecutionOutcome,
  RescheduleStrategy,
  StudyPlanSummaryResponse,
  StudyTopicResponse,
  TopicStatus,
} from "@/lib/api/types";
import {
  formatDatePtBr,
  formatIntegerPtBr,
  formatPercentPtBr,
  formatTimeRange,
  getLocalTimezone,
} from "@/lib/date/formatters";

const STRATEGY_LABELS: Record<RescheduleStrategy, string> = {
  PUSH_QUEUE: "Empurrar fila (+1 dia)",
  REABSORB_CIRCULAR: "Reabsorver no ciclo (Fila Circular)",
  KEEP_AS_IS: "Manter como está",
  MOVE_NEXT_DAY_CUSTOM_TIME: "Jogar para o próximo dia (horário personalizado)",
};

const TOPIC_STATUS_LABELS: Record<TopicStatus, string> = {
  NAO_INICIADO: "Não iniciado",
  EM_ANDAMENTO: "Em andamento",
  DOMINADO: "Dominado",
};

function formatTimestampPtBr(iso: string, timezone?: string): string {
  try {
    const date = new Date(iso);
    const tz = timezone || getLocalTimezone();
    return new Intl.DateTimeFormat("pt-BR", {
      day: "2-digit",
      month: "short",
      year: "numeric",
      hour: "2-digit",
      minute: "2-digit",
      hour12: false,
      timeZone: tz,
    }).format(date);
  } catch {
    return iso;
  }
}

export default function HistoryPage() {
  const [plans, setPlans] = useState<StudyPlanSummaryResponse[]>([]);
  const [selectedPlanId, setSelectedPlanId] = useState<string>("");
  const [topics, setTopics] = useState<StudyTopicResponse[]>([]);
  const [schedules, setSchedules] = useState<CyclicScheduleResponse[]>([]);

  // Filters & Pagination
  const [topicFilter, setTopicFilter] = useState<string>("");
  const [scheduleFilter, setScheduleFilter] = useState<string>("");
  const [outcomeFilter, setOutcomeFilter] = useState<ExecutionOutcome | "">("");
  const [page, setPage] = useState<number>(0);
  const [size, setSize] = useState<number>(30);

  // Data state
  const [historyPage, setHistoryPage] =
    useState<ExecutionLogPageResponse | null>(null);
  const [loadingPlans, setLoadingPlans] = useState<boolean>(true);
  const [loadingHistory, setLoadingHistory] = useState<boolean>(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);

  const localTimezone = useMemo(() => getLocalTimezone(), []);

  // Load plans initially
  const loadPlans = useCallback(async () => {
    setLoadingPlans(true);
    setErrorMessage(null);
    try {
      const result = await listPlans();
      setPlans(result);
      setSelectedPlanId((current) => {
        if (current && result.some((p) => p.id === current)) {
          return current;
        }
        const firstActive = result.find((p) => p.status === "ATIVO");
        return firstActive?.id ?? result[0]?.id ?? "";
      });
    } catch (err) {
      setErrorMessage(
        err instanceof Error
          ? err.message
          : "Não foi possível carregar os planos de estudos."
      );
    } finally {
      setLoadingPlans(false);
    }
  }, []);

  useEffect(() => {
    void loadPlans();
  }, [loadPlans]);

  // Load filter metadata (topics including archived + schedules) when plan changes
  useEffect(() => {
    if (!selectedPlanId) {
      setTopics([]);
      setSchedules([]);
      return;
    }

    let cancelled = false;
    async function loadFilterOptions() {
      try {
        const [planDetail, planSchedules] = await Promise.all([
          getPlanDetail(selectedPlanId, { includeArchivedTopics: true }),
          listSchedules({ planId: selectedPlanId }),
        ]);
        if (cancelled) return;
        setTopics([...planDetail.principalTopics, ...planDetail.lowRiskTopics]);
        setSchedules(planSchedules);
      } catch {
        if (!cancelled) {
          setTopics([]);
          setSchedules([]);
        }
      }
    }

    void loadFilterOptions();
    return () => {
      cancelled = true;
    };
  }, [selectedPlanId]);

  // Load paginated immutable execution logs
  const loadHistory = useCallback(async () => {
    if (!selectedPlanId) {
      setHistoryPage(null);
      return;
    }
    setLoadingHistory(true);
    setErrorMessage(null);
    try {
      const data = await getPlanHistory(selectedPlanId, {
        topicId: topicFilter || undefined,
        scheduleId: scheduleFilter || undefined,
        outcome: outcomeFilter || undefined,
        page,
        size,
      });
      setHistoryPage(data);
    } catch (err) {
      setErrorMessage(
        err instanceof Error
          ? err.message
          : "Não foi possível carregar o histórico de execuções."
      );
    } finally {
      setLoadingHistory(false);
    }
  }, [selectedPlanId, topicFilter, scheduleFilter, outcomeFilter, page, size]);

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
              void (selectedPlanId ? loadHistory() : loadPlans());
            }}
            className="shrink-0 rounded-lg border border-current/20 px-3 py-1.5 text-xs font-semibold hover:bg-black/5 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2"
          >
            Tentar novamente
          </button>
        </div>
      ),
      { duration: Infinity }
    );
  }, [errorMessage, loadHistory, loadPlans, selectedPlanId]);

  useEffect(() => {
    void loadHistory();
  }, [loadHistory]);

  function handlePlanChange(nextPlanId: string) {
    setSelectedPlanId(nextPlanId);
    setTopicFilter("");
    setScheduleFilter("");
    setOutcomeFilter("");
    setPage(0);
  }

  function handleResetFilters() {
    setTopicFilter("");
    setScheduleFilter("");
    setOutcomeFilter("");
    setPage(0);
  }

  const hasActiveFilters = Boolean(
    topicFilter || scheduleFilter || outcomeFilter
  );

  const items = historyPage?.items ?? [];
  const totalElements = historyPage?.totalElements ?? 0;
  const totalPages = historyPage?.totalPages ?? 0;

  return (
    <div className="flex flex-col gap-6">
      {/* Header */}
      <header className="flex flex-col sm:flex-row sm:items-end sm:justify-between gap-3">
        <div className="flex flex-col gap-1">
          <div className="inline-flex items-center gap-1.5 text-xs font-medium text-primary">
            <ShieldCheck className="w-3.5 h-3.5" aria-hidden="true" />
            <span>Registro Append-Only · Proteção Histórica</span>
          </div>
          <h1 className="text-2xl font-semibold tracking-tight text-on-canvas">
            Histórico Imutável
          </h1>
          <p className="text-sm text-muted">
            Linha do tempo cronológica de sessões concluídas, dias não
            concluídos e consultas pontuais com snapshots preservados.
          </p>
        </div>

        {selectedPlanId ? (
          <button
            type="button"
            onClick={() => void loadHistory()}
            disabled={loadingHistory}
            className="inline-flex items-center justify-center gap-1.5 px-3.5 py-2 rounded-full border border-outline bg-surface text-on-surface-subtle hover:text-on-surface hover:bg-surface-subtle text-xs font-medium transition-colors self-start sm:self-auto disabled:opacity-50"
          >
            <RefreshCw
              className={`w-3.5 h-3.5 ${loadingHistory ? "animate-spin" : ""}`}
              aria-hidden="true"
            />
            <span>Atualizar</span>
          </button>
        ) : null}
      </header>

      {/* Loading Plans / Empty Plans */}
      {loadingPlans ? (
        <div
          aria-busy="true"
          aria-label="Carregando planos de estudos"
          className="h-20 rounded-xl bg-surface border border-outline animate-pulse"
        />
      ) : plans.length === 0 ? (
        <section className="pareto-principal-card rounded-xl p-8 flex flex-col items-center text-center gap-3">
          <div className="w-12 h-12 rounded-full bg-primary-container text-primary-on-container flex items-center justify-center">
            <Layers className="w-6 h-6" aria-hidden="true" />
          </div>
          <h2 className="text-lg font-semibold text-on-surface">
            Nenhum plano cadastrado ainda
          </h2>
          <p className="text-sm text-muted max-w-md">
            Crie seu plano Pareto 80/20 e comece a registrar sessões ou
            consultas pontuais para construir seu histórico imutável.
          </p>
          <Link
            href="/plans"
            className="mt-1 inline-flex items-center gap-2 px-5 py-2.5 rounded-full bg-primary text-primary-foreground text-sm font-medium hover:opacity-90 transition-opacity"
          >
            <span>Ir para Planos</span>
            <ArrowRight className="w-4 h-4" aria-hidden="true" />
          </Link>
        </section>
      ) : (
        <>
          {/* Filter Bar */}
          <section
            aria-label="Filtros do histórico"
            className="bg-surface border border-outline rounded-xl p-4 flex flex-col gap-4"
          >
            <div className="flex flex-col md:flex-row md:items-center justify-between gap-3">
              <div className="flex flex-col sm:flex-row sm:items-center gap-2.5 flex-1 min-w-0">
                <label
                  htmlFor="history-plan-select"
                  className="text-xs font-semibold uppercase tracking-wider text-muted shrink-0"
                >
                  Plano
                </label>
                <select
                  id="history-plan-select"
                  value={selectedPlanId}
                  onChange={(e) => handlePlanChange(e.target.value)}
                  className="w-full sm:max-w-md px-3 py-2 rounded-lg border border-outline bg-canvas text-sm font-medium text-on-surface focus:outline-none focus:border-primary"
                >
                  {plans.map((plan) => (
                    <option key={plan.id} value={plan.id}>
                      {plan.title} — {plan.targetExam}
                      {plan.status === "ARQUIVADO" ? " (Arquivado)" : ""}
                    </option>
                  ))}
                </select>
              </div>

              <div className="flex items-center gap-2 text-xs text-muted tabular-nums">
                <Filter className="w-3.5 h-3.5" aria-hidden="true" />
                <span>
                  {formatIntegerPtBr(totalElements)}{" "}
                  {totalElements === 1 ? "registro" : "registros"}
                </span>
              </div>
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-3 pt-3 border-t border-outline">
              {/* Topic Filter */}
              <label className="flex flex-col gap-1 text-xs font-medium text-on-surface-subtle">
                <span>Tópico</span>
                <select
                  aria-label="Filtrar por tópico"
                  value={topicFilter}
                  onChange={(e) => {
                    setTopicFilter(e.target.value);
                    setPage(0);
                  }}
                  className="rounded-lg border border-outline bg-canvas px-3 py-2 text-xs sm:text-sm text-on-surface focus:border-primary focus:outline-none"
                >
                  <option value="">Todos os tópicos</option>
                  {topics.map((topic) => (
                    <option key={topic.id} value={topic.id}>
                      [{topic.block === "PRINCIPAL" ? "80/20" : "Baixo Risco"}]{" "}
                      {topic.subject} — {topic.title}
                      {topic.archived ? " (Arquivado)" : ""}
                    </option>
                  ))}
                </select>
              </label>

              {/* Schedule Filter */}
              <label className="flex flex-col gap-1 text-xs font-medium text-on-surface-subtle">
                <span>Cronograma</span>
                <select
                  aria-label="Filtrar por cronograma"
                  value={scheduleFilter}
                  onChange={(e) => {
                    setScheduleFilter(e.target.value);
                    setPage(0);
                  }}
                  className="rounded-lg border border-outline bg-canvas px-3 py-2 text-xs sm:text-sm text-on-surface focus:border-primary focus:outline-none"
                >
                  <option value="">Todos os cronogramas e pontuais</option>
                  {schedules.map((sch) => (
                    <option key={sch.id} value={sch.id}>
                      {sch.name}
                      {sch.status !== "ATIVO"
                        ? ` (${sch.status === "PAUSADO" ? "Pausado" : "Arquivado"})`
                        : ""}
                    </option>
                  ))}
                </select>
              </label>

              {/* Outcome Filter Pills */}
              <div className="flex flex-col gap-1">
                <span className="text-xs font-medium text-on-surface-subtle">
                  Desfecho
                </span>
                <div
                  role="group"
                  aria-label="Filtrar por desfecho"
                  className="grid grid-cols-3 rounded-lg border border-outline bg-canvas p-0.5 text-xs"
                >
                  <button
                    type="button"
                    aria-pressed={outcomeFilter === ""}
                    onClick={() => {
                      setOutcomeFilter("");
                      setPage(0);
                    }}
                    className={`py-1.5 rounded-md font-medium transition-colors ${
                      outcomeFilter === ""
                        ? "bg-surface text-on-surface shadow-sm"
                        : "text-muted hover:text-on-surface"
                    }`}
                  >
                    Todos
                  </button>
                  <button
                    type="button"
                    aria-pressed={outcomeFilter === "CONCLUIDO"}
                    onClick={() => {
                      setOutcomeFilter("CONCLUIDO");
                      setPage(0);
                    }}
                    className={`py-1.5 rounded-md font-medium transition-colors ${
                      outcomeFilter === "CONCLUIDO"
                        ? "bg-success-container text-success-on-container"
                        : "text-muted hover:text-on-surface"
                    }`}
                  >
                    Concluído
                  </button>
                  <button
                    type="button"
                    aria-pressed={outcomeFilter === "NAO_CONCLUIDO"}
                    onClick={() => {
                      setOutcomeFilter("NAO_CONCLUIDO");
                      setPage(0);
                    }}
                    className={`py-1.5 rounded-md font-medium transition-colors ${
                      outcomeFilter === "NAO_CONCLUIDO"
                        ? "bg-warning-container text-warning-on-container"
                        : "text-muted hover:text-on-surface"
                    }`}
                  >
                    Não concl.
                  </button>
                </div>
              </div>
            </div>

            {hasActiveFilters ? (
              <div className="flex items-center justify-end">
                <button
                  type="button"
                  onClick={handleResetFilters}
                  className="inline-flex items-center gap-1.5 text-xs font-medium text-primary hover:underline"
                >
                  <RotateCcw className="w-3.5 h-3.5" aria-hidden="true" />
                  <span>Limpar filtros</span>
                </button>
              </div>
            ) : null}
          </section>

          {/* Timeline List */}
          <section aria-label="Linha do tempo de registros históricos">
            {loadingHistory && !historyPage ? (
              <div
                aria-busy="true"
                aria-label="Carregando histórico de execuções"
                className="flex flex-col gap-3"
              >
                {[0, 1, 2].map((i) => (
                  <div
                    key={i}
                    className="h-28 rounded-xl bg-surface border border-outline animate-pulse"
                  />
                ))}
              </div>
            ) : items.length === 0 ? (
              <div className="bg-surface border border-outline rounded-xl p-8 flex flex-col items-center text-center gap-3">
                <div className="w-11 h-11 rounded-full bg-surface-subtle text-muted flex items-center justify-center">
                  <HistoryIcon className="w-5 h-5" aria-hidden="true" />
                </div>
                <h2 className="text-base font-semibold text-on-surface">
                  {hasActiveFilters
                    ? "Nenhum registro encontrado para os filtros aplicados"
                    : "Nenhum registro histórico neste plano"}
                </h2>
                <p className="text-sm text-muted max-w-md">
                  {hasActiveFilters
                    ? "Ajuste ou limpe os filtros de tópico, cronograma e desfecho para visualizar os demais registros."
                    : "Conclua uma sessão na Tela do Dia, trate uma pendência ou registre uma consulta pontual em Baixo Risco."}
                </p>
                {hasActiveFilters ? (
                  <button
                    type="button"
                    onClick={handleResetFilters}
                    className="mt-1 inline-flex items-center gap-1.5 px-4 py-2 rounded-full border border-outline bg-surface text-on-surface text-xs font-medium hover:bg-surface-subtle"
                  >
                    <RotateCcw className="w-3.5 h-3.5" aria-hidden="true" />
                    <span>Limpar filtros</span>
                  </button>
                ) : (
                  <div className="flex flex-wrap items-center justify-center gap-2 mt-1">
                    <Link
                      href="/"
                      className="inline-flex items-center gap-1.5 px-4 py-2 rounded-full bg-primary text-primary-foreground text-xs font-medium hover:opacity-90"
                    >
                      <span>Ir para Tela do Dia</span>
                    </Link>
                    <Link
                      href="/plans#baixo-risco"
                      className="inline-flex items-center gap-1.5 px-4 py-2 rounded-full border border-outline bg-surface text-on-surface-subtle hover:bg-surface-subtle text-xs font-medium"
                    >
                      <BookOpen className="w-3.5 h-3.5" aria-hidden="true" />
                      <span>Consulta Pontual</span>
                    </Link>
                  </div>
                )}
              </div>
            ) : (
              <ol className="flex flex-col gap-3">
                {items.map((log) => (
                  <HistoryLogCard
                    key={log.id}
                    log={log}
                    timezone={localTimezone}
                  />
                ))}
              </ol>
            )}
          </section>

          {/* Pagination Footer */}
          {totalElements > 0 ? (
            <nav
              aria-label="Paginação do histórico"
              className="bg-surface border border-outline rounded-xl px-4 py-3 flex flex-col sm:flex-row sm:items-center justify-between gap-3"
            >
              <div className="flex items-center gap-3 text-xs text-muted tabular-nums">
                <span>
                  Página <strong className="text-on-surface">{page + 1}</strong>{" "}
                  de{" "}
                  <strong className="text-on-surface">
                    {Math.max(1, totalPages)}
                  </strong>{" "}
                  · {formatIntegerPtBr(totalElements)}{" "}
                  {totalElements === 1 ? "registro" : "registros"}
                </span>

                <label className="inline-flex items-center gap-1.5">
                  <span className="sr-only">Itens por página</span>
                  <select
                    aria-label="Registros por página"
                    value={size}
                    onChange={(e) => {
                      setSize(Number(e.target.value));
                      setPage(0);
                    }}
                    className="rounded border border-outline bg-canvas px-2 py-1 text-xs text-on-surface tabular-nums focus:border-primary focus:outline-none"
                  >
                    <option value={15}>15 / pág</option>
                    <option value={30}>30 / pág</option>
                    <option value={50}>50 / pág</option>
                  </select>
                </label>
              </div>

              <div className="flex items-center gap-2 self-end sm:self-auto">
                <button
                  type="button"
                  disabled={page <= 0 || loadingHistory}
                  onClick={() => setPage((p) => Math.max(0, p - 1))}
                  className="inline-flex items-center gap-1 px-3 py-1.5 rounded-lg border border-outline bg-surface text-xs font-medium text-on-surface hover:bg-surface-subtle disabled:opacity-40 disabled:pointer-events-none"
                >
                  <ChevronLeft className="w-3.5 h-3.5" aria-hidden="true" />
                  <span>Anterior</span>
                </button>
                <button
                  type="button"
                  disabled={page + 1 >= totalPages || loadingHistory}
                  onClick={() => setPage((p) => p + 1)}
                  className="inline-flex items-center gap-1 px-3 py-1.5 rounded-lg border border-outline bg-surface text-xs font-medium text-on-surface hover:bg-surface-subtle disabled:opacity-40 disabled:pointer-events-none"
                >
                  <span>Próxima</span>
                  <ChevronRight className="w-3.5 h-3.5" aria-hidden="true" />
                </button>
              </div>
            </nav>
          ) : null}
        </>
      )}
    </div>
  );
}

function HistoryLogCard({
  log,
  timezone,
}: {
  log: ExecutionLogResponse;
  timezone: string;
}) {
  const isCompleted = log.outcome === "CONCLUIDO";
  const isPunctual = log.executionSource === "PUNCTUAL_STUDY";
  const isPrincipal = log.topicBlock === "PRINCIPAL";

  const periodStart = isCompleted ? log.actualStartAt : log.plannedStartAt;
  const periodEnd = isCompleted ? log.actualEndAt : log.plannedEndAt;
  const periodInfo =
    periodStart && periodEnd
      ? formatTimeRange(periodStart, periodEnd, timezone)
      : null;
  const periodDateLabel = periodStart
    ? formatDatePtBr(periodStart, timezone)
    : null;

  const accuracyPercent =
    isCompleted && log.questionsDone > 0
      ? (log.questionsCorrect / log.questionsDone) * 100
      : null;

  return (
    <li
      className={`rounded-xl border p-4 flex flex-col gap-3 transition-colors ${
        isPrincipal
          ? "bg-surface border-outline"
          : "pareto-low-risk-card border-outline"
      }`}
    >
      {/* Top Row: Badges + Recorded Timestamp */}
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex flex-wrap items-center gap-1.5">
          {/* Outcome Badge */}
          <span
            className={`inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full text-xs font-semibold ${
              isCompleted
                ? "bg-success-container text-success-on-container"
                : "bg-warning-container text-warning-on-container"
            }`}
          >
            {isCompleted ? (
              <CheckCircle2 className="w-3.5 h-3.5" aria-hidden="true" />
            ) : (
              <XCircle className="w-3.5 h-3.5" aria-hidden="true" />
            )}
            <span>{isCompleted ? "Concluído" : "Não concluído"}</span>
          </span>

          {/* Execution Source Badge (Schedule Name vs. Consulta Pontual) */}
          {isPunctual ? (
            <span className="inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full bg-surface-subtle border border-outline text-on-surface-subtle text-xs font-medium">
              <BookOpen className="w-3 h-3" aria-hidden="true" />
              <span>Consulta Pontual</span>
            </span>
          ) : (
            <span className="inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full bg-surface-subtle text-on-surface-subtle text-xs font-medium">
              <Calendar className="w-3 h-3" aria-hidden="true" />
              <span>{log.scheduleName ?? "Cronograma cíclico"}</span>
            </span>
          )}

          {/* Pareto Block Snapshot Badge */}
          <span
            className={`px-2 py-0.5 rounded-full text-[11px] font-semibold ${
              isPrincipal
                ? "bg-primary-container text-primary-on-container"
                : "bg-surface-subtle text-muted"
            }`}
          >
            {isPrincipal ? "Bloco Principal 80/20" : "Baixo Risco"}
          </span>
        </div>

        {/* Recorded Timestamp */}
        <time
          dateTime={log.recordedAt}
          className="text-xs text-muted tabular-nums"
          title="Registrado em"
        >
          Registrado em {formatTimestampPtBr(log.recordedAt, timezone)}
        </time>
      </div>

      {/* Main Content: Topic Snapshot + Period & Metrics */}
      <div className="flex flex-col sm:flex-row sm:items-end justify-between gap-3">
        <div className="flex flex-col gap-1 min-w-0">
          <span className="text-xs font-medium text-muted">
            {log.topicSubject}
          </span>
          <h3 className="text-sm sm:text-base font-semibold text-on-surface leading-snug">
            {log.topicTitle}
          </h3>

          <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-xs text-on-surface-subtle mt-0.5">
            {periodInfo && periodDateLabel ? (
              <span className="inline-flex items-center gap-1 font-mono tabular-nums">
                <Clock className="w-3.5 h-3.5 text-muted" aria-hidden="true" />
                <span>
                  {isCompleted ? "Estudo:" : "Previsto:"} {periodDateLabel} ·{" "}
                  {periodInfo.label}
                </span>
              </span>
            ) : null}

            <span className="text-muted">
              Status resultante:{" "}
              <strong className="font-medium text-on-surface-subtle">
                {TOPIC_STATUS_LABELS[log.resultingTopicStatus]}
              </strong>
            </span>
          </div>
        </div>

        {/* Right Side Metrics / Strategy */}
        <div className="flex flex-col sm:items-end gap-1 shrink-0">
          {isCompleted ? (
            log.questionsDone > 0 ? (
              <div className="flex items-center gap-2 text-xs sm:text-sm tabular-nums">
                <span className="font-semibold text-on-surface">
                  {formatIntegerPtBr(log.questionsCorrect)} /{" "}
                  {formatIntegerPtBr(log.questionsDone)} acertos
                </span>
                {accuracyPercent !== null ? (
                  <span className="px-2 py-0.5 rounded-full bg-success-container text-success-on-container text-xs font-bold tabular-nums">
                    {formatPercentPtBr(accuracyPercent)}
                  </span>
                ) : null}
              </div>
            ) : (
              <span className="px-2.5 py-1 rounded-full bg-surface-subtle text-on-surface-subtle text-xs font-medium tabular-nums">
                Teoria / Revisão (0 questões)
              </span>
            )
          ) : log.rescheduleStrategy ? (
            <span className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-lg bg-warning-container/70 border border-warning/30 text-warning-on-container text-xs font-medium">
              <span>Estratégia: {STRATEGY_LABELS[log.rescheduleStrategy]}</span>
            </span>
          ) : null}
        </div>
      </div>
    </li>
  );
}
