"use client";

import { useCallback, useEffect, useState } from "react";
import toast from "react-hot-toast";
import {
  AlertTriangle,
  Archive,
  ArchiveRestore,
  Layers,
  Pencil,
  Plus,
  Trash2,
} from "lucide-react";
import { ApiError } from "@/lib/api/client";
import { recordPunctualCheckIn } from "@/lib/api/history";
import {
  archiveTopic,
  createPlan,
  createTopic,
  deletePlan,
  deleteTopic,
  getPlanDetail,
  listPlans,
  reorderTopics,
  updatePlan,
  updatePlanStatus,
  updateTopic,
} from "@/lib/api/plans";
import type {
  KpiScope,
  ParetoBlock,
  PunctualCheckInRequest,
  StudyPlanDetailResponse,
  StudyPlanSummaryResponse,
  StudyTopicResponse,
} from "@/lib/api/types";
import { formatIntegerPtBr, formatPercentPtBr } from "@/lib/date/formatters";
import { PrincipalBlockSection } from "@/components/plans/PrincipalBlockSection";
import { LowRiskBlockSection } from "@/components/plans/LowRiskBlockSection";
import { PlanFormDialog } from "@/components/plans/PlanFormDialog";
import { PunctualStudySheet } from "@/components/plans/PunctualStudySheet";
import {
  TopicFormDialog,
  type TopicDialogSubmitPayload,
} from "@/components/plans/TopicFormDialog";
import type { PlanFormValues } from "@/lib/validation/planSchemas";

interface HistoricalConflictState {
  entityType: "plan" | "topic";
  entityId: string;
  entityLabel: string;
  message: string;
}

export default function PlansPage() {
  const [plans, setPlans] = useState<StudyPlanSummaryResponse[]>([]);
  const [selectedPlanId, setSelectedPlanId] = useState<string | null>(null);
  const [planDetail, setPlanDetail] = useState<StudyPlanDetailResponse | null>(
    null
  );
  const [kpiScope, setKpiScope] = useState<KpiScope>("PRINCIPAL");
  const [includeArchivedTopics, setIncludeArchivedTopics] = useState(false);

  const [loadingPlans, setLoadingPlans] = useState(true);
  const [loadingDetail, setLoadingDetail] = useState(false);
  const [busyTopicId, setBusyTopicId] = useState<string | null>(null);
  const [globalError, setGlobalError] = useState<string | null>(null);
  const [conflictAlert, setConflictAlert] =
    useState<HistoricalConflictState | null>(null);

  // Plan modal state
  const [planDialogOpen, setPlanDialogOpen] = useState(false);
  const [planDialogMode, setPlanDialogMode] = useState<"create" | "edit">(
    "create"
  );
  const [planSubmitting, setPlanSubmitting] = useState(false);
  const [planDialogError, setPlanDialogError] = useState<string | null>(null);

  // Topic modal state
  const [topicDialogOpen, setTopicDialogOpen] = useState(false);
  const [topicDialogMode, setTopicDialogMode] = useState<"create" | "edit">(
    "create"
  );
  const [topicDefaultBlock, setTopicDefaultBlock] =
    useState<ParetoBlock>("PRINCIPAL");
  const [editingTopic, setEditingTopic] = useState<StudyTopicResponse | null>(
    null
  );
  const [topicSubmitting, setTopicSubmitting] = useState(false);
  const [topicDialogError, setTopicDialogError] = useState<string | null>(null);

  // Punctual study sheet state (Low Risk)
  const [punctualTopic, setPunctualTopic] = useState<StudyTopicResponse | null>(
    null
  );
  const [punctualSubmitting, setPunctualSubmitting] = useState(false);
  const [punctualError, setPunctualError] = useState<string | null>(null);
  const [punctualFeedback, setPunctualFeedback] = useState<string | null>(null);

  useEffect(() => {
    if (globalError) toast.error(globalError);
  }, [globalError]);

  useEffect(() => {
    if (punctualFeedback) toast.success(punctualFeedback);
  }, [punctualFeedback]);

  const fetchPlans = useCallback(async (preferredPlanId?: string | null) => {
    setLoadingPlans(true);
    setGlobalError(null);
    try {
      const result = await listPlans();
      setPlans(result);
      setSelectedPlanId((current) => {
        const candidate =
          preferredPlanId !== undefined ? preferredPlanId : current;
        if (candidate && result.some((p) => p.id === candidate)) {
          return candidate;
        }
        const firstActive = result.find((p) => p.status === "ATIVO");
        return firstActive?.id ?? result[0]?.id ?? null;
      });
    } catch (err) {
      setGlobalError(
        err instanceof Error
          ? err.message
          : "Não foi possível carregar os planos."
      );
    } finally {
      setLoadingPlans(false);
    }
  }, []);

  const fetchPlanDetail = useCallback(
    async (planId: string, scope: KpiScope, showArchived: boolean) => {
      setLoadingDetail(true);
      setGlobalError(null);
      try {
        const detail = await getPlanDetail(planId, {
          scope,
          includeArchivedTopics: showArchived,
        });
        setPlanDetail(detail);
      } catch (err) {
        setGlobalError(
          err instanceof Error
            ? err.message
            : "Não foi possível carregar os detalhes do plano."
        );
      } finally {
        setLoadingDetail(false);
      }
    },
    []
  );

  useEffect(() => {
    void fetchPlans();
  }, [fetchPlans]);

  useEffect(() => {
    if (!selectedPlanId) {
      setPlanDetail(null);
      return;
    }
    void fetchPlanDetail(selectedPlanId, kpiScope, includeArchivedTopics);
  }, [selectedPlanId, kpiScope, includeArchivedTopics, fetchPlanDetail]);

  function openCreatePlanDialog() {
    setPlanDialogMode("create");
    setPlanDialogError(null);
    setPlanDialogOpen(true);
  }

  function openEditPlanDialog() {
    if (!planDetail) return;
    setPlanDialogMode("edit");
    setPlanDialogError(null);
    setPlanDialogOpen(true);
  }

  async function handlePlanSubmit(values: PlanFormValues) {
    setPlanSubmitting(true);
    setPlanDialogError(null);
    try {
      if (planDialogMode === "create") {
        const created = await createPlan({
          title: values.title,
          targetExam: values.targetExam,
        });
        setPlanDialogOpen(false);
        await fetchPlans(created.id);
        setPlanDetail(created);
      } else if (planDetail) {
        await updatePlan(planDetail.id, {
          title: values.title,
          targetExam: values.targetExam,
        });
        setPlanDialogOpen(false);
        await fetchPlans(planDetail.id);
        await fetchPlanDetail(planDetail.id, kpiScope, includeArchivedTopics);
      }
    } catch (err) {
      setPlanDialogError(
        err instanceof Error ? err.message : "Erro ao salvar plano."
      );
    } finally {
      setPlanSubmitting(false);
    }
  }

  async function handleTogglePlanArchive() {
    if (!planDetail) return;
    setGlobalError(null);
    setConflictAlert(null);
    try {
      const nextStatus = planDetail.status === "ATIVO" ? "ARQUIVADO" : "ATIVO";
      await updatePlanStatus(planDetail.id, { status: nextStatus });
      await fetchPlans(planDetail.id);
      await fetchPlanDetail(planDetail.id, kpiScope, includeArchivedTopics);
    } catch (err) {
      setGlobalError(
        err instanceof Error ? err.message : "Erro ao alterar status do plano."
      );
    }
  }

  async function handleDeletePlan() {
    if (!planDetail) return;
    setGlobalError(null);
    setConflictAlert(null);
    try {
      await deletePlan(planDetail.id);
      setPlanDetail(null);
      await fetchPlans(null);
    } catch (err) {
      if (err instanceof ApiError && err.isHistoricalProtection) {
        setConflictAlert({
          entityType: "plan",
          entityId: planDetail.id,
          entityLabel: planDetail.title,
          message: err.message,
        });
      } else {
        setGlobalError(
          err instanceof Error ? err.message : "Erro ao excluir plano."
        );
      }
    }
  }

  function openCreateTopicDialog(defaultBlock: ParetoBlock) {
    setTopicDialogMode("create");
    setTopicDefaultBlock(defaultBlock);
    setEditingTopic(null);
    setTopicDialogError(null);
    setTopicDialogOpen(true);
  }

  function openEditTopicDialog(topic: StudyTopicResponse) {
    setTopicDialogMode("edit");
    setTopicDefaultBlock(topic.block);
    setEditingTopic(topic);
    setTopicDialogError(null);
    setTopicDialogOpen(true);
  }

  async function handleTopicSubmit(payload: TopicDialogSubmitPayload) {
    if (!planDetail) return;
    setTopicSubmitting(true);
    setTopicDialogError(null);
    try {
      if (topicDialogMode === "create") {
        await createTopic(planDetail.id, {
          block: payload.block,
          subject: payload.subject,
          title: payload.title,
          priority: payload.priority,
          recommendedAction: payload.recommendedAction,
          questionGoal: payload.questionGoal,
        });
      } else if (editingTopic) {
        await updateTopic(editingTopic.id, {
          block: payload.block,
          subject: payload.subject,
          title: payload.title,
          priority: payload.priority,
          displayOrder: payload.displayOrder ?? editingTopic.displayOrder,
          recommendedAction: payload.recommendedAction,
          questionGoal: payload.questionGoal,
          status: payload.status ?? editingTopic.status,
        });
      }
      setTopicDialogOpen(false);
      await fetchPlans(planDetail.id);
      await fetchPlanDetail(planDetail.id, kpiScope, includeArchivedTopics);
    } catch (err) {
      setTopicDialogError(
        err instanceof Error ? err.message : "Erro ao salvar tópico."
      );
    } finally {
      setTopicSubmitting(false);
    }
  }

  async function handleMoveOrder(
    block: ParetoBlock,
    topicId: string,
    direction: "up" | "down"
  ) {
    if (!planDetail) return;
    const list =
      block === "PRINCIPAL"
        ? planDetail.principalTopics
        : planDetail.lowRiskTopics;
    const currentIndex = list.findIndex((t) => t.id === topicId);
    if (currentIndex < 0) return;

    const targetIndex =
      direction === "up" ? currentIndex - 1 : currentIndex + 1;
    if (targetIndex < 0 || targetIndex >= list.length) return;

    const reordered = [...list];
    const [moved] = reordered.splice(currentIndex, 1);
    reordered.splice(targetIndex, 0, moved);

    setBusyTopicId(topicId);
    setGlobalError(null);
    try {
      await reorderTopics(planDetail.id, {
        block,
        orderedTopicIds: reordered.map((t) => t.id),
      });
      await fetchPlanDetail(planDetail.id, kpiScope, includeArchivedTopics);
    } catch (err) {
      setGlobalError(
        err instanceof Error ? err.message : "Erro ao reordenar tópicos."
      );
    } finally {
      setBusyTopicId(null);
    }
  }

  async function handleSwitchBlock(topic: StudyTopicResponse) {
    if (!planDetail) return;
    const targetBlock: ParetoBlock =
      topic.block === "PRINCIPAL" ? "BAIXO_RISCO" : "PRINCIPAL";
    const targetList =
      targetBlock === "PRINCIPAL"
        ? planDetail.principalTopics
        : planDetail.lowRiskTopics;

    setBusyTopicId(topic.id);
    setGlobalError(null);
    try {
      await updateTopic(topic.id, {
        block: targetBlock,
        subject: topic.subject,
        title: topic.title,
        priority: topic.priority,
        displayOrder: targetList.length,
        recommendedAction: topic.recommendedAction,
        questionGoal: topic.questionGoal,
        status: topic.status,
      });
      await fetchPlans(planDetail.id);
      await fetchPlanDetail(planDetail.id, kpiScope, includeArchivedTopics);
    } catch (err) {
      setGlobalError(
        err instanceof Error ? err.message : "Erro ao mover tópico de bloco."
      );
    } finally {
      setBusyTopicId(null);
    }
  }

  async function handleToggleTopicArchive(topic: StudyTopicResponse) {
    if (!planDetail) return;
    setBusyTopicId(topic.id);
    setGlobalError(null);
    setConflictAlert(null);
    try {
      await archiveTopic(topic.id, { archived: !topic.archived });
      await fetchPlans(planDetail.id);
      await fetchPlanDetail(planDetail.id, kpiScope, includeArchivedTopics);
    } catch (err) {
      setGlobalError(
        err instanceof Error ? err.message : "Erro ao arquivar tópico."
      );
    } finally {
      setBusyTopicId(null);
    }
  }

  async function handleDeleteTopic(topic: StudyTopicResponse) {
    if (!planDetail) return;
    setBusyTopicId(topic.id);
    setGlobalError(null);
    setConflictAlert(null);
    try {
      await deleteTopic(topic.id);
      await fetchPlans(planDetail.id);
      await fetchPlanDetail(planDetail.id, kpiScope, includeArchivedTopics);
    } catch (err) {
      if (err instanceof ApiError && err.isHistoricalProtection) {
        setConflictAlert({
          entityType: "topic",
          entityId: topic.id,
          entityLabel: topic.title,
          message: err.message,
        });
      } else {
        setGlobalError(
          err instanceof Error ? err.message : "Erro ao excluir tópico."
        );
      }
    } finally {
      setBusyTopicId(null);
    }
  }

  async function handleArchiveFromConflict() {
    if (!conflictAlert || !planDetail) return;
    try {
      if (conflictAlert.entityType === "plan") {
        await updatePlanStatus(conflictAlert.entityId, { status: "ARQUIVADO" });
      } else {
        await archiveTopic(conflictAlert.entityId, { archived: true });
      }
      setConflictAlert(null);
      await fetchPlans(planDetail.id);
      await fetchPlanDetail(planDetail.id, kpiScope, includeArchivedTopics);
    } catch (err) {
      setGlobalError(
        err instanceof Error ? err.message : "Erro ao arquivar item."
      );
    }
  }

  function handleOpenPunctualStudy(topic: StudyTopicResponse) {
    setPunctualError(null);
    setPunctualFeedback(null);
    setPunctualTopic(topic);
  }

  function handleClosePunctualStudy() {
    if (punctualSubmitting) return;
    setPunctualTopic(null);
    setPunctualError(null);
  }

  async function handleConfirmPunctualStudy(
    topicId: string,
    payload: PunctualCheckInRequest
  ) {
    if (!planDetail) return;
    setPunctualSubmitting(true);
    setPunctualError(null);
    try {
      await recordPunctualCheckIn(topicId, payload);
      setPunctualTopic(null);
      setPunctualFeedback(
        kpiScope === "CONSOLIDADO"
          ? "Consulta pontual salva no histórico imutável e KPIs consolidados atualizados."
          : "Consulta pontual salva no histórico imutável. Os KPIs do Bloco Principal (80/20) permanecem isolados; ative 'Consolidado' para incluí-la."
      );
      await fetchPlanDetail(planDetail.id, kpiScope, includeArchivedTopics);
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

  return (
    <div className="flex flex-col gap-6">
      {/* Header + Actions */}
      <header className="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-4">
        <div className="flex flex-col gap-1">
          <h1 className="text-2xl font-semibold tracking-tight text-on-canvas">
            Plano &amp; Pareto 80/20
          </h1>
          <p className="text-sm text-muted">
            Estruture os 20% do edital de maior impacto no Bloco Principal e
            mantenha assuntos acessórios isolados em Baixo Risco.
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <button
            type="button"
            onClick={openCreatePlanDialog}
            className="inline-flex items-center gap-1.5 px-4 py-2 rounded-full border border-outline bg-surface text-on-surface hover:bg-surface-subtle text-sm font-medium transition-colors"
          >
            <Plus className="w-4 h-4" aria-hidden="true" />
            <span>Novo Plano</span>
          </button>
          {planDetail && (
            <button
              type="button"
              onClick={() => openCreateTopicDialog("PRINCIPAL")}
              className="inline-flex items-center gap-1.5 px-4 py-2 rounded-full bg-primary text-primary-foreground hover:opacity-90 text-sm font-medium transition-opacity"
            >
              <Plus className="w-4 h-4" aria-hidden="true" />
              <span>Novo Tópico</span>
            </button>
          )}
        </div>
      </header>

      {/* Historical Protection 409 Conflict Banner */}
      {conflictAlert && (
        <div
          role="alert"
          className="p-4 rounded-lg border border-warning bg-warning-container text-warning-on-container flex flex-col sm:flex-row sm:items-center justify-between gap-3"
        >
          <div className="flex items-start gap-3">
            <AlertTriangle
              className="w-5 h-5 shrink-0 mt-0.5"
              aria-hidden="true"
            />
            <div className="flex flex-col gap-0.5">
              <span className="text-sm font-semibold">
                Proteção de histórico imutável ({conflictAlert.entityLabel})
              </span>
              <p className="text-xs leading-relaxed opacity-90">
                {conflictAlert.message}
              </p>
            </div>
          </div>
          <div className="flex items-center gap-2 shrink-0">
            <button
              type="button"
              onClick={() => setConflictAlert(null)}
              className="px-3 py-1.5 rounded-full text-xs font-medium hover:underline"
            >
              Dispensar
            </button>
            <button
              type="button"
              onClick={handleArchiveFromConflict}
              className="inline-flex items-center gap-1.5 px-3.5 py-1.5 rounded-full bg-surface text-on-surface border border-outline text-xs font-semibold hover:bg-surface-subtle"
            >
              <Archive className="w-3.5 h-3.5" aria-hidden="true" />
              <span>Arquivar preservando histórico</span>
            </button>
          </div>
        </div>
      )}

      {/* Plan Selector Strip */}
      {loadingPlans ? (
        <div
          aria-busy="true"
          aria-label="Carregando planos de estudos"
          className="h-20 rounded-xl bg-surface border border-outline animate-pulse"
        />
      ) : plans.length === 0 ? (
        <div className="pareto-principal-card rounded-xl p-8 flex flex-col items-center text-center gap-3">
          <div className="w-12 h-12 rounded-full bg-primary-container text-primary-on-container flex items-center justify-center">
            <Layers className="w-6 h-6" aria-hidden="true" />
          </div>
          <h2 className="text-lg font-semibold text-on-surface">
            Nenhum plano de estudos cadastrado
          </h2>
          <p className="text-sm text-muted max-w-md">
            Crie seu primeiro plano definindo o concurso/banca alvo e separe os
            tópicos entre Bloco Principal (80/20) e Baixo Risco.
          </p>
          <button
            type="button"
            onClick={openCreatePlanDialog}
            className="mt-1 inline-flex items-center gap-1.5 px-5 py-2.5 rounded-full bg-primary text-primary-foreground text-sm font-medium hover:opacity-90"
          >
            <Plus className="w-4 h-4" aria-hidden="true" />
            <span>Criar Primeiro Plano</span>
          </button>
        </div>
      ) : (
        <>
          <div className="bg-surface border border-outline rounded-xl p-4 flex flex-col md:flex-row md:items-center justify-between gap-4">
            <div className="flex flex-col sm:flex-row sm:items-center gap-3 flex-1 min-w-0">
              <label
                htmlFor="active-plan-select"
                className="text-xs font-semibold uppercase tracking-wider text-muted shrink-0"
              >
                Plano selecionado
              </label>
              <select
                id="active-plan-select"
                value={selectedPlanId ?? ""}
                onChange={(e) => {
                  setConflictAlert(null);
                  setSelectedPlanId(e.target.value);
                }}
                className="w-full sm:max-w-md px-3 py-2 rounded border border-outline bg-canvas text-sm font-medium text-on-surface focus:outline-none focus:border-primary"
              >
                {plans.map((p) => (
                  <option key={p.id} value={p.id}>
                    {p.title} — {p.targetExam}
                    {p.status === "ARQUIVADO" ? " (Arquivado)" : ""}
                  </option>
                ))}
              </select>
            </div>

            {planDetail && (
              <div className="flex flex-wrap items-center gap-2">
                <span
                  className={`px-2.5 py-0.5 rounded-full text-xs font-medium ${
                    planDetail.status === "ATIVO"
                      ? "bg-success-container text-success-on-container"
                      : "bg-surface-subtle text-muted"
                  }`}
                >
                  {planDetail.status === "ATIVO" ? "Ativo" : "Arquivado"}
                </span>

                <button
                  type="button"
                  onClick={openEditPlanDialog}
                  className="inline-flex items-center gap-1 px-3 py-1.5 rounded-full border border-outline text-xs font-medium text-on-surface-subtle hover:text-on-surface hover:bg-surface-subtle"
                >
                  <Pencil className="w-3.5 h-3.5" aria-hidden="true" />
                  <span>Editar</span>
                </button>
                <button
                  type="button"
                  onClick={handleTogglePlanArchive}
                  className="inline-flex items-center gap-1 px-3 py-1.5 rounded-full border border-outline text-xs font-medium text-on-surface-subtle hover:text-on-surface hover:bg-surface-subtle"
                >
                  {planDetail.status === "ATIVO" ? (
                    <>
                      <Archive className="w-3.5 h-3.5" aria-hidden="true" />
                      <span>Arquivar</span>
                    </>
                  ) : (
                    <>
                      <ArchiveRestore
                        className="w-3.5 h-3.5"
                        aria-hidden="true"
                      />
                      <span>Reativar</span>
                    </>
                  )}
                </button>
                <button
                  type="button"
                  onClick={handleDeletePlan}
                  className="inline-flex items-center gap-1 px-3 py-1.5 rounded-full border border-outline text-xs font-medium text-muted hover:text-error hover:bg-error-container"
                >
                  <Trash2 className="w-3.5 h-3.5" aria-hidden="true" />
                  <span>Excluir</span>
                </button>
              </div>
            )}
          </div>

          {loadingDetail || !planDetail ? (
            <div
              aria-busy="true"
              aria-label="Carregando tópicos Pareto 80/20"
              className="flex flex-col gap-3"
            >
              <div className="grid grid-cols-2 lg:grid-cols-4 gap-3">
                {[0, 1, 2, 3].map((i) => (
                  <div
                    key={i}
                    className="h-24 rounded-lg bg-surface border border-outline animate-pulse"
                  />
                ))}
              </div>
              <div className="h-44 rounded-xl bg-surface border border-outline animate-pulse" />
            </div>
          ) : (
            <div className="flex flex-col gap-6">
              {/* Deterministic KPI Summary Strip for Selected Plan */}
              <section
                aria-label="Indicadores do plano"
                className="flex flex-col gap-3"
              >
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <div
                    role="group"
                    aria-label="Escopo dos indicadores"
                    className="inline-flex items-center rounded-full border border-outline bg-surface p-0.5 text-xs"
                  >
                    <button
                      type="button"
                      aria-pressed={kpiScope === "PRINCIPAL"}
                      onClick={() => setKpiScope("PRINCIPAL")}
                      className={`px-3 py-1 rounded-full font-medium transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary ${
                        kpiScope === "PRINCIPAL"
                          ? "bg-primary-container text-primary-on-container"
                          : "text-muted hover:text-on-surface"
                      }`}
                    >
                      Bloco Principal (80/20)
                    </button>
                    <button
                      type="button"
                      aria-pressed={kpiScope === "CONSOLIDADO"}
                      onClick={() => setKpiScope("CONSOLIDADO")}
                      className={`px-3 py-1 rounded-full font-medium transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary ${
                        kpiScope === "CONSOLIDADO"
                          ? "bg-surface-subtle text-on-surface"
                          : "text-muted hover:text-on-surface"
                      }`}
                    >
                      Consolidado
                    </button>
                  </div>

                  <label className="inline-flex items-center gap-2 text-xs text-muted cursor-pointer">
                    <input
                      type="checkbox"
                      checked={includeArchivedTopics}
                      onChange={(e) =>
                        setIncludeArchivedTopics(e.target.checked)
                      }
                      className="rounded border-outline text-primary focus:ring-primary"
                    />
                    <span>Mostrar tópicos arquivados</span>
                  </label>
                </div>

                <div className="grid grid-cols-2 lg:grid-cols-4 gap-3">
                  <div className="bg-surface border border-outline rounded-lg p-3.5 flex flex-col gap-1">
                    <span className="text-xs text-muted">Meta Total</span>
                    <span className="text-xl font-bold text-on-surface tabular-nums">
                      {formatIntegerPtBr(planDetail.kpis.metaTotalQuestoes)}
                    </span>
                    <span className="text-[11px] text-muted">questões</span>
                  </div>
                  <div className="bg-surface border border-outline rounded-lg p-3.5 flex flex-col gap-1">
                    <span className="text-xs text-muted">Realizadas</span>
                    <span className="text-xl font-bold text-on-surface tabular-nums">
                      {formatIntegerPtBr(planDetail.kpis.questoesRealizadas)}
                    </span>
                    <span className="text-[11px] text-muted">
                      derivadas do histórico
                    </span>
                  </div>
                  <div className="bg-surface border border-outline rounded-lg p-3.5 flex flex-col gap-1">
                    <span className="text-xs text-muted">Progresso Geral</span>
                    <span className="text-xl font-bold text-primary tabular-nums">
                      {formatPercentPtBr(planDetail.kpis.progressoGeralPercent)}
                    </span>
                    <span className="text-[11px] text-muted">
                      com teto por tópico
                    </span>
                  </div>
                  <div className="bg-surface border border-outline rounded-lg p-3.5 flex flex-col gap-1">
                    <span className="text-xs text-muted">Média de Acertos</span>
                    <span className="text-xl font-bold text-on-surface tabular-nums">
                      {planDetail.kpis.hasAnsweredQuestions
                        ? formatPercentPtBr(planDetail.kpis.mediaAcertosPercent)
                        : "—"}
                    </span>
                    <span className="text-[11px] text-muted">
                      {planDetail.kpis.hasAnsweredQuestions
                        ? "acurácia real"
                        : "sem questões ainda"}
                    </span>
                  </div>
                </div>
              </section>

              {/* SECTION 1: Bloco Principal (Pareto 80/20) */}
              <PrincipalBlockSection
                topics={planDetail.principalTopics}
                busyTopicId={busyTopicId}
                onAddTopic={() => openCreateTopicDialog("PRINCIPAL")}
                onEditTopic={openEditTopicDialog}
                onMoveOrder={(topicId, dir) =>
                  handleMoveOrder("PRINCIPAL", topicId, dir)
                }
                onSwitchBlock={handleSwitchBlock}
                onToggleArchive={handleToggleTopicArchive}
                onDeleteTopic={handleDeleteTopic}
              />

              {/* SECTION 2: Bloco Secundário (Baixo Risco / Consulta Pontual) */}
              <LowRiskBlockSection
                topics={planDetail.lowRiskTopics}
                busyTopicId={busyTopicId}
                onAddTopic={() => openCreateTopicDialog("BAIXO_RISCO")}
                onEditTopic={openEditTopicDialog}
                onMoveOrder={(topicId, dir) =>
                  handleMoveOrder("BAIXO_RISCO", topicId, dir)
                }
                onSwitchBlock={handleSwitchBlock}
                onToggleArchive={handleToggleTopicArchive}
                onDeleteTopic={handleDeleteTopic}
                onPunctualStudy={handleOpenPunctualStudy}
              />
            </div>
          )}
        </>
      )}

      {/* Dialogs */}
      <PlanFormDialog
        open={planDialogOpen}
        mode={planDialogMode}
        initialValues={
          planDialogMode === "edit" && planDetail
            ? { title: planDetail.title, targetExam: planDetail.targetExam }
            : undefined
        }
        submitting={planSubmitting}
        serverError={planDialogError}
        onClose={() => setPlanDialogOpen(false)}
        onSubmit={handlePlanSubmit}
      />

      <TopicFormDialog
        open={topicDialogOpen}
        mode={topicDialogMode}
        defaultBlock={topicDefaultBlock}
        editingTopic={editingTopic}
        submitting={topicSubmitting}
        serverError={topicDialogError}
        onClose={() => setTopicDialogOpen(false)}
        onSubmit={handleTopicSubmit}
      />

      <PunctualStudySheet
        open={Boolean(punctualTopic)}
        topic={punctualTopic}
        submitting={punctualSubmitting}
        serverError={punctualError}
        onClose={handleClosePunctualStudy}
        onSubmit={handleConfirmPunctualStudy}
      />
    </div>
  );
}
