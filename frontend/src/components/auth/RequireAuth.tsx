"use client";

import { useEffect } from "react";
import { usePathname, useRouter } from "next/navigation";
import { AuthLoading } from "./AuthLoading";
import { useAuth } from "./AuthProvider";

export function RequireAuth({ children }: { children: React.ReactNode }) {
  const { isAuthenticated, isLoading } = useAuth();
  const pathname = usePathname();
  const router = useRouter();

  useEffect(() => {
    if (isLoading || isAuthenticated) {
      return;
    }
    const search = typeof window === "undefined" ? "" : window.location.search;
    const currentPath = `${pathname || "/"}${search}`;
    router.replace(`/login?redirect=${encodeURIComponent(currentPath)}`);
  }, [isAuthenticated, isLoading, pathname, router]);

  if (isLoading || !isAuthenticated) {
    return <AuthLoading />;
  }

  return <>{children}</>;
}
