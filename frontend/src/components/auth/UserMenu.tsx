"use client";

import { useState } from "react";
import { LogOut } from "lucide-react";
import { useRouter } from "next/navigation";
import { useAuth } from "./AuthProvider";

interface UserMenuProps {
  compact?: boolean;
  className?: string;
}

export function UserMenu({ compact = false, className = "" }: UserMenuProps) {
  const { user, logout } = useAuth();
  const router = useRouter();
  const [isLoggingOut, setIsLoggingOut] = useState(false);

  if (!user) {
    return null;
  }

  async function handleLogout() {
    setIsLoggingOut(true);
    try {
      await logout();
      router.replace("/login");
    } catch {
      router.replace("/login?logoutError=1");
    } finally {
      setIsLoggingOut(false);
    }
  }

  if (compact) {
    return (
      <button
        type="button"
        onClick={handleLogout}
        disabled={isLoggingOut}
        aria-label="Sair"
        className="inline-flex h-9 items-center gap-1.5 rounded-full px-2.5 text-xs font-medium text-on-surface-subtle hover:bg-surface-subtle hover:text-on-surface focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary disabled:cursor-not-allowed disabled:opacity-60 lg:hidden"
      >
        <LogOut className="h-4 w-4" aria-hidden="true" />
        <span className="max-w-[88px] truncate text-on-surface-subtle sm:max-w-32">
          {user.email}
        </span>
        <span>Sair</span>
      </button>
    );
  }

  return (
    <div
      className={`hidden items-center justify-between gap-3 rounded-md border border-outline bg-surface px-3 py-2 lg:flex ${className}`}
    >
      <div className="min-w-0">
        <p className="truncate text-sm font-medium text-on-surface">
          {user.name}
        </p>
        <p className="truncate text-xs text-muted">{user.email}</p>
      </div>
      <button
        type="button"
        onClick={handleLogout}
        disabled={isLoggingOut}
        aria-label="Sair"
        className="inline-flex h-8 w-8 shrink-0 items-center justify-center rounded text-muted hover:bg-error-container hover:text-error focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary disabled:cursor-not-allowed disabled:opacity-60"
      >
        <LogOut className="h-4 w-4" aria-hidden="true" />
      </button>
    </div>
  );
}
