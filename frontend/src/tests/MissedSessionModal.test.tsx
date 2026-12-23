import { describe, expect, it, vi } from "vitest";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { Toaster } from "react-hot-toast";
import { MissedSessionModal } from "@/components/today/MissedSessionModal";
import type { ScheduledSessionResponse } from "@/lib/api/types";
import { missSessionRequestSchema } from "@/lib/validation/executionSchemas";

function buildSession(
  overrides: Partial<ScheduledSessionResponse> = {}
): ScheduledSessionResponse {
  const start = new Date(2026, 11, 15, 19, 0, 0);
  const end = new Date(2026, 11, 15, 20, 30, 0);

  return {
    id: "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb",
    planId: "11111111-1111-1111-1111-111111111111",
    scheduleId: "22222222-2222-2222-2222-222222222222",
    scheduleName: "Turno Noturno — Núcleo 80/20",
    topicId: "33333333-3333-3333-3333-333333333333",
    subject: "Direito Administrativo",
    topicTitle: "Atos Administrativos",
    block: "PRINCIPAL",
    priority: "ALTA",
    recommendedAction: "Resolver 30 questões FCC + revisão",
    topicStatus: "EM_ANDAMENTO",
    questionGoal: 120,
    topicQuestionsDone: 30,
    topicQuestionsCorrect: 24,
    topicAccuracyPercent: 80,
    scheduledDate: "2026-12-15",
    plannedStartAt: start.toISOString(),
    plannedEndAt: end.toISOString(),
    cycleRound: 1,
    isReabsorbed: false,
    status: "PENDENTE",
    hasTimeConflict: false,
    conflictingSessionIds: [],
    recentExecutions: [],
    ...overrides,
  };
}

describe("MissedSessionModal", () => {
  it("renders only the available strategy options with clear explanations, history guarantee, and blocks confirmation until one is selected", async () => {
    const user = userEvent.setup();
    const onConfirm = vi.fn().mockResolvedValue(undefined);
    const onClose = vi.fn();
    const session = buildSession();

    render(
      <MissedSessionModal
        open={true}
        session={session}
        submitting={false}
        serverError={null}
        onClose={onClose}
        onConfirm={onConfirm}
      />
    );

    expect(
      screen.getByRole("heading", {
        name: /Dia Não Concluído — Como deseja ajustar o ciclo\?/i,
      })
    ).toBeInTheDocument();

    // The available options explain their impact on the pending schedule.
    expect(screen.getByText("Empurrar fila (+1 dia)")).toBeInTheDocument();
    expect(
      screen.getByText(/desloca toda a previsão futura pendente em cascata/i)
    ).toBeInTheDocument();

    expect(screen.getByText("Manter como está")).toBeInTheDocument();
    expect(
      screen.getByText(/mantém toda a agenda futura completamente intacta/i)
    ).toBeInTheDocument();
    expect(
      screen.queryByText("Reabsorver no ciclo (Fila Circular)")
    ).not.toBeInTheDocument();
    expect(
      missSessionRequestSchema.safeParse({
        strategy: "REABSORB_CIRCULAR",
      }).success
    ).toBe(false);

    // Historical immutability notice
    expect(
      screen.getByText(/Histórico imutável preservado:/i)
    ).toBeInTheDocument();

    // Confirmation button is blocked when no strategy is selected
    const confirmBtn = screen.getByRole("button", {
      name: /Confirmar Reagendamento/i,
    });
    expect(confirmBtn).toBeDisabled();

    await user.click(confirmBtn);
    expect(onConfirm).not.toHaveBeenCalled();
  });

  it("dispatches PUSH_QUEUE when selected and confirmed", async () => {
    const user = userEvent.setup();
    const onConfirm = vi.fn().mockResolvedValue(undefined);
    const session = buildSession();

    render(
      <MissedSessionModal
        open={true}
        session={session}
        submitting={false}
        serverError={null}
        onClose={vi.fn()}
        onConfirm={onConfirm}
      />
    );

    await user.click(screen.getByTestId("strategy-option-PUSH_QUEUE"));
    const confirmBtn = screen.getByRole("button", {
      name: /Confirmar Reagendamento/i,
    });
    expect(confirmBtn).toBeEnabled();

    await user.click(confirmBtn);

    expect(onConfirm).toHaveBeenCalledTimes(1);
    expect(onConfirm).toHaveBeenCalledWith(session.id, "PUSH_QUEUE");
  });

  it("dispatches KEEP_AS_IS and displays server errors as toasts", async () => {
    const user = userEvent.setup();
    const onConfirm = vi.fn().mockResolvedValue(undefined);
    const session = buildSession();

    render(
      <>
        <Toaster />
        <MissedSessionModal
          open={true}
          session={session}
          submitting={false}
          serverError="Sessão já encerrada."
          onClose={vi.fn()}
          onConfirm={onConfirm}
        />
      </>
    );

    expect(await screen.findByText("Sessão já encerrada.")).toBeInTheDocument();

    await user.click(screen.getByTestId("strategy-option-KEEP_AS_IS"));
    await user.click(
      screen.getByRole("button", { name: /Confirmar Reagendamento/i })
    );

    expect(onConfirm).toHaveBeenCalledTimes(1);
    expect(onConfirm).toHaveBeenCalledWith(session.id, "KEEP_AS_IS");
  });

  it("displays endDate clamping notices for unplacedCount and noSlotAvailable", () => {
    const session = buildSession();

    const { rerender } = render(
      <MissedSessionModal
        open={true}
        session={session}
        submitting={false}
        serverError={null}
        limitNotice={{ unplacedCount: 2, noSlotAvailable: false }}
        onClose={vi.fn()}
        onConfirm={vi.fn()}
      />
    );

    expect(screen.getByTestId("missed-session-limit-notice")).toHaveTextContent(
      /2 item\(ns\) excederam a data fim do cronograma/i
    );

    rerender(
      <MissedSessionModal
        open={true}
        session={session}
        submitting={false}
        serverError={null}
        limitNotice={{ unplacedCount: 0, noSlotAvailable: true }}
        onClose={vi.fn()}
        onConfirm={vi.fn()}
      />
    );

    expect(screen.getByTestId("missed-session-limit-notice")).toHaveTextContent(
      /Não há slot livre disponível até a data fim do cronograma/i
    );
  });
});
