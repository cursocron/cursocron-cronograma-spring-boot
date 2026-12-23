import { describe, expect, it, vi } from "vitest";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { Toaster } from "react-hot-toast";
import { ApiError, apiRequest } from "@/lib/api/client";
import { AuthProvider } from "@/components/auth/AuthProvider";
import { LoginForm } from "@/components/auth/LoginForm";

const { replace } = vi.hoisted(() => ({ replace: vi.fn() }));

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace }),
}));

vi.mock("@/lib/api/client", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/lib/api/client")>();
  return { ...actual, apiRequest: vi.fn() };
});

const apiRequestMock = vi.mocked(apiRequest);

const authenticatedUser = {
  id: "user-1",
  name: "Ana",
  email: "ana@example.com",
  roles: ["USER"],
};

function renderLogin(redirectTo?: string) {
  return render(
    <>
      <Toaster />
      <AuthProvider>
        <LoginForm redirectTo={redirectTo} />
      </AuthProvider>
    </>
  );
}

async function enterCredentials() {
  const interaction = userEvent.setup();
  await waitFor(() =>
    expect(screen.getByRole("button", { name: "Entrar" })).toBeEnabled()
  );
  await interaction.type(screen.getByLabelText("E-mail"), "ana@example.com");
  await interaction.type(screen.getByLabelText("Senha"), "secret");
  await interaction.click(screen.getByRole("button", { name: "Entrar" }));
}

describe("LoginForm", () => {
  it("registers a user and switches back to login with success guidance", async () => {
    apiRequestMock.mockImplementation(async <T,>(path: string) => {
      if (path === "/auth/me") {
        throw new ApiError(401, { status: 401 });
      }
      if (path === "/auth/register") {
        return undefined as T;
      }
      throw new Error(`Unexpected request: ${path}`);
    });

    renderLogin();
    const interaction = userEvent.setup();
    const registerTab = await screen.findByRole("button", { name: "Cadastro" });
    await waitFor(() => expect(registerTab).toBeEnabled());
    apiRequestMock.mockClear();
    await interaction.click(registerTab);
    await interaction.type(screen.getByLabelText("Nome"), "Ana Silva");
    await interaction.type(screen.getByLabelText("E-mail"), "ana@example.com");
    await interaction.type(screen.getByLabelText("Senha"), "password123");
    await interaction.click(
      screen.getByRole("button", { name: "Criar conta" })
    );

    expect(
      await screen.findByText(
        "Conta criada com sucesso. Agora entre com seu e-mail e senha."
      )
    ).toBeInTheDocument();
    expect(
      screen.getByRole("heading", { name: "Entre na sua conta" })
    ).toBeInTheDocument();
    expect(screen.getByLabelText("E-mail")).toHaveValue("ana@example.com");
    expect(apiRequestMock).toHaveBeenCalledWith(
      "/auth/register",
      expect.objectContaining({
        method: "POST",
        body: {
          name: "Ana Silva",
          email: "ana@example.com",
          password: "password123",
        },
      })
    );
  });

  it("validates registration fields before sending the request", async () => {
    apiRequestMock.mockImplementation(async <T,>(path: string) => {
      if (path === "/auth/me") {
        throw new ApiError(401, { status: 401 });
      }
      return undefined as T;
    });

    renderLogin();
    const interaction = userEvent.setup();
    const registerTab = await screen.findByRole("button", { name: "Cadastro" });
    await waitFor(() => expect(registerTab).toBeEnabled());
    apiRequestMock.mockClear();
    await interaction.click(registerTab);
    await interaction.type(screen.getByLabelText("Nome"), "Ana Silva");
    await interaction.type(screen.getByLabelText("E-mail"), "ana@example.com");
    await interaction.type(screen.getByLabelText("Senha"), "short");
    await interaction.click(
      screen.getByRole("button", { name: "Criar conta" })
    );

    expect(
      screen.getByText("A senha deve ter pelo menos 8 caracteres.")
    ).toBeInTheDocument();
    expect(apiRequestMock).not.toHaveBeenCalledWith(
      "/auth/register",
      expect.anything()
    );
  });

  it("logs in, refreshes the session, and redirects to the requested local route", async () => {
    let meCalls = 0;
    apiRequestMock.mockImplementation(async <T,>(path: string) => {
      if (path === "/auth/me") {
        meCalls += 1;
        if (meCalls === 1) {
          throw new ApiError(401, { status: 401 });
        }
        return authenticatedUser as T;
      }
      if (path === "/auth/login") {
        return undefined as T;
      }
      throw new Error(`Unexpected request: ${path}`);
    });

    renderLogin("/plans?view=active");
    await enterCredentials();

    await waitFor(() =>
      expect(replace).toHaveBeenCalledWith("/plans?view=active")
    );
    expect(apiRequestMock).toHaveBeenCalledWith(
      "/auth/login",
      expect.objectContaining({
        method: "POST",
        body: { email: "ana@example.com", password: "secret" },
      })
    );
  });

  it("shows the friendly invalid-credentials message for HTTP 401", async () => {
    apiRequestMock.mockImplementation(async (path: string) => {
      if (path === "/auth/me") {
        throw new ApiError(401, { status: 401 });
      }
      if (path === "/auth/login") {
        throw new ApiError(401, {
          status: 401,
          detail: "Internal authentication detail must not be exposed",
        });
      }
      throw new Error(`Unexpected request: ${path}`);
    });

    renderLogin();
    await enterCredentials();

    expect(
      await screen.findByText("Credenciais inválidas.")
    ).toBeInTheDocument();
    expect(
      screen.queryByText("Internal authentication detail")
    ).not.toBeInTheDocument();
  });

  it("rejects an external redirect target", async () => {
    let meCalls = 0;
    apiRequestMock.mockImplementation(async <T,>(path: string) => {
      if (path === "/auth/me") {
        meCalls += 1;
        if (meCalls === 1) {
          throw new ApiError(401, { status: 401 });
        }
        return authenticatedUser as T;
      }
      if (path === "/auth/login") {
        return undefined as T;
      }
      throw new Error(`Unexpected request: ${path}`);
    });

    renderLogin("https://example.com");
    await enterCredentials();
    await waitFor(() => expect(replace).toHaveBeenCalledWith("/"));
  });
});
