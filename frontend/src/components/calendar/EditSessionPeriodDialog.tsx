"use client";

import { useEffect, useState } from "react";
import toast from "react-hot-toast";
import { AlertTriangle, Clock, X } from "lucide-react";
import type { ScheduledSessionResponse } from "@/lib/api/types";
import { editSessionPeriodSchema } from "@/lib/validation/scheduleSchemas";

interface EditSessionPeriodDialogProps {
  open: boolean;
  session: ScheduledSessionResponse | null;
  submitting: boolean;
  serverError: string | null;
  onClose: () => void;
  onSubmit: (
    sessionId: string,
    payload: { plannedStartAt: string; plannedEndAt: string }
  ) => Promise<void>;
}

function toLocalDateInput(iso: string): string {
  const d = new Date(iso);
  const year = d.getFullYear();
  const month = String(d.getMonth() + 1).padStart(2, "0");
  const day = String(d.getDate()).padStart(2, "0");
  return `${year}-${month}-${day}`;
}

function toLocalTimeInput(iso: string): string {
  const d = new Date(iso);
  const hours = String(d.getHours()).padStart(2, "0");
  const minutes = String(d.getMinutes()).padStart(2, "0");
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

export function EditSessionPeriodDialog({
  open,
  session,
  submitting,
  serverError,
  onClose,
  onSubmit,
}: EditSessionPeriodDialogProps) {
  const [startDate, setStartDate] = useState("");
  const [startTime, setStartTime] = useState("");
  const [endDate, setEndDate] = useState("");
  const [endTime, setEndTime] = useState("");
  const [fieldError, setFieldError] = useState<string | null>(null);

  useEffect(() => {
    if (open && serverError) toast.error(serverError);
  }, [open, serverError]);

  useEffect(() => {
    if (open && session) {
      setStartDate(toLocalDateInput(session.plannedStartAt));
      setStartTime(toLocalTimeInput(session.plannedStartAt));
      setEndDate(toLocalDateInput(session.plannedEndAt));
      setEndTime(toLocalTimeInput(session.plannedEndAt));
      setFieldError(null);
    }
  }, [open, session]);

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

  if (!open || !session) {
    return null;
  }

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    if (!session) return;

    const parsed = editSessionPeriodSchema.safeParse({
      startDate,
      startTime,
      endDate,
      endTime,
    });

    if (!parsed.success) {
      setFieldError(
        parsed.error.issues[0]?.message || "Verifique os horários informados."
      );
      return;
    }

    setFieldError(null);
    await onSubmit(session.id, {
      plannedStartAt: toOffsetIsoString(
        parsed.data.startDate,
        parsed.data.startTime
      ),
      plannedEndAt: toOffsetIsoString(parsed.data.endDate, parsed.data.endTime),
    });
  }

  function handleStartDateChange(nextStartDate: string) {
    const wasSameDay = startDate === endDate;
    setStartDate(nextStartDate);
    if (wasSameDay || nextStartDate > endDate) {
      setEndDate(nextStartDate);
    }
  }

  return (
    <div
      className="fixed inset-0 z-50 flex items-end justify-center bg-slate-950/50 p-0 sm:items-center sm:p-4"
      role="dialog"
      aria-modal="true"
      aria-labelledby="edit-session-period-title"
    >
      <div className="w-full max-w-lg rounded-t-2xl border border-outline bg-surface p-5 shadow-elevated sm:rounded-2xl">
        <div className="flex items-start justify-between gap-3 border-b border-outline pb-3">
          <div className="flex flex-col gap-0.5">
            <h2
              id="edit-session-period-title"
              className="text-lg font-semibold text-on-surface"
            >
              Ajustar período do evento
            </h2>
            <p className="text-xs text-muted">
              {session.scheduleName} · {session.subject}
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Fechar modal"
            className="rounded-full p-1.5 text-muted transition-colors hover:bg-surface-subtle hover:text-on-surface"
          >
            <X className="h-4 w-4" aria-hidden="true" />
          </button>
        </div>

        <div className="mt-3 rounded-lg border border-outline bg-surface-muted px-3 py-2">
          <p className="text-sm font-medium text-on-surface">
            {session.topicTitle}
          </p>
          <p className="mt-0.5 text-xs text-muted">
            Alterar este horário ajusta apenas esta sessão pendente, sem
            sobrescrever outros eventos ou histórico passado.
          </p>
        </div>

        <form onSubmit={handleSubmit} className="mt-4 flex flex-col gap-4">
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
            <label className="flex flex-col gap-1 text-xs font-medium text-on-surface-subtle">
              <span>Data de início</span>
              <input
                type="date"
                value={startDate}
                onChange={(e) => handleStartDateChange(e.target.value)}
                required
                className="rounded-lg border border-outline bg-surface px-3 py-2 text-sm text-on-surface tabular-nums focus:border-primary focus:outline-none"
              />
            </label>
            <label className="flex flex-col gap-1 text-xs font-medium text-on-surface-subtle">
              <span>Hora de início</span>
              <input
                type="time"
                value={startTime}
                onChange={(e) => setStartTime(e.target.value)}
                required
                className="rounded-lg border border-outline bg-surface px-3 py-2 text-sm text-on-surface tabular-nums focus:border-primary focus:outline-none"
              />
            </label>
          </div>

          <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
            <label className="flex flex-col gap-1 text-xs font-medium text-on-surface-subtle">
              <span className="flex items-center justify-between">
                <span>Data de fim</span>
                {startDate && endDate === startDate && (
                  <button
                    type="button"
                    onClick={() => setEndDate(addOneDay(startDate))}
                    className="text-[11px] font-medium text-primary hover:underline"
                  >
                    +1 dia (virada)
                  </button>
                )}
              </span>
              <input
                type="date"
                value={endDate}
                onChange={(e) => setEndDate(e.target.value)}
                required
                className="rounded-lg border border-outline bg-surface px-3 py-2 text-sm text-on-surface tabular-nums focus:border-primary focus:outline-none"
              />
            </label>
            <label className="flex flex-col gap-1 text-xs font-medium text-on-surface-subtle">
              <span>Hora de fim</span>
              <input
                type="time"
                value={endTime}
                onChange={(e) => setEndTime(e.target.value)}
                required
                className="rounded-lg border border-outline bg-surface px-3 py-2 text-sm text-on-surface tabular-nums focus:border-primary focus:outline-none"
              />
            </label>
          </div>

          {startDate && endDate && endDate > startDate && (
            <div className="flex items-center gap-2 rounded-lg bg-primary-container px-3 py-2 text-xs text-primary-on-container">
              <Clock className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />
              <span>
                Sessão atravessando a meia-noite (encerra no dia seguinte).
              </span>
            </div>
          )}

          {fieldError && (
            <div
              role="alert"
              className="flex items-start gap-2 rounded-lg border border-error/30 bg-error-container px-3 py-2 text-xs text-error-on-container"
            >
              <AlertTriangle
                className="mt-0.5 h-4 w-4 shrink-0"
                aria-hidden="true"
              />
              <span>{fieldError}</span>
            </div>
          )}

          <div className="flex items-center justify-end gap-2 border-t border-outline pt-3">
            <button
              type="button"
              onClick={onClose}
              disabled={submitting}
              className="rounded-lg border border-outline bg-surface px-4 py-2 text-sm font-medium text-on-surface transition-colors hover:bg-surface-subtle disabled:opacity-50"
            >
              Cancelar
            </button>
            <button
              type="submit"
              disabled={submitting}
              className="rounded-lg bg-primary px-4 py-2 text-sm font-medium text-primary-foreground transition-opacity hover:opacity-90 disabled:opacity-50"
            >
              {submitting ? "Salvando..." : "Salvar período"}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}
