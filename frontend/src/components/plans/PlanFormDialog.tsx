"use client";

import { useEffect, useState } from "react";
import toast from "react-hot-toast";
import { X } from "lucide-react";
import {
  planFormSchema,
  type PlanFormValues,
} from "@/lib/validation/planSchemas";

interface PlanFormDialogProps {
  open: boolean;
  mode: "create" | "edit";
  initialValues?: PlanFormValues;
  submitting: boolean;
  serverError: string | null;
  onClose: () => void;
  onSubmit: (values: PlanFormValues) => Promise<void>;
}

export function PlanFormDialog({
  open,
  mode,
  initialValues,
  submitting,
  serverError,
  onClose,
  onSubmit,
}: PlanFormDialogProps) {
  const [title, setTitle] = useState("");
  const [targetExam, setTargetExam] = useState("");
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});

  useEffect(() => {
    if (open && serverError) toast.error(serverError);
  }, [open, serverError]);

  useEffect(() => {
    if (open) {
      setTitle(initialValues?.title ?? "");
      setTargetExam(initialValues?.targetExam ?? "");
      setFieldErrors({});
    }
  }, [open, initialValues]);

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

  if (!open) return null;

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    const parsed = planFormSchema.safeParse({ title, targetExam });
    if (!parsed.success) {
      const nextErrors: Record<string, string> = {};
      for (const issue of parsed.error.issues) {
        const key = String(issue.path[0] ?? "form");
        if (!nextErrors[key]) nextErrors[key] = issue.message;
      }
      setFieldErrors(nextErrors);
      return;
    }
    setFieldErrors({});
    await onSubmit(parsed.data);
  }

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-labelledby="plan-dialog-title"
      className="fixed inset-0 z-50 flex items-end sm:items-center justify-center bg-slate-950/55 p-0 sm:p-4"
    >
      <div className="w-full sm:max-w-md bg-surface border border-outline rounded-t-2xl sm:rounded-xl shadow-elevated p-5 flex flex-col gap-4">
        <div className="flex items-center justify-between">
          <h2
            id="plan-dialog-title"
            className="text-lg font-semibold text-on-surface"
          >
            {mode === "create"
              ? "Novo Plano de Estudos"
              : "Editar Plano de Estudos"}
          </h2>
          <button
            type="button"
            onClick={onClose}
            aria-label="Fechar"
            className="p-1.5 rounded text-muted hover:text-on-surface hover:bg-surface-subtle"
          >
            <X className="w-4 h-4" aria-hidden="true" />
          </button>
        </div>

        <form
          onSubmit={handleSubmit}
          className="flex flex-col gap-4"
          noValidate
        >
          <div className="flex flex-col gap-1.5">
            <label
              htmlFor="plan-title"
              className="text-xs font-medium text-on-surface-subtle"
            >
              Título do plano
            </label>
            <input
              id="plan-title"
              type="text"
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              placeholder="Ex.: Banco do Brasil — Agente de TI"
              maxLength={160}
              className="w-full px-3 py-2 rounded border border-outline bg-canvas text-sm text-on-surface placeholder:text-muted focus:outline-none focus:border-primary"
            />
            {fieldErrors.title && (
              <span className="text-xs text-error">{fieldErrors.title}</span>
            )}
          </div>

          <div className="flex flex-col gap-1.5">
            <label
              htmlFor="plan-exam"
              className="text-xs font-medium text-on-surface-subtle"
            >
              Concurso / Banca alvo
            </label>
            <input
              id="plan-exam"
              type="text"
              value={targetExam}
              onChange={(e) => setTargetExam(e.target.value)}
              placeholder="Ex.: Cesgranrio, FCC, Cebraspe"
              maxLength={160}
              className="w-full px-3 py-2 rounded border border-outline bg-canvas text-sm text-on-surface placeholder:text-muted focus:outline-none focus:border-primary"
            />
            {fieldErrors.targetExam && (
              <span className="text-xs text-error">
                {fieldErrors.targetExam}
              </span>
            )}
          </div>

          <div className="flex items-center justify-end gap-2 pt-2">
            <button
              type="button"
              onClick={onClose}
              className="px-4 py-2 rounded-full border border-outline text-sm font-medium text-on-surface-subtle hover:bg-surface-subtle"
            >
              Cancelar
            </button>
            <button
              type="submit"
              disabled={submitting}
              className="px-5 py-2 rounded-full bg-primary text-primary-foreground text-sm font-medium hover:opacity-90 disabled:opacity-50"
            >
              {submitting
                ? "Salvando..."
                : mode === "create"
                  ? "Criar Plano"
                  : "Salvar Alterações"}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}
