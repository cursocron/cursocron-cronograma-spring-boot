"use client";

import { useEffect, useState } from "react";
import toast from "react-hot-toast";
import { Plus, X } from "lucide-react";
import type {
  CreateSessionRequest,
  CyclicScheduleResponse,
  StudyPlanDetailResponse,
} from "@/lib/api/types";
import { formatDatePtBr } from "@/lib/date/formatters";

interface AddSessionSlotDialogProps {
  open: boolean;
  selectedDate: string | null;
  schedules: CyclicScheduleResponse[];
  planDetailsById: Record<string, StudyPlanDetailResponse>;
  onEnsurePlanDetail: (
    planId: string
  ) => Promise<StudyPlanDetailResponse | null>;
  submitting: boolean;
  serverError: string | null;
  onClose: () => void;
  onSubmit: (payload: CreateSessionRequest) => Promise<void>;
}

export function AddSessionSlotDialog({
  open,
  selectedDate,
  schedules,
  planDetailsById,
  onEnsurePlanDetail,
  submitting,
  serverError,
  onClose,
  onSubmit,
}: AddSessionSlotDialogProps) {
  const [scheduleId, setScheduleId] = useState("");
  const [topicId, setTopicId] = useState("");
  const [startTime, setStartTime] = useState("09:00");
  const [endTime, setEndTime] = useState("10:00");
  const [localError, setLocalError] = useState<string | null>(null);

  useEffect(() => {
    if (open && serverError) toast.error(serverError);
  }, [open, serverError]);

  useEffect(() => {
    if (!open) return;
    const defaultSchedule =
      schedules.find((s) => s.status === "ATIVO") ?? schedules[0];
    setScheduleId(defaultSchedule?.id ?? "");
    setTopicId("");
    setStartTime("09:00");
    setEndTime("10:00");
    setLocalError(null);
  }, [open, schedules]);

  const selectedSchedule = schedules.find((s) => s.id === scheduleId) ?? null;
  const planDetail = selectedSchedule
    ? planDetailsById[selectedSchedule.planId]
    : undefined;
  const topics = planDetail
    ? [
        ...(planDetail.principalTopics ?? []),
        ...(planDetail.lowRiskTopics ?? []),
      ]
    : [];

  useEffect(() => {
    if (!open || !selectedSchedule) return;
    if (!planDetailsById[selectedSchedule.planId]) {
      void onEnsurePlanDetail(selectedSchedule.planId);
    }
  }, [open, selectedSchedule, planDetailsById, onEnsurePlanDetail]);

  useEffect(() => {
    if (!open) return;
    if (topics.length > 0 && !topics.some((t) => t.id === topicId)) {
      setTopicId(topics[0].id);
    }
  }, [open, topics, topicId]);

  if (!open || !selectedDate) return null;

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    if (!selectedDate) return;
    if (!scheduleId) {
      setLocalError("Selecione um cronograma.");
      return;
    }
    if (!topicId) {
      setLocalError("Selecione um tópico.");
      return;
    }
    if (!startTime || !endTime || endTime <= startTime) {
      setLocalError("O horário de fim deve ser posterior ao início.");
      return;
    }

    setLocalError(null);
    await onSubmit({
      scheduleId,
      topicId,
      plannedStartAt: new Date(`${selectedDate}T${startTime}:00`).toISOString(),
      plannedEndAt: new Date(`${selectedDate}T${endTime}:00`).toISOString(),
    });
  }

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/50 p-4"
      role="dialog"
      aria-modal="true"
      aria-labelledby="add-slot-title"
    >
      <div className="w-full max-w-md rounded-2xl border border-outline bg-surface p-5 shadow-xl">
        <div className="mb-4 flex items-center justify-between gap-2">
          <div>
            <h2
              id="add-slot-title"
              className="text-base font-semibold text-on-surface"
            >
              Adicionar slot em {formatDatePtBr(selectedDate)}
            </h2>
            <p className="text-xs text-muted">
              Adiciona uma sessão pontual neste dia.
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            disabled={submitting}
            className="rounded-lg p-1.5 text-muted hover:bg-surface-subtle hover:text-on-surface"
            aria-label="Fechar"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        <form onSubmit={handleSubmit} className="flex flex-col gap-3.5">
          <div>
            <label
              htmlFor="add-slot-schedule"
              className="mb-1 block text-xs font-medium text-on-surface"
            >
              Cronograma
            </label>
            <select
              id="add-slot-schedule"
              value={scheduleId}
              onChange={(e) => {
                setScheduleId(e.target.value);
                setTopicId("");
              }}
              className="w-full rounded-xl border border-outline bg-surface px-3 py-2 text-sm text-on-surface focus:border-primary focus:outline-none"
            >
              {schedules.map((s) => (
                <option key={s.id} value={s.id}>
                  {s.name}
                </option>
              ))}
            </select>
          </div>

          <div>
            <label
              htmlFor="add-slot-topic"
              className="mb-1 block text-xs font-medium text-on-surface"
            >
              Tópico
            </label>
            <select
              id="add-slot-topic"
              value={topicId}
              onChange={(e) => setTopicId(e.target.value)}
              className="w-full rounded-xl border border-outline bg-surface px-3 py-2 text-sm text-on-surface focus:border-primary focus:outline-none"
            >
              {topics.length === 0 ? (
                <option value="">Carregando tópicos...</option>
              ) : (
                topics.map((t) => (
                  <option key={t.id} value={t.id}>
                    {t.subject} — {t.title}
                  </option>
                ))
              )}
            </select>
          </div>

          <div className="grid grid-cols-2 gap-3">
            <div>
              <label
                htmlFor="add-slot-start"
                className="mb-1 block text-xs font-medium text-on-surface"
              >
                Início
              </label>
              <input
                id="add-slot-start"
                type="time"
                value={startTime}
                onChange={(e) => setStartTime(e.target.value)}
                className="w-full rounded-xl border border-outline bg-surface px-3 py-2 text-sm text-on-surface focus:border-primary focus:outline-none"
              />
            </div>
            <div>
              <label
                htmlFor="add-slot-end"
                className="mb-1 block text-xs font-medium text-on-surface"
              >
                Fim
              </label>
              <input
                id="add-slot-end"
                type="time"
                value={endTime}
                onChange={(e) => setEndTime(e.target.value)}
                className="w-full rounded-xl border border-outline bg-surface px-3 py-2 text-sm text-on-surface focus:border-primary focus:outline-none"
              />
            </div>
          </div>

          {localError && (
            <p className="rounded-lg bg-error-container px-3 py-2 text-xs text-error-on-container">
              {localError}
            </p>
          )}

          <div className="mt-1 flex items-center justify-end gap-2">
            <button
              type="button"
              onClick={onClose}
              disabled={submitting}
              className="rounded-xl border border-outline px-4 py-2 text-xs font-medium text-on-surface hover:bg-surface-subtle"
            >
              Cancelar
            </button>
            <button
              type="submit"
              disabled={submitting}
              className="inline-flex items-center gap-1.5 rounded-xl bg-primary px-4 py-2 text-xs font-medium text-primary-foreground hover:opacity-90 disabled:opacity-60"
            >
              <Plus className="h-3.5 w-3.5" />
              <span>{submitting ? "Adicionando..." : "Adicionar slot"}</span>
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}
