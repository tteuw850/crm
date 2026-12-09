import type { ReactNode } from 'react';

export default function AuthLayout({ children }: { children: ReactNode }) {
  return <main id="conteudo" className="flex min-h-dvh w-full items-center justify-center bg-bg px-4 py-8 text-text">{children}</main>;
}
