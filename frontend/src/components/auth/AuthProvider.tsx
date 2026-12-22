"use client";

import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useState,
} from "react";
import { ApiError, apiRequest } from "@/lib/api/client";

export interface AuthUser {
  id: string;
  name: string;
  email: string;
  roles?: string[];
}

interface LoginCredentials {
  email: string;
  password: string;
}

interface AuthContextValue {
  user: AuthUser | null;
  isLoading: boolean;
  isAuthenticated: boolean;
  authError: string | null;
  login: (credentials: LoginCredentials) => Promise<void>;
  logout: () => Promise<void>;
  refresh: (signal?: AbortSignal) => Promise<AuthUser | null>;
}

const AuthContext = createContext<AuthContextValue | null>(null);

export function AuthProvider({ children }: { children: React.ReactNode }) {
  const [user, setUser] = useState<AuthUser | null>(null);
  const [isLoading, setIsLoading] = useState(true);
  const [authError, setAuthError] = useState<string | null>(null);

  const refresh = useCallback(
    async (signal?: AbortSignal): Promise<AuthUser | null> => {
      if (!signal?.aborted) {
        setIsLoading(true);
        setAuthError(null);
      }

      try {
        const currentUser = await apiRequest<AuthUser>("/auth/me", { signal });
        if (!signal?.aborted) {
          setUser(currentUser);
        }
        return currentUser;
      } catch (error) {
        if (signal?.aborted) {
          throw error;
        }
        if (
          error instanceof ApiError &&
          (error.status === 401 || error.status === 403)
        ) {
          setUser(null);
          return null;
        }
        setUser(null);
        setAuthError("Não foi possível verificar sua sessão. Tente novamente.");
        throw error;
      } finally {
        if (!signal?.aborted) {
          setIsLoading(false);
        }
      }
    },
    []
  );

  const login = useCallback(async (credentials: LoginCredentials) => {
    setAuthError(null);
    await apiRequest<void>("/auth/login", {
      method: "POST",
      body: credentials,
    });
  }, []);

  const logout = useCallback(async () => {
    try {
      await apiRequest<void>("/auth/logout", { method: "POST" });
    } finally {
      setUser(null);
      setAuthError(null);
    }
  }, []);

  useEffect(() => {
    const controller = new AbortController();
    void refresh(controller.signal).catch((error: unknown) => {
      if (!controller.signal.aborted) {
        console.error("Falha ao carregar a sessão de autenticação.", error);
      }
    });
    return () => controller.abort();
  }, [refresh]);

  const value = useMemo<AuthContextValue>(
    () => ({
      user,
      isLoading,
      isAuthenticated: user !== null,
      authError,
      login,
      logout,
      refresh,
    }),
    [authError, isLoading, login, logout, refresh, user]
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthContextValue {
  const context = useContext(AuthContext);
  if (!context) {
    throw new Error("useAuth deve ser usado dentro de AuthProvider.");
  }
  return context;
}
