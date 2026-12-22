import { describe, expect, it, vi } from "vitest";
import { render, screen, waitFor } from "@testing-library/react";
import { ApiError, apiRequest } from "@/lib/api/client";
import { AuthProvider } from "@/components/auth/AuthProvider";
import { RequireAuth } from "@/components/auth/RequireAuth";

const { replace } = vi.hoisted(() => ({ replace: vi.fn() }));

vi.mock("next/navigation", () => ({
  usePathname: () => "/plans",
  useRouter: () => ({ replace }),
}));

vi.mock("@/lib/api/client", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/lib/api/client")>();
  return { ...actual, apiRequest: vi.fn() };
});

const apiRequestMock = vi.mocked(apiRequest);

describe("RequireAuth", () => {
  it("redirects an anonymous visitor to login with the current route", async () => {
    window.history.replaceState({}, "", "/plans?tab=active");
    apiRequestMock.mockRejectedValue(
      new ApiError(403, { status: 403, title: "Forbidden" })
    );

    render(
      <AuthProvider>
        <RequireAuth>
          <p>Conteúdo protegido</p>
        </RequireAuth>
      </AuthProvider>
    );

    expect(screen.getByRole("status")).toBeInTheDocument();
    await waitFor(() =>
      expect(replace).toHaveBeenCalledWith(
        "/login?redirect=%2Fplans%3Ftab%3Dactive"
      )
    );
    expect(screen.queryByText("Conteúdo protegido")).not.toBeInTheDocument();
  });
});
