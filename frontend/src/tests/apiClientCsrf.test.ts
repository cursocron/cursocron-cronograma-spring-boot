import { afterEach, describe, expect, it, vi } from "vitest";
import { apiRequest } from "@/lib/api/client";
import { updateSessionTime } from "@/lib/api/sessions";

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

  it("sends the CSRF cookie token with the period-adjustment PATCH request", async () => {
    document.cookie = "XSRF-TOKEN=period-token; path=/";
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockResolvedValue(new Response(null, { status: 204 }));
    vi.stubGlobal("fetch", fetchMock);

    await updateSessionTime("session-id", {
      plannedStartAt: "2026-12-23T09:00:00-03:00",
      plannedEndAt: "2026-12-23T10:00:00-03:00",
    });

    expect(fetchMock).toHaveBeenCalledTimes(1);
    const [url, options] = fetchMock.mock.calls[0] ?? [];
    expect(url).toBe("/api/v1/sessions/session-id/time");
    expect(options?.method).toBe("PATCH");
    expect(options?.credentials).toBe("include");
    expect(new Headers(options?.headers).get("X-XSRF-TOKEN")).toBe(
      "period-token"
    );
  });
});
