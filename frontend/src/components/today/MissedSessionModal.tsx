"use client";

import { useEffect, useState } from "react";
import toast from "react-hot-toast";
import {
  AlertTriangle,
  BookmarkX,
  CalendarClock,
  FastForward,
  ShieldCheck,
  X,
} from "lucide-react";
import { listSessions } from "@/lib/api/sessions";
import type {
  RescheduleStrategy,
  ScheduledSessionResponse,
} from "@/lib/api/types";
import { formatDatePtBr, formatTimeRange } from "@/lib/date/formatters";
import { missSessionRequestSchema } from "@/lib/validation/executionSchemas";

export interface MissedSessionLimitNotice {
  unplacedCount?: number;
  noSlotAvailable?: boolean;
}

export interface MissedSessionModalProps {
  open: boolean;
  session: ScheduledSessionResponse | null;
  timezone?: string;
  submitting: boolean;
  serverError: string | null;
  limitNotice?: MissedSessionLimitNotice | null;
  onClose: () => void;
  onConfirm: (
    sessionId: string,
    strategy: RescheduleStrategy,
    customPeriod?: { plannedStartAt: string; plannedEndAt: string }
  ) => Promise<void>;
}

interface StrategyOption {
  value: RescheduleStrategy;
  title: string;
  description: string;
  icon: typeof FastForward;
}

const STRATEGY_OPTIONS: StrategyOption[] = [
  {
    value: "MOVE_NEXT_DAY_CUSTOM_TIME",
    title: "Jogar para o próximo dia (horário personalizado)",
    description:
      "Move apenas esta sessão para o próximo dia no horário que você escolher, sem alterar os outros dias.",
    icon: CalendarClock,
  },
  {
    value: "PUSH_QUEUE",
    title: "Empurrar fila (+1 dia)",
    description:
      "Move a sessão pendente para o próximo dia/horário disponível deste cronograma e desloca toda a previsão futura pendente em cascata até a data fim, pulando dias de folga.",
    icon: FastForward,
  },
  {
    value: "KEEP_AS_IS",
    title: "Manter como está",
    description:
      'Registra esta sessão como "Não concluído" no histórico imutável e mantém toda a agenda futura completamente intacta.',
    icon: BookmarkX,
  },
];

export function MissedSessionModal({
  open,
  session,
  timezone,
  submitting,
  serverError,
  limitNotice,
  onClose,
  onConfirm,
}: MissedSessionModalProps) {
  const [selectedStrategy, setSelectedStrategy] =
    useState<RescheduleStrategy | null>(null);
  const [validationError, setValidationError] = useState<string | null>(null);
  const [customStartTime, setCustomStartTime] = useState("19:00");
  const [customEndTime, setCustomEndTime] = useState("20:00");
  const [nextDaySessions, setNextDaySessions] = useState<
    ScheduledSessionResponse[]
  >([]);

  useEffect(() => {
    if (open && serverError) toast.error(serverError);
  }, [open, serverError]);

  const nextDateStr = (() => {
    if (!session) return "";
    const [y, m, d] = session.scheduledDate.split("-").map(Number);
    const dt = new Date(Date.UTC(y, m - 1, d + 1));
    return dt.toISOString().slice(0, 10);
  })();

  useEffect(() => {
    if (open && session) {
      setSelectedStrategy(null);
      setValidationError(null);
      setCustomStartTime(session.plannedStartAt.slice(11, 16) || "19:00");
      setCustomEndTime(session.plannedEndAt.slice(11, 16) || "20:00");
      setNextDaySessions([]);
    }
  }, [open, session]);

  useEffect(() => {
    if (
      !open ||
      !session ||
      selectedStrategy !== "MOVE_NEXT_DAY_CUSTOM_TIME" ||
      !nextDateStr
    ) {
      return;
    }
    let cancelled = false;
    listSessions({ from: nextDateStr, to: nextDateStr })
      .then((items) => {
        if (!cancelled) {
          setNextDaySessions(items.filter((s) => s.status === "PENDENTE"));
        }
      })
      .catch(() => {
        if (!cancelled) setNextDaySessions([]);
      });
    return () => {
      cancelled = true;
    };
  }, [open, session, selectedStrategy, nextDateStr]);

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

  const timeRange = formatTimeRange(
    session.plannedStartAt,
    session.plannedEndAt,
    timezone
  );

  function handleSelectStrategy(strategy: RescheduleStrategy) {
    setSelectedStrategy(strategy);
    setValidationError(null);
  }

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    if (!session) return;

    const offsetMatch = session.plannedStartAt.match(/([+-]\d{2}:\d{2}|Z)$/);
    const offset = offsetMatch ? offsetMatch[1] : "-03:00";

    const customPeriod =
      selectedStrategy === "MOVE_NEXT_DAY_CUSTOM_TIME"
        ? {
            plannedStartAt: `${nextDateStr}T${customStartTime}:00${offset}`,
            plannedEndAt: `${nextDateStr}T${customEndTime}:00${offset}`,
          }
        : undefined;

    const parsed = missSessionRequestSchema.safeParse({
      strategy: selectedStrategy,
      ...(customPeriod ?? {}),
    });
    if (!parsed.success) {
      setValidationError(
        parsed.error.issues[0]?.message ??
          "Selecione uma estratégia antes de confirmar."
      );
      return;
    }

    if (customPeriod) {
      await onConfirm(session.id, parsed.data.strategy, customPeriod);
    } else {
      await onConfirm(session.id, parsed.data.strategy);
    }
  }

  return (
    <div
      className="fixed inset-0 z-50 flex items-end justify-center bg-slate-950/55 p-0 sm:items-center sm:p-4"
      role="dialog"
      aria-modal="true"
      aria-labelledby="missed-session-modal-title"
    >
      <div className="w-full max-w-lg max-h-[92vh] overflow-y-auto rounded-t-2xl border border-outline bg-surface p-5 sm:p-6 shadow-elevated sm:rounded-2xl flex flex-col gap-5">
        {/* Mobile Sheet Drag Handle */}
        <div
          className="mx-auto h-1.5 w-12 rounded-full bg-outline-strong sm:hidden"
          aria-hidden="true"
        />

        {/* Header (Modal B: Reagendamento de Ciclo) */}
        <header className="flex items-start justify-between gap-3 border-b border-outline pb-4">
          <div className="flex flex-col gap-1 min-w-0">
            <span className="inline-flex items-center gap-1.5 text-xs font-semibold text-warning-on-container">
              <CalendarClock className="w-3.5 h-3.5" aria-hidden="true" />
              <span>Reagendamento de Ciclo · {session.scheduleName}</span>
            </span>
            <h2
              id="missed-session-modal-title"
              className="text-lg font-semibold text-on-surface leading-snug"
            >
              Dia Não Concluído — Como deseja ajustar o ciclo?
            </h2>
            <p className="text-sm text-muted">
              <span className="font-medium text-on-surface-subtle">
                {session.subject} — {session.topicTitle}
              </span>{" "}
              <span className="font-mono text-xs tabular-nums">
                ({formatDatePtBr(session.scheduledDate, timezone)} ·{" "}
                {timeRange.label})
              </span>
            </p>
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

        <form
          onSubmit={handleSubmit}
          className="flex flex-col gap-4"
          noValidate
        >
          <fieldset className="flex flex-col gap-3">
            <legend className="sr-only">
              Escolha a estratégia determinística de ajuste do ciclo
            </legend>

            {STRATEGY_OPTIONS.map((option) => {
              const isSelected = selectedStrategy === option.value;
              const Icon = option.icon;

              return (
                <label
                  key={option.value}
                  data-testid={`strategy-option-${option.value}`}
                  className={`flex items-start gap-3 p-4 rounded-xl cursor-pointer transition-colors duration-100 ${
                    isSelected
                      ? "border-2 border-primary bg-primary-container"
                      : "border border-outline bg-surface hover:border-primary/70 hover:bg-surface-subtle/40"
                  }`}
                >
                  <input
                    type="radio"
                    name="reschedule-strategy"
                    value={option.value}
                    checked={isSelected}
                    onChange={() => handleSelectStrategy(option.value)}
                    disabled={submitting}
                    className="mt-1 h-4 w-4 text-primary border-outline-strong focus:ring-primary shrink-0"
                  />
                  <div className="flex flex-col gap-1 min-w-0 flex-1">
                    <div className="flex flex-wrap items-center gap-2">
                      <Icon
                        className={`w-4 h-4 shrink-0 ${
                          isSelected
                            ? "text-primary-on-container"
                            : "text-primary"
                        }`}
                        aria-hidden="true"
                      />
                      <span
                        className={`text-sm sm:text-base font-semibold leading-snug ${
                          isSelected
                            ? "text-primary-on-container"
                            : "text-on-surface"
                        }`}
                      >
                        {option.title}
                      </span>
                    </div>
                    <p
                      className={`text-xs sm:text-sm leading-relaxed ${
                        isSelected
                          ? "text-primary-on-container/90"
                          : "text-muted"
                      }`}
                    >
                      {option.description}
                    </p>
                  </div>
                </label>
              );
            })}
          </fieldset>

          {/* Custom Time Picker & Non-blocking Conflict Warning for MOVE_NEXT_DAY_CUSTOM_TIME */}
          {selectedStrategy === "MOVE_NEXT_DAY_CUSTOM_TIME" ? (
            <div className="rounded-lg border border-outline bg-surface-subtle p-3.5 space-y-3">
              <div className="text-xs font-medium text-on-surface">
                Horário para {formatDatePtBr(nextDateStr)}
              </div>
              <div className="grid grid-cols-2 gap-3">
                <label className="block text-xs text-on-surface-subtle">
                  Início
                  <input
                    type="time"
                    value={customStartTime}
                    onChange={(e) => setCustomStartTime(e.target.value)}
                    className="mt-1 w-full rounded-md border border-outline bg-surface px-2.5 py-1.5 text-sm text-on-surface"
                  />
                </label>
                <label className="block text-xs text-on-surface-subtle">
                  Fim
                  <input
                    type="time"
                    value={customEndTime}
                    onChange={(e) => setCustomEndTime(e.target.value)}
                    className="mt-1 w-full rounded-md border border-outline bg-surface px-2.5 py-1.5 text-sm text-on-surface"
                  />
                </label>
              </div>
              {(() => {
                const conflicts = nextDaySessions.filter((s) => {
                  const sStart = s.plannedStartAt.slice(11, 16);
                  const sEnd = s.plannedEndAt.slice(11, 16);
                  return customStartTime < sEnd && customEndTime > sStart;
                });
                if (conflicts.length === 0) return null;
                return (
                  <div
                    role="status"
                    className="flex items-start gap-2 rounded-md border border-warning/40 bg-warning-container px-3 py-2 text-xs text-warning-on-container"
                  >
                    <AlertTriangle
                      className="mt-0.5 h-3.5 w-3.5 shrink-0"
                      aria-hidden="true"
                    />
                    <div>
                      <span className="font-medium">
                        Aviso de conflito (não bloqueante):
                      </span>{" "}
                      {conflicts
                        .map(
                          (c) =>
                            `${c.plannedStartAt.slice(11, 16)}–${c.plannedEndAt.slice(11, 16)} (${c.subject} — ${c.topicTitle})`
                        )
                        .join("; ")}
                    </div>
                  </div>
                );
              })()}
            </div>
          ) : null}

          {/* Historical Immutability Guarantee Banner */}
          <div className="rounded-lg border border-outline bg-surface-subtle px-3.5 py-2.5 flex items-start gap-2.5 text-xs text-on-surface-subtle">
            <ShieldCheck
              className="w-4 h-4 text-success shrink-0 mt-0.5"
              aria-hidden="true"
            />
            <span>
              <strong>Histórico imutável preservado:</strong> sessões passadas
              já registradas e os demais cronogramas ativos nunca são alterados
              ou apagados.
            </span>
          </div>

          {/* End-Date Clamping Feedback Notice (unplacedCount / noSlotAvailable) */}
          {limitNotice &&
          ((limitNotice.unplacedCount ?? 0) > 0 ||
            limitNotice.noSlotAvailable) ? (
            <div
              role="status"
              data-testid="missed-session-limit-notice"
              className="flex items-start gap-2 rounded-lg border border-warning/40 bg-warning-container px-3 py-2.5 text-xs text-warning-on-container"
            >
              <AlertTriangle
                className="mt-0.5 h-4 w-4 shrink-0"
                aria-hidden="true"
              />
              <span>
                {limitNotice.noSlotAvailable
                  ? "Não há slot livre disponível até a data fim do cronograma. A sessão foi registrada como não concluída sem alterar os demais dias."
                  : `${limitNotice.unplacedCount} item(ns) excederam a data fim do cronograma e não foram agendados fora do período.`}
              </span>
            </div>
          ) : null}

          {/* Inline Validation / Server Error Alert */}
          {validationError ? (
            <div
              role="alert"
              className="flex items-start gap-2 rounded-lg border border-error/30 bg-error-container px-3 py-2.5 text-xs text-error-on-container"
            >
              <AlertTriangle
                className="mt-0.5 h-4 w-4 shrink-0"
                aria-hidden="true"
              />
              <span>{validationError}</span>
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
              disabled={submitting || !selectedStrategy}
              className="w-full sm:w-auto inline-flex items-center justify-center gap-2 px-5 py-2.5 rounded-lg bg-primary text-primary-foreground text-sm font-medium hover:opacity-90 transition-opacity disabled:opacity-50 disabled:cursor-not-allowed"
            >
              <span>
                {submitting ? "Aplicando..." : "Confirmar Reagendamento"}
              </span>
            </button>
          </footer>
        </form>
      </div>
    </div>
  );
}
