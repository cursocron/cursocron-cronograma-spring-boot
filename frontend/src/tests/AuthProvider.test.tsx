import { describe, expect, it, vi } from "vitest";
import { render, screen } from "@testing-library/react";
import { ApiError, apiRequest } from "@/lib/api/client";
import { AuthProvider, useAuth } from "@/components/auth/AuthProvider";

vi.mock("@/lib/api/client", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/lib/api/client")>();
  return { ...actual, apiRequest: vi.fn() };
});

const apiRequestMock = vi.mocked(apiRequest);

const user = {
  id: "user-1",
  name: "Ana",
  email: "ana@example.com",
  roles: ["USER"],
};

function AuthState() {
  const { user: currentUser, isAuthenticated } = useAuth();
  return (
    <div>
      <span>{currentUser?.email ?? "anonymous"}</span>
      <span>{isAuthenticated ? "authenticated" : "not authenticated"}</span>
    </div>
  );
}

describe("AuthProvider", () => {
  it("hydrates the current user from /auth/me", async () => {
    apiRequestMock.mockImplementation(async <T,>(path: string) => {
      if (path === "/auth/me") {
        return user as T;
      }
      throw new Error(`Unexpected request: ${path}`);
    });

    render(
      <AuthProvider>
        <AuthState />
      </AuthProvider>
    );

    expect(await screen.findByText("ana@example.com")).toBeInTheDocument();
    expect(screen.getByText("authenticated")).toBeInTheDocument();
    expect(apiRequestMock).toHaveBeenCalledWith(
      "/auth/me",
      expect.objectContaining({ signal: expect.any(AbortSignal) })
    );
  });

  it("treats unauthorized /auth/me responses as an anonymous session", async () => {
    apiRequestMock.mockRejectedValue(
      new ApiError(401, { status: 401, title: "Unauthorized" })
    );

    render(
      <AuthProvider>
        <AuthState />
      </AuthProvider>
    );

    expect(await screen.findByText("anonymous")).toBeInTheDocument();
    expect(screen.getByText("not authenticated")).toBeInTheDocument();
  });
});
