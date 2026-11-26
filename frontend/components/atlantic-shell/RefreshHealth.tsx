'use client';

import { useTransition } from 'react';
import { useRouter } from 'next/navigation';
import { Button } from '@/components/ui/button';
import { ArrowsClockwise } from '@/lib/ui/icons';

export function RefreshHealth() {
  const router = useRouter();
  const [pending, startTransition] = useTransition();
  return <Button variant='outline' disabled={pending} aria-busy={pending}
    onClick={() => startTransition(() => router.refresh())}>
    <ArrowsClockwise className={pending ? 'animate-spin' : undefined} aria-hidden />
    {pending ? 'Verificando...' : 'Verificar novamente'}
  </Button>;
}
