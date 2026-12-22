import { LoaderCircle } from "lucide-react";

export function AuthLoading() {
  return (
    <div
      role="status"
      aria-label="Verificando sessão"
      className="flex min-h-[40vh] items-center justify-center"
    >
      <div className="flex items-center gap-3 rounded-lg border border-outline bg-surface px-4 py-3 text-sm text-on-surface-subtle shadow-elevated">
        <LoaderCircle
          className="h-4 w-4 animate-spin text-primary"
          aria-hidden="true"
        />
        <span>Verificando sua sessão</span>
      </div>
    </div>
  );
}
