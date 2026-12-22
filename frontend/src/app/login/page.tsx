import { Suspense } from "react";
import { LoginForm } from "@/components/auth/LoginForm";
import { AuthLoading } from "@/components/auth/AuthLoading";

interface LoginPageProps {
  searchParams: Promise<{
    redirect?: string | string[];
    logoutError?: string | string[];
  }>;
}

export default async function LoginPage({ searchParams }: LoginPageProps) {
  const params = await searchParams;
  const redirectTo =
    typeof params.redirect === "string" ? params.redirect : null;
  const logoutError =
    typeof params.logoutError === "string" && params.logoutError === "1";

  return (
    <Suspense fallback={<AuthLoading />}>
      <LoginForm redirectTo={redirectTo} logoutError={logoutError} />
    </Suspense>
  );
}
