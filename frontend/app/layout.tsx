import './globals.css';
import type { Metadata } from 'next';
import type { ReactNode } from 'react';
import { ThemeProvider } from '@/lib/theme';

export const metadata: Metadata = {
  title: 'CRM Atlantic Drones',
  description: 'Ambiente de desenvolvimento do CRM Atlantic Drones.',
};

export default function RootLayout({ children }: { children: ReactNode }) {
  return (
    <html lang='pt-BR'>
      <body><ThemeProvider>{children}</ThemeProvider></body>
    </html>
  );
}
