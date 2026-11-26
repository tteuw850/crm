import './globals.css';
import type { Metadata } from 'next';
import type { ReactNode } from 'react';
import { ThemeProvider } from '@/lib/theme';
import { AtlanticShell } from '@/components/atlantic-shell/AtlanticShell';

export const metadata: Metadata = {
  title: 'CRM Atlantic Drones',
  description: 'Ambiente de desenvolvimento do CRM Atlantic Drones.',
};

export default function RootLayout({ children }: { children: ReactNode }) {
  return (
    <html lang='pt-BR'>
      <body><ThemeProvider><AtlanticShell>{children}</AtlanticShell></ThemeProvider></body>
    </html>
  );
}
