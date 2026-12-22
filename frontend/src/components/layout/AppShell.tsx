"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { usePathname } from "next/navigation";
import { Moon, Sun as SunIcon, Zap } from "lucide-react";
import { BottomNav, NAV_ITEMS } from "./BottomNav";
import { RequireAuth } from "@/components/auth/RequireAuth";
import { UserMenu } from "@/components/auth/UserMenu";

interface AppShellProps {
  children: React.ReactNode;
}

export function AppShell({ children }: AppShellProps) {
  const pathname = usePathname();
  const [dark, setDark] = useState(false);

  useEffect(() => {
    const stored = window.localStorage.getItem("cursocron-theme");
    const prefersDark =
      stored === "dark" ||
      (!stored && window.matchMedia("(prefers-color-scheme: dark)").matches);
    setDark(prefersDark);
    document.documentElement.classList.toggle("dark", prefersDark);
  }, []);

  function toggleTheme() {
    const next = !dark;
    setDark(next);
    document.documentElement.classList.toggle("dark", next);
    window.localStorage.setItem("cursocron-theme", next ? "dark" : "light");
  }

  if (pathname === "/login") {
    return <>{children}</>;
  }

  return (
    <div className="min-h-screen flex flex-col lg:flex-row bg-canvas text-on-canvas">
      <a
        href="#main-content"
        className="sr-only focus:not-sr-only focus:fixed focus:top-3 focus:left-3 focus:z-50 focus:px-4 focus:py-2 focus:rounded-lg focus:bg-primary focus:text-primary-foreground focus:text-sm focus:font-medium focus:shadow-elevated"
      >
        Pular para o conteúdo principal
      </a>

      {/* Desktop Persistent Left Sidebar (240px) */}
      <aside className="hidden lg:flex lg:flex-col lg:w-60 lg:shrink-0 lg:sticky lg:top-0 lg:h-screen bg-surface border-r border-outline p-4 justify-between">
        <div className="flex flex-col gap-6">
          <div className="flex items-center justify-between gap-2 px-2 pt-1">
            <Link href="/" className="flex items-center gap-2.5">
              <div className="w-8 h-8 rounded bg-primary text-primary-foreground flex items-center justify-center shrink-0">
                <Zap className="w-4 h-4" aria-hidden="true" />
              </div>
              <div className="flex flex-col leading-tight">
                <span className="text-[15px] font-semibold tracking-tight text-on-surface">
                  CursoCron
                </span>
                <span className="text-[11px] font-medium text-muted">
                  Pareto 80/20
                </span>
              </div>
            </Link>

            <button
              type="button"
              onClick={toggleTheme}
              aria-pressed={dark}
              aria-label="Alternar tema claro e escuro"
              className="w-8 h-8 rounded flex items-center justify-center text-muted hover:text-on-surface hover:bg-surface-subtle focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary transition-colors duration-100"
            >
              {dark ? (
                <SunIcon className="w-4 h-4" aria-hidden="true" />
              ) : (
                <Moon className="w-4 h-4" aria-hidden="true" />
              )}
            </button>
          </div>

          <nav aria-label="Navegação principal" className="flex flex-col gap-1">
            {NAV_ITEMS.map(({ href, label, icon: Icon }) => {
              const isActive =
                href === "/" ? pathname === "/" : pathname?.startsWith(href);

              return (
                <Link
                  key={href}
                  href={href}
                  aria-current={isActive ? "page" : undefined}
                  className={`flex items-center gap-3 px-3 py-2 rounded-full text-sm font-medium focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary transition-colors duration-100 ${
                    isActive
                      ? "bg-primary-container text-primary-on-container"
                      : "text-on-surface-subtle hover:bg-surface-subtle hover:text-on-surface"
                  }`}
                >
                  <Icon className="w-4 h-4 shrink-0" aria-hidden="true" />
                  <span>{label}</span>
                </Link>
              );
            })}
          </nav>
        </div>

        <div className="p-3 rounded-md bg-surface-subtle border border-outline flex flex-col gap-1">
          <span className="text-[11px] font-semibold uppercase tracking-wider text-on-surface-subtle">
            Metodologia
          </span>
          <span className="text-xs text-on-surface font-medium">
            Foco 80/20 no Bloco Principal
          </span>
          <span className="font-mono text-[11px] text-primary">
            MVP · Ciclo Determinístico
          </span>
        </div>
        <UserMenu className="mt-4" />
      </aside>

      {/* Mobile Compact Header */}
      <header className="lg:hidden sticky top-0 z-30 h-14 bg-surface/95 backdrop-blur border-b border-outline px-4 flex items-center justify-between">
        <Link href="/" className="flex items-center gap-2">
          <div className="w-7 h-7 rounded bg-primary text-primary-foreground flex items-center justify-center">
            <Zap className="w-4 h-4" aria-hidden="true" />
          </div>
          <span className="text-[15px] font-semibold tracking-tight text-on-surface">
            CursoCron
          </span>
          <span className="px-2 py-0.5 rounded-full bg-primary-container text-primary-on-container text-[11px] font-semibold">
            80/20
          </span>
        </Link>

        <div className="flex items-center gap-1">
          <UserMenu compact />
          <button
            type="button"
            onClick={toggleTheme}
            aria-pressed={dark}
            aria-label="Alternar tema claro e escuro"
            className="w-9 h-9 rounded-full flex items-center justify-center text-muted hover:text-on-surface hover:bg-surface-subtle focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary transition-colors duration-100"
          >
            {dark ? (
              <SunIcon className="w-4 h-4" aria-hidden="true" />
            ) : (
              <Moon className="w-4 h-4" aria-hidden="true" />
            )}
          </button>
        </div>
      </header>

      {/* Main Content Area */}
      <main id="main-content" className="flex-1 min-w-0 pb-24 lg:pb-8">
        <div className="max-w-[1200px] mx-auto px-4 lg:px-8 py-6 lg:py-8">
          <RequireAuth>{children}</RequireAuth>
        </div>
      </main>

      {/* Mobile Bottom Navigation */}
      <BottomNav />
    </div>
  );
}
