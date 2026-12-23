"use client";

import { useEffect, useMemo, useState } from "react";
import toast from "react-hot-toast";
import {
  AlertTriangle,
  BookOpen,
  CheckCircle2,
  Clock,
  Info,
  Sparkles,
  X,
} from "lucide-react";
import type {
  PunctualCheckInRequest,
  StudyTopicResponse,
} from "@/lib/api/types";
import { formatPercentPtBr } from "@/lib/date/formatters";
import { punctualCheckInFormSchema } from "@/lib/validation/executionSchemas";

export interface PunctualStudySheetProps {
  open: boolean;
  topic: StudyTopicResponse | null;
  availableTopics?: StudyTopicResponse[];
  submitting: boolean;
  serverError: string | null;
  onClose: () => void;
  onSubmit: (topicId: string, payload: PunctualCheckInRequest) => Promise<void>;
}

function toLocalDateInput(date: Date): string {
  const year = date.getFullYear();
  const month = String(date.getMonth() + 1).padStart(2, "0");
  const day = String(date.getDate()).padStart(2, "0");
  return `${year}-${month}-${day}`;
}

function toLocalTimeInput(date: Date): string {
  const hours = String(date.getHours()).padStart(2, "0");
  const minutes = String(date.getMinutes()).padStart(2, "0");
  return `${hours}:${minutes}`;
}

function toOffsetIsoString(dateStr: string, timeStr: string): string {
  const local = new Date(`${dateStr}T${timeStr}:00`);
  const offsetMinutes = -local.getTimezoneOffset();
  const sign = offsetMinutes >= 0 ? "+" : "-";
  const absMinutes = Math.abs(offsetMinutes);
  const offHours = String(Math.floor(absMinutes / 60)).padStart(2, "0");
  const offMins = String(absMinutes % 60).padStart(2, "0");
  return `${dateStr}T${timeStr}:00${sign}${offHours}:${offMins}`;
}

function addOneDay(dateStr: string): string {
  const d = new Date(`${dateStr}T12:00:00Z`);
  d.setUTCDate(d.getUTCDate() + 1);
  return d.toISOString().slice(0, 10);
}

function parseNonNegativeInt(raw: string): number {
  if (raw.trim() === "") {
    return 0;
  }
  const parsed = Number(raw);
  if (!Number.isFinite(parsed)) {
    return NaN;
  }
  return parsed;
}

export function PunctualStudySheet({
  open,
  topic,
  availableTopics = [],
  submitting,
  serverError,
  onClose,
  onSubmit,
}: PunctualStudySheetProps) {
  const selectableTopics = useMemo(
    () => (topic ? [topic] : availableTopics.filter((t) => !t.archived)),
    [topic, availableTopics]
  );

  const [selectedTopicId, setSelectedTopicId] = useState<string>("");
  const [startDate, setStartDate] = useState("");
  const [startTime, setStartTime] = useState("");
  const [endDate, setEndDate] = useState("");
  const [endTime, setEndTime] = useState("");
  const [questionsDoneInput, setQuestionsDoneInput] = useState("0");
  const [questionsCorrectInput, setQuestionsCorrectInput] = useState("0");
  const [resultingTopicStatus, setResultingTopicStatus] = useState<
    "EM_ANDAMENTO" | "DOMINADO"
  >("EM_ANDAMENTO");

  useEffect(() => {
    if (open && serverError) toast.error(serverError);
  }, [open, serverError]);

  const activeTopic = useMemo(() => {
    if (topic) return topic;
    return (
      selectableTopics.find((t) => t.id === selectedTopicId) ??
      selectableTopics[0] ??
      null
    );
  }, [topic, selectableTopics, selectedTopicId]);

  useEffect(() => {
    if (open) {
      const now = new Date();
      const start = new Date(now.getTime() - 30 * 60 * 1000);
      setStartDate(toLocalDateInput(start));
      setStartTime(toLocalTimeInput(start));
      setEndDate(toLocalDateInput(now));
      setEndTime(toLocalTimeInput(now));
      setQuestionsDoneInput("0");
      setQuestionsCorrectInput("0");
      const initialTopic = topic ?? selectableTopics[0] ?? null;
      setSelectedTopicId(initialTopic?.id ?? "");
      setResultingTopicStatus(
        initialTopic?.status === "DOMINADO" ? "DOMINADO" : "EM_ANDAMENTO"
      );
    }
  }, [open, topic, selectableTopics]);

  const parsedDone = parseNonNegativeInt(questionsDoneInput);
  const parsedCorrect = parseNonNegativeInt(questionsCorrectInput);

  const validationResult = useMemo(() => {
    if (!open || !activeTopic) {
      return null;
    }
    return punctualCheckInFormSchema.safeParse({
      startDate,
      startTime,
      endDate,
      endTime,
      questionsDone: questionsDoneInput === "" ? 0 : Number(questionsDoneInput),
      questionsCorrect:
        questionsCorrectInput === "" ? 0 : Number(questionsCorrectInput),
      resultingTopicStatus,
    });
  }, [
    open,
    activeTopic,
    startDate,
    startTime,
    endDate,
    endTime,
    questionsDoneInput,
    questionsCorrectInput,
    resultingTopicStatus,
  ]);

  const validationErrorMessage =
    validationResult && !validationResult.success
      ? (validationResult.error.issues[0]?.message ??
        "Verifique os dados informados antes de confirmar.")
      : null;

  const isCorrectExceedsDone =
    Number.isFinite(parsedDone) &&
    Number.isFinite(parsedCorrect) &&
    parsedCorrect > parsedDone;

  const accuracyPreview = useMemo(() => {
    if (
      !Number.isFinite(parsedDone) ||
      !Number.isFinite(parsedCorrect) ||
      parsedDone < 0 ||
      parsedCorrect < 0 ||
      parsedCorrect > parsedDone
    ) {
      return {
        label: "Inválido",
        tone: "error" as const,
      };
    }
    if (parsedDone === 0) {
      return {
        label: "Teoria / Consulta (0q)",
        tone: "neutral" as const,
      };
    }
    const percent = (parsedCorrect / parsedDone) * 100;
    return {
      label: formatPercentPtBr(percent),
      tone: "success" as const,
    };
  }, [parsedDone, parsedCorrect]);

  useEffect(() => {
    if (!open) return;
    function onKeyDown(event: KeyboardEvent) {
      if (event.key === "Escape" && !submitting) {
        onClose();
      }
    }
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [open, submitting, onClose]);

  if (!open) {
    return null;
  }

  function stepQuestions(field: "done" | "correct", delta: number) {
    if (field === "done") {
      const current = Number.isFinite(parsedDone) ? Math.trunc(parsedDone) : 0;
      const next = Math.max(0, current + delta);
      setQuestionsDoneInput(String(next));
      return;
    }
    const current = Number.isFinite(parsedCorrect)
      ? Math.trunc(parsedCorrect)
      : 0;
    const next = Math.max(0, current + delta);
    setQuestionsCorrectInput(String(next));
  }

  function handleStartDateChange(nextStartDate: string) {
    const wasSameDay = startDate === endDate;
    setStartDate(nextStartDate);
    if (wasSameDay || nextStartDate > endDate) {
      setEndDate(nextStartDate);
    }
  }

  function handleSelectTopic(nextTopicId: string) {
    setSelectedTopicId(nextTopicId);
    const found = selectableTopics.find((t) => t.id === nextTopicId);
    if (found) {
      setResultingTopicStatus(
        found.status === "DOMINADO" ? "DOMINADO" : "EM_ANDAMENTO"
      );
    }
  }

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    if (!activeTopic) return;

    const parsed = punctualCheckInFormSchema.safeParse({
      startDate,
      startTime,
      endDate,
      endTime,
      questionsDone: questionsDoneInput === "" ? 0 : Number(questionsDoneInput),
      questionsCorrect:
        questionsCorrectInput === "" ? 0 : Number(questionsCorrectInput),
      resultingTopicStatus,
    });

    if (!parsed.success) {
      return;
    }

    await onSubmit(activeTopic.id, {
      actualStartAt: toOffsetIsoString(
        parsed.data.startDate,
        parsed.data.startTime
      ),
      actualEndAt: toOffsetIsoString(parsed.data.endDate, parsed.data.endTime),
      questionsDone: parsed.data.questionsDone,
      questionsCorrect: parsed.data.questionsCorrect,
      resultingTopicStatus: parsed.data.resultingTopicStatus,
    });
  }

  const accuracyContainerClasses =
    accuracyPreview.tone === "error"
      ? "bg-error-container border-error/40 text-error-on-container"
      : accuracyPreview.tone === "success"
        ? "bg-success-container border-success/30 text-success-on-container"
        : "bg-surface-subtle border-outline text-on-surface-subtle";

  return (
    <div
      className="fixed inset-0 z-50 flex items-end justify-center bg-slate-950/55 p-0 sm:items-center sm:p-4"
      role="dialog"
      aria-modal="true"
      aria-labelledby="punctual-study-sheet-title"
    >
      <div className="w-full max-w-lg max-h-[92vh] overflow-y-auto rounded-t-2xl border border-outline bg-surface p-5 sm:p-6 shadow-elevated sm:rounded-2xl flex flex-col gap-5">
        {/* Mobile Sheet Drag Handle */}
        <div
          className="mx-auto h-1.5 w-12 rounded-full bg-outline-strong sm:hidden"
          aria-hidden="true"
        />

        {/* Header */}
        <header className="flex items-start justify-between gap-3 border-b border-outline pb-4">
          <div className="flex flex-col gap-1 min-w-0">
            <span className="inline-flex items-center gap-1.5 text-xs font-semibold text-on-surface-subtle">
              <BookOpen className="w-3.5 h-3.5" aria-hidden="true" />
              <span>Consulta Pontual · Baixo Risco</span>
            </span>
            <h2
              id="punctual-study-sheet-title"
              className="text-lg font-semibold text-on-surface leading-snug"
            >
              Registrar Consulta Pontual
            </h2>
            {activeTopic ? (
              <p className="text-sm text-muted truncate">
                {activeTopic.subject} — {activeTopic.title}
              </p>
            ) : (
              <p className="text-sm text-muted">
                Nenhum tópico de Baixo Risco ativo disponível neste plano.
              </p>
            )}
          </div>
          <button
            type="button"
            onClick={onClose}
            disabled={submitting}
            aria-label="Fechar"
            className="w-8 h-8 rounded-full flex items-center justify-center text-muted hover:text-on-surface hover:bg-surface-subtle transition-colors shrink-0 disabled:opacity-50"
          >
            <X className="w-4 h-4" aria-hidden="true" />
          </button>
        </header>

        {!activeTopic ? (
          <div className="flex flex-col gap-4">
            <p className="text-sm text-muted">
              Cadastre ao menos um tópico no bloco{" "}
              <strong>Baixo Risco / Consulta Pontual</strong> em Planos para
              registrar estudos avulsos por aqui.
            </p>
            <div className="flex justify-end">
              <button
                type="button"
                onClick={onClose}
                className="px-4 py-2 rounded-lg border border-outline bg-surface text-on-surface text-sm font-medium hover:bg-surface-subtle"
              >
                Entendi
              </button>
            </div>
          </div>
        ) : (
          <form
            onSubmit={handleSubmit}
            className="flex flex-col gap-5"
            noValidate
          >
            {/* Topic selector when opened without a preselected topic */}
            {!topic && selectableTopics.length > 0 ? (
              <div className="flex flex-col gap-1.5">
                <label
                  htmlFor="punctual-topic-select"
                  className="text-xs font-medium text-on-surface"
                >
                  Tópico de Baixo Risco
                </label>
                <select
                  id="punctual-topic-select"
                  value={activeTopic.id}
                  onChange={(e) => handleSelectTopic(e.target.value)}
                  className="w-full rounded-lg border border-outline bg-surface px-3 py-2 text-sm text-on-surface focus:border-primary focus:outline-none"
                >
                  {selectableTopics.map((item) => (
                    <option key={item.id} value={item.id}>
                      {item.subject} — {item.title}
                    </option>
                  ))}
                </select>
              </div>
            ) : null}

            {/* Pareto 80/20 Isolation Notice */}
            {activeTopic.block === "BAIXO_RISCO" ? (
              <div className="flex items-start gap-2 rounded-lg border border-outline bg-surface-subtle px-3 py-2.5 text-xs text-on-surface-subtle">
                <Info
                  className="mt-0.5 h-4 w-4 shrink-0 text-muted"
                  aria-hidden="true"
                />
                <span>
                  Este registro será salvo no histórico imutável{" "}
                  <strong>
                    sem alterar os KPIs do Bloco Principal (80/20)
                  </strong>
                  , refletindo apenas no recorte <strong>Consolidado</strong>.
                </span>
              </div>
            ) : null}

            {/* Questions Counters */}
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3.5">
              <div className="flex flex-col gap-1.5">
                <label
                  htmlFor="punctual-questions-done"
                  className="text-xs font-medium text-on-surface"
                >
                  Questões Feitas
                </label>
                <div className="flex items-center border border-outline rounded-lg bg-surface focus-within:border-primary transition-colors">
                  <button
                    type="button"
                    onClick={() => stepQuestions("done", -1)}
                    aria-label="Diminuir questões feitas"
                    className="px-3.5 py-2 text-muted hover:text-on-surface font-semibold text-base select-none"
                  >
                    −
                  </button>
                  <input
                    id="punctual-questions-done"
                    type="number"
                    inputMode="numeric"
                    min={0}
                    step={1}
                    value={questionsDoneInput}
                    onChange={(e) => setQuestionsDoneInput(e.target.value)}
                    className="w-full text-center border-0 bg-transparent text-base font-semibold text-on-surface tabular-nums focus:outline-none py-2"
                  />
                  <button
                    type="button"
                    onClick={() => stepQuestions("done", 1)}
                    aria-label="Aumentar questões feitas"
                    className="px-3.5 py-2 text-muted hover:text-on-surface font-semibold text-base select-none"
                  >
                    +
                  </button>
                </div>
                <span className="text-[11px] text-muted">
                  Permite 0 para consulta rápida ou leitura
                </span>
              </div>

              <div className="flex flex-col gap-1.5">
                <label
                  htmlFor="punctual-questions-correct"
                  className="text-xs font-medium text-on-surface"
                >
                  Questões Certas
                </label>
                <div
                  className={`flex items-center border rounded-lg bg-surface transition-colors ${
                    isCorrectExceedsDone
                      ? "border-error focus-within:border-error"
                      : "border-outline focus-within:border-primary"
                  }`}
                >
                  <button
                    type="button"
                    onClick={() => stepQuestions("correct", -1)}
                    aria-label="Diminuir questões certas"
                    className="px-3.5 py-2 text-muted hover:text-on-surface font-semibold text-base select-none"
                  >
                    −
                  </button>
                  <input
                    id="punctual-questions-correct"
                    type="number"
                    inputMode="numeric"
                    min={0}
                    step={1}
                    aria-invalid={isCorrectExceedsDone}
                    value={questionsCorrectInput}
                    onChange={(e) => setQuestionsCorrectInput(e.target.value)}
                    className="w-full text-center border-0 bg-transparent text-base font-semibold text-on-surface tabular-nums focus:outline-none py-2"
                  />
                  <button
                    type="button"
                    onClick={() => stepQuestions("correct", 1)}
                    aria-label="Aumentar questões certas"
                    className="px-3.5 py-2 text-muted hover:text-on-surface font-semibold text-base select-none"
                  >
                    +
                  </button>
                </div>
                <span className="text-[11px] text-muted">
                  Acertos na consulta
                </span>
              </div>
            </div>

            {/* Real-time Accuracy Banner */}
            <div
              data-testid="punctual-accuracy-banner"
              className={`border rounded-xl px-4 py-3 flex items-center justify-between gap-3 transition-colors ${accuracyContainerClasses}`}
            >
              <span className="text-xs sm:text-sm font-medium">
                Aproveitamento da consulta
              </span>
              <span
                data-testid="punctual-accuracy-preview"
                className="text-lg font-bold tabular-nums"
              >
                {accuracyPreview.label}
              </span>
            </div>

            {/* Status Selector Pills */}
            <div className="flex flex-col gap-2">
              <span className="text-xs font-medium text-on-surface">
                Atualizar status do tópico
              </span>
              <div className="grid grid-cols-2 gap-2.5">
                <button
                  type="button"
                  aria-pressed={resultingTopicStatus === "EM_ANDAMENTO"}
                  onClick={() => setResultingTopicStatus("EM_ANDAMENTO")}
                  className={`px-3 py-2.5 rounded-full border text-xs sm:text-sm font-medium transition-colors duration-100 ${
                    resultingTopicStatus === "EM_ANDAMENTO"
                      ? "border-primary bg-primary-container text-primary-on-container"
                      : "border-outline bg-surface text-muted hover:bg-surface-subtle hover:text-on-surface"
                  }`}
                >
                  Em andamento
                </button>
                <button
                  type="button"
                  aria-pressed={resultingTopicStatus === "DOMINADO"}
                  onClick={() => setResultingTopicStatus("DOMINADO")}
                  className={`px-3 py-2.5 rounded-full border text-xs sm:text-sm font-medium transition-colors duration-100 inline-flex items-center justify-center gap-1.5 ${
                    resultingTopicStatus === "DOMINADO"
                      ? "border-primary bg-primary-container text-primary-on-container"
                      : "border-outline bg-surface text-muted hover:bg-surface-subtle hover:text-on-surface"
                  }`}
                >
                  <Sparkles className="w-3.5 h-3.5" aria-hidden="true" />
                  <span>Dominado</span>
                </button>
              </div>
            </div>

            {/* Pre-filled Actual Study Period */}
            <div className="rounded-xl border border-outline bg-surface-muted p-3.5 flex flex-col gap-3">
              <div className="flex items-center justify-between gap-2">
                <span className="inline-flex items-center gap-1.5 text-xs font-semibold text-on-surface">
                  <Clock
                    className="w-3.5 h-3.5 text-primary"
                    aria-hidden="true"
                  />
                  <span>Período efetivo da consulta</span>
                </span>
                {startDate && endDate === startDate ? (
                  <button
                    type="button"
                    onClick={() => setEndDate(addOneDay(startDate))}
                    className="text-[11px] font-medium text-primary hover:underline"
                  >
                    +1 dia (virada)
                  </button>
                ) : null}
              </div>

              <div className="grid grid-cols-2 gap-2.5">
                <label className="flex flex-col gap-1 text-[11px] font-medium text-on-surface-subtle">
                  <span>Data de início</span>
                  <input
                    aria-label="Data efetiva de início"
                    type="date"
                    value={startDate}
                    onChange={(e) => handleStartDateChange(e.target.value)}
                    required
                    className="rounded-lg border border-outline bg-surface px-2.5 py-1.5 text-xs sm:text-sm text-on-surface tabular-nums focus:border-primary focus:outline-none"
                  />
                </label>
                <label className="flex flex-col gap-1 text-[11px] font-medium text-on-surface-subtle">
                  <span>Hora de início</span>
                  <input
                    aria-label="Hora efetiva de início"
                    type="time"
                    value={startTime}
                    onChange={(e) => setStartTime(e.target.value)}
                    required
                    className="rounded-lg border border-outline bg-surface px-2.5 py-1.5 text-xs sm:text-sm text-on-surface tabular-nums focus:border-primary focus:outline-none"
                  />
                </label>
                <label className="flex flex-col gap-1 text-[11px] font-medium text-on-surface-subtle">
                  <span>Data de fim</span>
                  <input
                    aria-label="Data efetiva de fim"
                    type="date"
                    value={endDate}
                    onChange={(e) => setEndDate(e.target.value)}
                    required
                    className="rounded-lg border border-outline bg-surface px-2.5 py-1.5 text-xs sm:text-sm text-on-surface tabular-nums focus:border-primary focus:outline-none"
                  />
                </label>
                <label className="flex flex-col gap-1 text-[11px] font-medium text-on-surface-subtle">
                  <span>Hora de fim</span>
                  <input
                    aria-label="Hora efetiva de fim"
                    type="time"
                    value={endTime}
                    onChange={(e) => setEndTime(e.target.value)}
                    required
                    className="rounded-lg border border-outline bg-surface px-2.5 py-1.5 text-xs sm:text-sm text-on-surface tabular-nums focus:border-primary focus:outline-none"
                  />
                </label>
              </div>
            </div>

            {/* Inline Validation / Server Error Alert */}
            {validationErrorMessage ? (
              <div
                role="alert"
                className="flex items-start gap-2 rounded-lg border border-error/30 bg-error-container px-3 py-2.5 text-xs text-error-on-container"
              >
                <AlertTriangle
                  className="mt-0.5 h-4 w-4 shrink-0"
                  aria-hidden="true"
                />
                <span>{validationErrorMessage}</span>
              </div>
            ) : null}

            {/* Footer Actions */}
            <footer className="flex flex-col-reverse sm:flex-row sm:items-center sm:justify-end gap-2.5 pt-3 border-t border-outline">
              <button
                type="button"
                onClick={onClose}
                disabled={submitting}
                className="w-full sm:w-auto px-4 py-2.5 rounded-lg border border-outline bg-surface text-on-surface text-sm font-medium hover:bg-surface-subtle transition-colors disabled:opacity-50"
              >
                Cancelar
              </button>
              <button
                type="submit"
                disabled={submitting || Boolean(validationErrorMessage)}
                className="w-full sm:w-auto inline-flex items-center justify-center gap-2 px-5 py-2.5 rounded-lg bg-primary text-primary-foreground text-sm font-medium hover:opacity-90 transition-opacity disabled:opacity-50 disabled:cursor-not-allowed"
              >
                <CheckCircle2 className="w-4 h-4" aria-hidden="true" />
                <span>
                  {submitting ? "Registrando..." : "Salvar Consulta Pontual"}
                </span>
              </button>
            </footer>
          </form>
        )}
      </div>
    </div>
  );
}
