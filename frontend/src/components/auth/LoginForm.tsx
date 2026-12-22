"use client";

import { FormEvent, useEffect, useState } from "react";
import { useRouter } from "next/navigation";
import { LoaderCircle, Zap } from "lucide-react";
import { ApiError, apiRequest } from "@/lib/api/client";
import type { FieldErrorItem, ProblemDetail } from "@/lib/api/types";
import { useAuth } from "./AuthProvider";

interface LoginFormProps {
  redirectTo?: string | null;
  logoutError?: boolean;
}

interface LoginFieldErrors {
  name?: string;
  email?: string;
  password?: string;
}

type AuthMode = "login" | "register";

function safeRedirectPath(redirectTo?: string | null): string {
  if (!redirectTo) {
    return "/";
  }
  try {
    const target = new URL(redirectTo, window.location.origin);
    return target.origin === window.location.origin
      ? `${target.pathname}${target.search}${target.hash}`
      : "/";
  } catch {
    return "/";
  }
}

function readValidationErrors(problem: ProblemDetail): FieldErrorItem[] {
  const rawErrors = problem.fieldErrors ?? problem.errors;
  if (Array.isArray(rawErrors)) {
    return rawErrors.filter(
      (error): error is FieldErrorItem =>
        typeof error === "object" &&
        error !== null &&
        "field" in error &&
        typeof error.field === "string" &&
        "message" in error &&
        typeof error.message === "string"
    );
  }
  if (!rawErrors || typeof rawErrors !== "object") {
    return [];
  }
  return Object.entries(rawErrors).flatMap(([field, messages]) => {
    const values = Array.isArray(messages) ? messages : [messages];
    return values
      .filter((message): message is string => typeof message === "string")
      .map((message) => ({ field, message }));
  });
}

function getLoginError(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.status === 401) {
      return "Credenciais inválidas.";
    }
    if (error.status === 429) {
      return "Muitas tentativas. Tente novamente em instantes.";
    }
    if (error.status === 400) {
      return "Confira os dados informados.";
    }
    return `Não foi possível entrar. (HTTP ${error.status})`;
  }
  return "Não foi possível conectar. Tente novamente.";
}

function getRegistrationError(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.status === 409) {
      return "Este e-mail já está cadastrado. Entre na sua conta.";
    }
    if (error.status === 400) {
      return "Confira os dados informados.";
    }
    if (error.status === 429) {
      return "Muitas tentativas. Tente novamente em instantes.";
    }
    return `Não foi possível criar sua conta. (HTTP ${error.status})`;
  }
  return "Não foi possível conectar. Tente novamente.";
}

export function LoginForm({ redirectTo, logoutError = false }: LoginFormProps) {
  const router = useRouter();
  const { authError, isAuthenticated, isLoading, login, refresh } = useAuth();
  const [mode, setMode] = useState<AuthMode>("login");
  const [name, setName] = useState("");
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [fieldErrors, setFieldErrors] = useState<LoginFieldErrors>({});
  const [validationMessages, setValidationMessages] = useState<string[]>([]);
  const [formError, setFormError] = useState<string | null>(null);
  const [registrationSuccess, setRegistrationSuccess] = useState(false);
  const [isSubmitting, setIsSubmitting] = useState(false);

  useEffect(() => {
    if (isAuthenticated) {
      router.replace("/");
    }
  }, [isAuthenticated, router]);

  function selectMode(nextMode: AuthMode) {
    setMode(nextMode);
    setFieldErrors({});
    setValidationMessages([]);
    setFormError(null);
    setRegistrationSuccess(false);
  }

  async function handleLoginSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const nextFieldErrors: LoginFieldErrors = {};
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email.trim())) {
      nextFieldErrors.email = "Informe um e-mail válido.";
    }
    if (password.length === 0) {
      nextFieldErrors.password = "Informe sua senha.";
    }
    setFieldErrors(nextFieldErrors);
    setValidationMessages([]);
    setFormError(null);
    setRegistrationSuccess(false);
    if (Object.keys(nextFieldErrors).length > 0) {
      return;
    }

    setIsSubmitting(true);
    try {
      await login({ email: email.trim(), password });
      const currentUser = await refresh();
      if (!currentUser) {
        setFormError("Não foi possível confirmar sua sessão. Tente novamente.");
        return;
      }
      router.replace(safeRedirectPath(redirectTo));
    } catch (error) {
      const message = getLoginError(error);
      setFormError(message);
      if (error instanceof ApiError && error.status === 400) {
        const validationErrors = readValidationErrors(error.problem);
        setValidationMessages(
          validationErrors.map(({ message: item }) => item)
        );
        setFieldErrors(
          validationErrors.reduce<LoginFieldErrors>((result, item) => {
            if (item.field === "email" || item.field === "password") {
              result[item.field] = item.message;
            }
            return result;
          }, {})
        );
      }
    } finally {
      setIsSubmitting(false);
    }
  }

  async function handleRegistrationSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const nextFieldErrors: LoginFieldErrors = {};
    if (name.trim().length === 0) {
      nextFieldErrors.name = "Informe seu nome.";
    } else if (name.trim().length > 255) {
      nextFieldErrors.name = "O nome deve ter no máximo 255 caracteres.";
    }
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email.trim())) {
      nextFieldErrors.email = "Informe um e-mail válido.";
    } else if (email.trim().length > 255) {
      nextFieldErrors.email = "O e-mail deve ter no máximo 255 caracteres.";
    }
    if (password.length < 8) {
      nextFieldErrors.password = "A senha deve ter pelo menos 8 caracteres.";
    } else if (new TextEncoder().encode(password).length > 72) {
      nextFieldErrors.password = "A senha deve ter no máximo 72 bytes.";
    }

    setFieldErrors(nextFieldErrors);
    setValidationMessages([]);
    setFormError(null);
    setRegistrationSuccess(false);
    if (Object.keys(nextFieldErrors).length > 0) {
      return;
    }

    setIsSubmitting(true);
    try {
      await apiRequest<void>("/auth/register", {
        method: "POST",
        body: { name: name.trim(), email: email.trim(), password },
      });
      setMode("login");
      setPassword("");
      setFieldErrors({});
      setRegistrationSuccess(true);
    } catch (error) {
      setFormError(getRegistrationError(error));
      if (error instanceof ApiError && error.status === 400) {
        const validationErrors = readValidationErrors(error.problem);
        setValidationMessages(
          validationErrors.map(({ message: item }) => item)
        );
        setFieldErrors(
          validationErrors.reduce<LoginFieldErrors>((result, item) => {
            if (
              item.field === "name" ||
              item.field === "email" ||
              item.field === "password"
            ) {
              result[item.field] = item.message;
            }
            return result;
          }, {})
        );
      }
    } finally {
      setIsSubmitting(false);
    }
  }

  const disabled = isLoading || isSubmitting || isAuthenticated;

  return (
    <main className="min-h-screen bg-canvas px-4 py-8 sm:px-6">
      <div className="mx-auto flex min-h-[calc(100vh-4rem)] max-w-5xl items-center">
        <section className="grid w-full overflow-hidden rounded-2xl border border-outline bg-surface shadow-elevated md:grid-cols-[1.05fr_0.95fr]">
          <div className="hidden flex-col justify-between bg-primary-container p-10 text-primary-on-container md:flex">
            <div className="flex items-center gap-2.5">
              <span className="flex h-9 w-9 items-center justify-center rounded bg-primary text-primary-foreground">
                <Zap className="h-4 w-4" aria-hidden="true" />
              </span>
              <span className="text-base font-semibold tracking-tight">
                CursoCron
              </span>
            </div>
            <div className="max-w-sm">
              <p className="mb-3 text-sm font-medium text-primary">
                Planejamento de estudos 80/20
              </p>
              <h1 className="text-3xl font-semibold leading-tight tracking-tight">
                Seu próximo avanço começa no bloco principal.
              </h1>
              <p className="mt-4 text-sm leading-6 text-on-surface-subtle">
                Acesse seu cronograma e retome o foco no que mais importa para
                sua preparação.
              </p>
            </div>
            <p className="border-t border-primary/15 pt-4 text-xs text-on-surface-subtle">
              Um passo consistente por vez.
            </p>
          </div>

          <div className="p-6 sm:p-10">
            <div className="mb-8 md:hidden">
              <div className="flex items-center gap-2 text-primary">
                <Zap className="h-5 w-5" aria-hidden="true" />
                <span className="text-base font-semibold text-on-surface">
                  CursoCron
                </span>
              </div>
            </div>
            <div
              role="group"
              aria-label="Acesso à conta"
              className="mb-7 grid grid-cols-2 rounded-lg bg-surface-subtle p-1"
            >
              <button
                type="button"
                aria-pressed={mode === "login"}
                disabled={disabled}
                onClick={() => selectMode("login")}
                className={`rounded-md px-3 py-2 text-sm font-medium transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary disabled:cursor-not-allowed ${
                  mode === "login"
                    ? "bg-surface text-on-surface shadow-sm"
                    : "text-on-surface-subtle hover:text-on-surface"
                }`}
              >
                Login
              </button>
              <button
                type="button"
                aria-pressed={mode === "register"}
                disabled={disabled}
                onClick={() => selectMode("register")}
                className={`rounded-md px-3 py-2 text-sm font-medium transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary disabled:cursor-not-allowed ${
                  mode === "register"
                    ? "bg-surface text-on-surface shadow-sm"
                    : "text-on-surface-subtle hover:text-on-surface"
                }`}
              >
                Cadastro
              </button>
            </div>
            <div className="mb-7">
              <h2 className="text-2xl font-semibold tracking-tight text-on-surface">
                {mode === "login" ? "Entre na sua conta" : "Crie sua conta"}
              </h2>
              <p className="mt-2 text-sm leading-6 text-on-surface-subtle">
                {mode === "login"
                  ? "Continue seu planejamento de estudos."
                  : "Cadastre-se para começar seu planejamento de estudos."}
              </p>
            </div>

            {registrationSuccess && mode === "login" && (
              <div
                role="status"
                className="mb-5 rounded-lg border border-success/30 bg-success-container px-3.5 py-3 text-sm text-success-on-container"
              >
                Conta criada com sucesso. Agora entre com seu e-mail e senha.
              </div>
            )}
            {logoutError && (
              <div
                role="alert"
                className="mb-5 rounded-lg border border-error/30 bg-error-container px-3.5 py-3 text-sm text-error-on-container"
              >
                Não foi possível confirmar o encerramento da sessão. Tente
                novamente.
              </div>
            )}
            {authError && (
              <div
                role="alert"
                className="mb-5 rounded-lg border border-error/30 bg-error-container px-3.5 py-3 text-sm text-error-on-container"
              >
                {authError}
              </div>
            )}
            {formError && (
              <div
                role="alert"
                className="mb-5 rounded-lg border border-error/30 bg-error-container px-3.5 py-3 text-sm text-error-on-container"
              >
                <p>{formError}</p>
                {validationMessages.length > 0 && (
                  <ul className="mt-2 list-inside list-disc space-y-1">
                    {validationMessages.map((message, index) => (
                      <li key={`${message}-${index}`}>{message}</li>
                    ))}
                  </ul>
                )}
              </div>
            )}

            <form
              onSubmit={
                mode === "login" ? handleLoginSubmit : handleRegistrationSubmit
              }
              noValidate
              className="space-y-5"
            >
              {mode === "register" && (
                <div className="space-y-1.5">
                  <label
                    htmlFor="register-name"
                    className="text-sm font-medium text-on-surface"
                  >
                    Nome
                  </label>
                  <input
                    id="register-name"
                    name="name"
                    type="text"
                    autoComplete="name"
                    required
                    value={name}
                    onChange={(event) => setName(event.target.value)}
                    aria-invalid={Boolean(fieldErrors.name)}
                    aria-describedby={
                      fieldErrors.name ? "register-name-error" : undefined
                    }
                    className={`w-full rounded-lg border bg-surface px-3 py-2.5 text-sm text-on-surface outline-none transition-colors placeholder:text-muted focus-visible:ring-2 focus-visible:ring-primary ${
                      fieldErrors.name
                        ? "border-error focus:border-error"
                        : "border-outline focus:border-primary"
                    }`}
                    placeholder="Seu nome"
                  />
                  {fieldErrors.name && (
                    <p
                      id="register-name-error"
                      className="text-xs text-error"
                      role="alert"
                    >
                      {fieldErrors.name}
                    </p>
                  )}
                </div>
              )}

              <div className="space-y-1.5">
                <label
                  htmlFor="login-email"
                  className="text-sm font-medium text-on-surface"
                >
                  E-mail
                </label>
                <input
                  id="login-email"
                  name="email"
                  type="email"
                  autoComplete="email"
                  required
                  value={email}
                  onChange={(event) => setEmail(event.target.value)}
                  aria-invalid={Boolean(fieldErrors.email)}
                  aria-describedby={
                    fieldErrors.email ? "login-email-error" : undefined
                  }
                  className={`w-full rounded-lg border bg-surface px-3 py-2.5 text-sm text-on-surface outline-none transition-colors placeholder:text-muted focus-visible:ring-2 focus-visible:ring-primary ${
                    fieldErrors.email
                      ? "border-error focus:border-error"
                      : "border-outline focus:border-primary"
                  }`}
                  placeholder="voce@exemplo.com"
                />
                {fieldErrors.email && (
                  <p
                    id="login-email-error"
                    className="text-xs text-error"
                    role="alert"
                  >
                    {fieldErrors.email}
                  </p>
                )}
              </div>

              <div className="space-y-1.5">
                <label
                  htmlFor="login-password"
                  className="text-sm font-medium text-on-surface"
                >
                  Senha
                </label>
                <input
                  id="login-password"
                  name="password"
                  type="password"
                  autoComplete={
                    mode === "login" ? "current-password" : "new-password"
                  }
                  required
                  value={password}
                  onChange={(event) => setPassword(event.target.value)}
                  aria-invalid={Boolean(fieldErrors.password)}
                  aria-describedby={
                    fieldErrors.password ? "login-password-error" : undefined
                  }
                  className={`w-full rounded-lg border bg-surface px-3 py-2.5 text-sm text-on-surface outline-none transition-colors placeholder:text-muted focus-visible:ring-2 focus-visible:ring-primary ${
                    fieldErrors.password
                      ? "border-error focus:border-error"
                      : "border-outline focus:border-primary"
                  }`}
                  placeholder="Sua senha"
                />
                {fieldErrors.password && (
                  <p
                    id="login-password-error"
                    className="text-xs text-error"
                    role="alert"
                  >
                    {fieldErrors.password}
                  </p>
                )}
              </div>

              <button
                type="submit"
                disabled={disabled}
                className="inline-flex w-full items-center justify-center gap-2 rounded-lg bg-primary px-4 py-2.5 text-sm font-medium text-primary-foreground transition-opacity hover:opacity-90 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary focus-visible:ring-offset-2 disabled:cursor-not-allowed disabled:opacity-60"
              >
                {isLoading || isSubmitting ? (
                  <>
                    <LoaderCircle
                      className="h-4 w-4 animate-spin"
                      aria-hidden="true"
                    />
                    <span>
                      {isLoading
                        ? "Verificando sessão..."
                        : mode === "login"
                          ? "Entrando..."
                          : "Criando conta..."}
                    </span>
                  </>
                ) : mode === "login" ? (
                  "Entrar"
                ) : (
                  "Criar conta"
                )}
              </button>
            </form>
          </div>
        </section>
      </div>
    </main>
  );
}
