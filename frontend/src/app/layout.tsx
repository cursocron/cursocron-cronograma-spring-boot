import type { Metadata, Viewport } from "next";
import { Inter, JetBrains_Mono } from "next/font/google";
import { Toaster } from "react-hot-toast";
import { AppShell } from "@/components/layout/AppShell";
import { AuthProvider } from "@/components/auth/AuthProvider";
import "./globals.css";

const inter = Inter({
  subsets: ["latin"],
  variable: "--font-inter",
  display: "swap",
});

const jetbrainsMono = JetBrains_Mono({
  subsets: ["latin"],
  variable: "--font-jetbrains-mono",
  display: "swap",
});

export const metadata: Metadata = {
  title: "CursoCron — Planejamento de Estudos Pareto 80/20",
  description:
    "Planejamento e execução diária de estudos para concursos com metodologia Pareto 80/20, cronograma cíclico e métricas determinísticas.",
  manifest: "/manifest.webmanifest",
  appleWebApp: {
    capable: true,
    statusBarStyle: "default",
    title: "CursoCron",
  },
};

export const viewport: Viewport = {
  width: "device-width",
  initialScale: 1,
  themeColor: [
    { media: "(prefers-color-scheme: light)", color: "#F8FAFC" },
    { media: "(prefers-color-scheme: dark)", color: "#0B1120" },
  ],
};

export default function RootLayout({
  children,
}: Readonly<{
  children: React.ReactNode;
}>) {
  return (
    <html
      lang="pt-BR"
      className={`${inter.variable} ${jetbrainsMono.variable}`}
      suppressHydrationWarning
    >
      <body className="font-sans antialiased">
        <AuthProvider>
          <Toaster
            position="top-center"
            gutter={10}
            containerStyle={{
              top: "calc(env(safe-area-inset-top, 0px) + 12px)",
              left: 12,
              right: 12,
            }}
            toastOptions={{
              duration: 4500,
              style: {
                maxWidth: "min(420px, calc(100vw - 24px))",
                width: "100%",
                border: "1px solid var(--outline)",
                borderRadius: 14,
                padding: "12px 16px",
                background: "var(--bg-surface)",
                color: "var(--fg-surface)",
                boxShadow: "0 8px 24px rgb(15 23 42 / 14%)",
                fontFamily: "var(--font-inter), sans-serif",
                fontSize: 14,
                lineHeight: 1.5,
              },
              success: {
                duration: 3500,
                style: {
                  borderColor: "var(--success)",
                  background: "var(--success-container)",
                  color: "var(--on-success-container)",
                },
              },
              error: {
                duration: 6000,
                style: {
                  borderColor: "var(--error)",
                  background: "var(--error-container)",
                  color: "var(--on-error-container)",
                },
              },
            }}
          />
          <AppShell>{children}</AppShell>
        </AuthProvider>
      </body>
    </html>
  );
}
