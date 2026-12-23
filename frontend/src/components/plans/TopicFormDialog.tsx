"use client";

import { useEffect, useState } from "react";
import toast from "react-hot-toast";
import { X } from "lucide-react";
import type {
  ParetoBlock,
  StudyTopicResponse,
  TopicPriority,
  TopicStatus,
} from "@/lib/api/types";
import {
  createTopicFormSchema,
  updateTopicFormSchema,
} from "@/lib/validation/planSchemas";

export interface TopicDialogSubmitPayload {
  block: ParetoBlock;
  subject: string;
  title: string;
  priority: TopicPriority;
  recommendedAction: string;
  questionGoal: number;
  displayOrder?: number;
  status?: TopicStatus;
}

interface TopicFormDialogProps {
  open: boolean;
  mode: "create" | "edit";
  defaultBlock: ParetoBlock;
  editingTopic: StudyTopicResponse | null;
  submitting: boolean;
  serverError: string | null;
  onClose: () => void;
  onSubmit: (payload: TopicDialogSubmitPayload) => Promise<void>;
}

export function TopicFormDialog({
  open,
  mode,
  defaultBlock,
  editingTopic,
  submitting,
  serverError,
  onClose,
  onSubmit,
}: TopicFormDialogProps) {
  const [block, setBlock] = useState<ParetoBlock>(defaultBlock);
  const [subject, setSubject] = useState("");
  const [title, setTitle] = useState("");
  const [priority, setPriority] = useState<TopicPriority>("ALTA");
  const [recommendedAction, setRecommendedAction] = useState("");
  const [questionGoal, setQuestionGoal] = useState("100");
  const [status, setStatus] = useState<TopicStatus>("NAO_INICIADO");
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});

  useEffect(() => {
    if (open && serverError) toast.error(serverError);
  }, [open, serverError]);

  useEffect(() => {
    if (!open) return;
    if (mode === "edit" && editingTopic) {
      setBlock(editingTopic.block);
      setSubject(editingTopic.subject);
      setTitle(editingTopic.title);
      setPriority(editingTopic.priority);
      setRecommendedAction(editingTopic.recommendedAction);
      setQuestionGoal(String(editingTopic.questionGoal));
      setStatus(editingTopic.status);
    } else {
      setBlock(defaultBlock);
      setSubject("");
      setTitle("");
      setPriority(defaultBlock === "PRINCIPAL" ? "ALTA" : "BAIXA");
      setRecommendedAction("");
      setQuestionGoal(defaultBlock === "PRINCIPAL" ? "100" : "20");
      setStatus("NAO_INICIADO");
    }
    setFieldErrors({});
  }, [open, mode, defaultBlock, editingTopic]);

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

    if (mode === "edit" && editingTopic) {
      const parsed = updateTopicFormSchema.safeParse({
        block,
        subject,
        title,
        priority,
        recommendedAction,
        questionGoal,
        displayOrder: editingTopic.displayOrder,
        status,
      });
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
      return;
    }

    const parsed = createTopicFormSchema.safeParse({
      block,
      subject,
      title,
      priority,
      recommendedAction,
      questionGoal,
    });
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
      aria-labelledby="topic-dialog-title"
      className="fixed inset-0 z-50 flex items-end sm:items-center justify-center bg-slate-950/55 p-0 sm:p-4"
    >
      <div className="w-full sm:max-w-lg max-h-[92vh] overflow-y-auto bg-surface border border-outline rounded-t-2xl sm:rounded-xl shadow-elevated p-5 flex flex-col gap-4">
        <div className="flex items-center justify-between">
          <h2
            id="topic-dialog-title"
            className="text-lg font-semibold text-on-surface"
          >
            {mode === "create" ? "Novo Tópico de Estudo" : "Editar Tópico"}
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
          {/* Pareto Block Selector */}
          <div className="flex flex-col gap-1.5">
            <span className="text-xs font-medium text-on-surface-subtle">
              Bloco Pareto 80/20
            </span>
            <div
              role="group"
              aria-label="Bloco Pareto 80/20"
              className="grid grid-cols-2 gap-2"
            >
              <button
                type="button"
                aria-pressed={block === "PRINCIPAL"}
                onClick={() => setBlock("PRINCIPAL")}
                className={`px-3 py-2.5 rounded border text-left transition-colors ${
                  block === "PRINCIPAL"
                    ? "border-primary bg-primary-container text-primary-on-container"
                    : "border-outline bg-canvas text-on-surface-subtle hover:bg-surface-subtle"
                }`}
              >
                <span className="block text-xs font-semibold">
                  Bloco Principal (80/20)
                </span>
                <span className="block text-[11px] opacity-80">
                  Alto impacto e foco do ciclo
                </span>
              </button>
              <button
                type="button"
                aria-pressed={block === "BAIXO_RISCO"}
                onClick={() => setBlock("BAIXO_RISCO")}
                className={`px-3 py-2.5 rounded border text-left transition-colors ${
                  block === "BAIXO_RISCO"
                    ? "border-outline-strong bg-surface-subtle text-on-surface"
                    : "border-outline bg-canvas text-muted hover:bg-surface-subtle"
                }`}
              >
                <span className="block text-xs font-semibold">Baixo Risco</span>
                <span className="block text-[11px] opacity-80">
                  Consulta pontual / acessório
                </span>
              </button>
            </div>
          </div>

          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
            <div className="flex flex-col gap-1.5">
              <label
                htmlFor="topic-subject"
                className="text-xs font-medium text-on-surface-subtle"
              >
                Matéria
              </label>
              <input
                id="topic-subject"
                type="text"
                value={subject}
                onChange={(e) => setSubject(e.target.value)}
                placeholder="Ex.: Direito Administrativo"
                maxLength={120}
                className="w-full px-3 py-2 rounded border border-outline bg-canvas text-sm text-on-surface focus:outline-none focus:border-primary"
              />
              {fieldErrors.subject && (
                <span className="text-xs text-error">
                  {fieldErrors.subject}
                </span>
              )}
            </div>

            <div className="flex flex-col gap-1.5">
              <label
                htmlFor="topic-priority"
                className="text-xs font-medium text-on-surface-subtle"
              >
                Prioridade
              </label>
              <select
                id="topic-priority"
                value={priority}
                onChange={(e) => setPriority(e.target.value as TopicPriority)}
                className="w-full px-3 py-2 rounded border border-outline bg-canvas text-sm text-on-surface focus:outline-none focus:border-primary"
              >
                <option value="ALTA">Alta</option>
                <option value="MEDIA">Média</option>
                <option value="BAIXA">Baixa</option>
              </select>
            </div>
          </div>

          <div className="flex flex-col gap-1.5">
            <label
              htmlFor="topic-title"
              className="text-xs font-medium text-on-surface-subtle"
            >
              Assunto / Tópico
            </label>
            <input
              id="topic-title"
              type="text"
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              placeholder="Ex.: Atos Administrativos — atributos e extinção"
              maxLength={240}
              className="w-full px-3 py-2 rounded border border-outline bg-canvas text-sm text-on-surface focus:outline-none focus:border-primary"
            />
            {fieldErrors.title && (
              <span className="text-xs text-error">{fieldErrors.title}</span>
            )}
          </div>

          <div className="flex flex-col gap-1.5">
            <label
              htmlFor="topic-action"
              className="text-xs font-medium text-on-surface-subtle"
            >
              Ação Recomendada para o Perfil
            </label>
            <textarea
              id="topic-action"
              rows={2}
              value={recommendedAction}
              onChange={(e) => setRecommendedAction(e.target.value)}
              placeholder="Ex.: Resolver bateria de 25 questões da banca e revisar caderno de erros"
              className="w-full px-3 py-2 rounded border border-outline bg-canvas text-sm text-on-surface focus:outline-none focus:border-primary resize-y"
            />
            {fieldErrors.recommendedAction && (
              <span className="text-xs text-error">
                {fieldErrors.recommendedAction}
              </span>
            )}
          </div>

          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
            <div className="flex flex-col gap-1.5">
              <label
                htmlFor="topic-goal"
                className="text-xs font-medium text-on-surface-subtle"
              >
                Meta de Questões
              </label>
              <input
                id="topic-goal"
                type="number"
                min={0}
                step={1}
                value={questionGoal}
                onChange={(e) => setQuestionGoal(e.target.value)}
                className="w-full px-3 py-2 rounded border border-outline bg-canvas text-sm text-on-surface tabular-nums focus:outline-none focus:border-primary"
              />
              {fieldErrors.questionGoal && (
                <span className="text-xs text-error">
                  {fieldErrors.questionGoal}
                </span>
              )}
            </div>

            {mode === "edit" && (
              <div className="flex flex-col gap-1.5">
                <label
                  htmlFor="topic-status"
                  className="text-xs font-medium text-on-surface-subtle"
                >
                  Status do Tópico
                </label>
                <select
                  id="topic-status"
                  value={status}
                  onChange={(e) => setStatus(e.target.value as TopicStatus)}
                  className="w-full px-3 py-2 rounded border border-outline bg-canvas text-sm text-on-surface focus:outline-none focus:border-primary"
                >
                  <option value="NAO_INICIADO">Não iniciado</option>
                  <option value="EM_ANDAMENTO">Em andamento</option>
                  <option value="DOMINADO">Dominado</option>
                </select>
              </div>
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
                  ? "Adicionar Tópico"
                  : "Salvar Tópico"}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}
