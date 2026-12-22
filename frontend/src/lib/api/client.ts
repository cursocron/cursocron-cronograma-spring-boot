import type { ProblemDetail } from "./types";

const API_BASE_URL =
  process.env.NEXT_PUBLIC_API_BASE_URL?.replace(/\/$/, "") || "/api/v1";

const SAFE_METHODS = new Set(["GET", "HEAD", "OPTIONS", "TRACE"]);

function getCookie(name: string): string | null {
  if (typeof document === "undefined") return null;
  const match = document.cookie
    .split("; ")
    .find((row) => row.startsWith(`${name}=`));
  return match ? decodeURIComponent(match.split("=")[1]) : null;
}

export class ApiError extends Error {
  readonly status: number;
  readonly code: string;
  readonly problem: ProblemDetail;

  constructor(status: number, problem: ProblemDetail) {
    super(problem.detail || problem.title || `Erro na requisição (${status})`);
    this.name = "ApiError";
    this.status = status;
    this.code = problem.code || "API_ERROR";
    this.problem = problem;
  }

  get isHistoricalProtection(): boolean {
    return this.status === 409 && this.code === "HISTORICAL_DATA_PROTECTED";
  }
}

export interface RequestOptions {
  method?: "GET" | "POST" | "PUT" | "PATCH" | "DELETE";
  body?: unknown;
  query?: Record<string, string | number | boolean | undefined | null>;
  headers?: Record<string, string>;
  signal?: AbortSignal;
}

function buildUrl(
  path: string,
  query?: Record<string, string | number | boolean | undefined | null>
): string {
  const normalizedPath = path.startsWith("/") ? path : `/${path}`;
  const base = `${API_BASE_URL}${normalizedPath}`;
  if (!query) {
    return base;
  }

  const params = new URLSearchParams();
  for (const [key, value] of Object.entries(query)) {
    if (value !== undefined && value !== null && value !== "") {
      params.set(key, String(value));
    }
  }
  const qs = params.toString();
  return qs ? `${base}?${qs}` : base;
}

export async function apiRequest<T>(
  path: string,
  options: RequestOptions = {}
): Promise<T> {
  const { method = "GET", body, query, headers = {}, signal } = options;
  const url = buildUrl(path, query);

  const requestHeaders: Record<string, string> = {
    Accept: "application/json, application/problem+json",
    ...headers,
  };

  if (body !== undefined) {
    requestHeaders["Content-Type"] = "application/json";
  }

  // Se for método mutável, garante que o token CSRF esteja no header
  if (!SAFE_METHODS.has(method.toUpperCase())) {
    let xsrfToken = getCookie("XSRF-TOKEN");

    // The security filter can issue the cookie even if the CSRF endpoint returns 404.
    if (!xsrfToken) {
      const csrfResponse = await fetch(buildUrl("/auth/csrf"), {
        method: "GET",
        credentials: "include",
        cache: "no-store",
        signal,
      });
      xsrfToken = getCookie("XSRF-TOKEN");
      if (!csrfResponse.ok && !(csrfResponse.status === 404 && xsrfToken)) {
        throw new ApiError(csrfResponse.status, {
          status: csrfResponse.status,
          title: "Não foi possível iniciar uma solicitação segura.",
        });
      }
    }

    if (!xsrfToken) {
      throw new ApiError(403, {
        status: 403,
        title: "Não foi possível iniciar uma solicitação segura.",
      });
    }
    requestHeaders["X-XSRF-TOKEN"] = xsrfToken;
  }

  const response = await fetch(url, {
    method,
    headers: requestHeaders,
    body: body !== undefined ? JSON.stringify(body) : undefined,
    signal,
    cache: "no-store",
    credentials: "include", // <-- essencial para enviar/receber cookies
  });

  if (!response.ok) {
    let problem: ProblemDetail = {
      status: response.status,
      title: response.statusText,
      detail: `Falha na comunicação com o servidor (HTTP ${response.status}).`,
    };
    try {
      const parsed = (await response.json()) as ProblemDetail;
      if (parsed && typeof parsed === "object") {
        problem = { ...problem, ...parsed };
      }
    } catch {
      // keep fallback problem detail
    }
    throw new ApiError(response.status, problem);
  }

  if (response.status === 204) {
    return undefined as T;
  }

  const contentType = response.headers.get("content-type") || "";
  if (contentType.includes("application/json")) {
    return (await response.json()) as T;
  }

  return undefined as T;
}
