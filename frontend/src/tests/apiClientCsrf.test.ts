import { afterEach, describe, expect, it, vi } from "vitest";
import { apiRequest } from "@/lib/api/client";

describe("apiRequest CSRF handling", () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    document.cookie = "XSRF-TOKEN=; Max-Age=0; path=/";
  });

  it("uses the current CSRF cookie and requests it from the API base only when missing", async () => {
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockImplementation(async (input) => {
        if (String(input) === "/api/v1/auth/csrf") {
          document.cookie = "XSRF-TOKEN=issued-token; path=/";
          return new Response(null, { status: 404 });
        }
        return new Response(null, { status: 204 });
      });
    vi.stubGlobal("fetch", fetchMock);

    await apiRequest<void>("/auth/login", {
      method: "POST",
      body: { email: "ana@example.com", password: "secret" },
    });

    expect(fetchMock.mock.calls[0]?.[0]).toBe("/api/v1/auth/csrf");
    expect(
      new Headers(fetchMock.mock.calls[1]?.[1]?.headers).get("X-XSRF-TOKEN")
    ).toBe("issued-token");

    document.cookie = "XSRF-TOKEN=rotated-token; path=/";
    await apiRequest<void>("/auth/logout", { method: "POST" });
    expect(
      new Headers(fetchMock.mock.calls[2]?.[1]?.headers).get("X-XSRF-TOKEN")
    ).toBe("rotated-token");
  });
});
