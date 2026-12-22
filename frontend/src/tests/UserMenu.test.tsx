import { describe, expect, it, vi } from "vitest";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { apiRequest } from "@/lib/api/client";
import { AuthProvider } from "@/components/auth/AuthProvider";
import { UserMenu } from "@/components/auth/UserMenu";

const { replace } = vi.hoisted(() => ({ replace: vi.fn() }));

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace }),
}));

vi.mock("@/lib/api/client", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/lib/api/client")>();
  return { ...actual, apiRequest: vi.fn() };
});

const apiRequestMock = vi.mocked(apiRequest);

const user = {
  id: "user-1",
  name: "Ana",
  email: "ana@example.com",
};

describe("UserMenu", () => {
  it("clears the user and redirects to login after a successful logout", async () => {
    apiRequestMock.mockImplementation(async <T,>(path: string) => {
      if (path === "/auth/me") {
        return user as T;
      }
      if (path === "/auth/logout") {
        return undefined as T;
      }
      throw new Error(`Unexpected request: ${path}`);
    });

    const interaction = userEvent.setup();
    render(
      <AuthProvider>
        <UserMenu />
        <span>{/* user email is supplied by the menu */}</span>
      </AuthProvider>
    );

    expect(await screen.findByText("ana@example.com")).toBeInTheDocument();
    await interaction.click(screen.getByRole("button", { name: "Sair" }));

    await waitFor(() => expect(replace).toHaveBeenCalledWith("/login"));
    expect(screen.queryByText("ana@example.com")).not.toBeInTheDocument();
    expect(apiRequestMock).toHaveBeenCalledWith(
      "/auth/logout",
      expect.objectContaining({ method: "POST" })
    );
  });
});
