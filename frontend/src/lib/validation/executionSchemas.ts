import { z } from "zod";

const HH_MM_REGEX = /^([01]\d|2[0-3]):[0-5]\d$/;
const ISO_DATE_REGEX = /^\d{4}-\d{2}-\d{2}$/;

export const resultingCheckInTopicStatusSchema = z.enum([
  "EM_ANDAMENTO",
  "DOMINADO",
]);

export const completeSessionFormSchema = z
  .object({
    startDate: z
      .string()
      .regex(ISO_DATE_REGEX, "Informe a data efetiva de início válida."),
    startTime: z
      .string()
      .regex(HH_MM_REGEX, "Informe a hora efetiva de início (HH:mm)."),
    endDate: z
      .string()
      .regex(ISO_DATE_REGEX, "Informe a data efetiva de fim válida."),
    endTime: z
      .string()
      .regex(HH_MM_REGEX, "Informe a hora efetiva de fim (HH:mm)."),
    questionsDone: z.coerce
      .number({ invalid_type_error: "Informe um número inteiro." })
      .int("Informe um número inteiro.")
      .min(0, "Questões feitas deve ser maior ou igual a zero."),
    questionsCorrect: z.coerce
      .number({ invalid_type_error: "Informe um número inteiro." })
      .int("Informe um número inteiro.")
      .min(0, "Questões certas deve ser maior ou igual a zero."),
    resultingTopicStatus: resultingCheckInTopicStatusSchema,
  })
  .superRefine((val, ctx) => {
    const start = new Date(`${val.startDate}T${val.startTime}:00`);
    const end = new Date(`${val.endDate}T${val.endTime}:00`);
    if (
      Number.isNaN(start.getTime()) ||
      Number.isNaN(end.getTime()) ||
      end.getTime() <= start.getTime()
    ) {
      ctx.addIssue({
        code: z.ZodIssueCode.custom,
        path: ["endTime"],
        message: "A data/hora de fim deve ser posterior à data/hora de início.",
      });
    }

    if (val.questionsCorrect > val.questionsDone) {
      ctx.addIssue({
        code: z.ZodIssueCode.custom,
        path: ["questionsCorrect"],
        message: "Os acertos não podem exceder as questões feitas.",
      });
    }
  });

export type CompleteSessionFormValues = z.infer<
  typeof completeSessionFormSchema
>;

export const punctualCheckInFormSchema = completeSessionFormSchema;

export type PunctualCheckInFormValues = CompleteSessionFormValues;

export const rescheduleStrategySchema = z.enum(
  ["PUSH_QUEUE", "KEEP_AS_IS", "MOVE_NEXT_DAY_CUSTOM_TIME"],
  {
    errorMap: () => ({
      message: "Selecione uma estratégia de reagendamento válida.",
    }),
  }
);

export const missSessionRequestSchema = z
  .object({
    strategy: rescheduleStrategySchema,
    referenceDate: z
      .string()
      .regex(
        ISO_DATE_REGEX,
        "Informe uma data de referência válida (YYYY-MM-DD)."
      )
      .optional(),
    plannedStartAt: z.string().optional(),
    plannedEndAt: z.string().optional(),
  })
  .superRefine((val, ctx) => {
    if (val.strategy === "MOVE_NEXT_DAY_CUSTOM_TIME") {
      if (!val.plannedStartAt || !val.plannedEndAt) {
        ctx.addIssue({
          code: z.ZodIssueCode.custom,
          path: ["plannedStartAt"],
          message:
            "Informe o horário de início e fim para reagendar no próximo dia.",
        });
        return;
      }
      const start = new Date(val.plannedStartAt);
      const end = new Date(val.plannedEndAt);
      if (
        Number.isNaN(start.getTime()) ||
        Number.isNaN(end.getTime()) ||
        end.getTime() <= start.getTime()
      ) {
        ctx.addIssue({
          code: z.ZodIssueCode.custom,
          path: ["plannedEndAt"],
          message: "O horário de fim deve ser posterior ao horário de início.",
        });
      }
    }
  });

export type MissSessionRequestValues = z.infer<typeof missSessionRequestSchema>;

export const updateSessionTimeSchema = z
  .object({
    plannedStartAt: z.string().min(1, "Informe o horário de início."),
    plannedEndAt: z.string().min(1, "Informe o horário de fim."),
  })
  .superRefine((val, ctx) => {
    const start = new Date(val.plannedStartAt);
    const end = new Date(val.plannedEndAt);
    if (
      Number.isNaN(start.getTime()) ||
      Number.isNaN(end.getTime()) ||
      end.getTime() <= start.getTime()
    ) {
      ctx.addIssue({
        code: z.ZodIssueCode.custom,
        path: ["plannedEndAt"],
        message: "O horário de fim deve ser posterior ao horário de início.",
      });
    }
  });

export type UpdateSessionTimeValues = z.infer<typeof updateSessionTimeSchema>;
