'use client';

import Link from 'next/link';
import { useEffect, useState } from 'react';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle, CardDescription } from '@/components/ui/card';
import { Skeleton } from '@/components/ui/skeleton';
import { navGroups, type NavItem, type NavGroup } from '@/features/shell/navigation';
import { CapabilityGate, PermissionProvider, usePermissions } from '@/features/permissions/PermissionProvider';
import { filterNavigation } from '@/features/permissions/permissions';

function PermissionsContent() {
  const { state, refresh } = usePermissions();
  const visible = filterNavigation<NavItem, NavGroup>(state, navGroups);
  const deadline = state.status === 'rate-limited' ? state.retryAt : null;
  const [now, setNow] = useState(0);
  useEffect(() => {
    if (deadline === null) return;
    const update = () => setNow(Date.now());
    update();
    const timer = window.setInterval(update, 1000);
    return () => window.clearInterval(timer);
  }, [deadline]);
  const loading = state.status === 'loading';
  const limited = deadline !== null && now < deadline;
  const error = state.status === 'unauthenticated' ? 'Sessão ausente, expirada ou revogada. Entre novamente.'
    : state.status === 'forbidden' ? 'Acesso negado. Não foi possível confirmar suas permissões.'
    : state.status === 'unavailable' ? 'Serviço de autenticação indisponível. Nenhum módulo foi liberado.'
    : state.status === 'rate-limited' ? 'Limite de consultas atingido. Aguarde antes de tentar novamente.' : '';

  return (
    <section aria-labelledby='permissions-title' className='mx-auto w-full max-w-3xl space-y-6 py-6'>
      <div className='space-y-2'>
        <h1 id='permissions-title' className='text-2xl font-semibold tracking-tight'>Navegação autorizada</h1>
        <p className='text-sm text-text-muted'>Módulos apresentados conforme as capacidades confirmadas pelo servidor.</p>
      </div>
      <Card>
        <CardHeader>
          <CardTitle>Permissões da sessão</CardTitle>
          <CardDescription>Esta visualização não substitui a autorização de cada operação no backend.</CardDescription>
        </CardHeader>
        <CardContent className='space-y-4'>
          <Button type='button' variant='outline' disabled={loading || limited} onClick={() => void refresh()}>
            {loading ? 'Verificando...' : 'Atualizar permissões'}
          </Button>
          {loading && <p role='status' className='text-sm text-text-muted'>Verificando sessão e permissões.</p>}
          {error && <div role='alert' className='rounded-md border border-error bg-error-bg p-3 text-sm text-error'>{error}</div>}
          {state.status === 'unauthenticated' && <Button asChild><Link href='/login'>Entrar novamente</Link></Button>}
          {state.status === 'ready' && <p role='status' className='text-sm text-text-muted'>Permissões atualizadas. Recursos sem autorização não são apresentados.</p>}
          <div aria-busy={loading}>
            {loading && <div aria-hidden className='space-y-2'><Skeleton className='h-10 w-full' /><Skeleton className='h-10 w-full' /></div>}
            {state.status === 'ready' && (
              <>
                {visible.length === 0 ? <p className='text-sm'>Nenhum módulo autorizado disponível.</p> : (
                  <nav aria-label='Módulos autorizados' className='space-y-4'>
                    {visible.map(group => (
                      <div key={group.id} className='space-y-2'>
                        <h2 className='text-sm font-semibold'>{group.label}</h2>
                        <ul className='space-y-2'>
                          {group.items.map(item => (
                            <li key={item.id} className='flex items-center gap-3 rounded-md border border-border p-3'>
                              <item.icon size={20} aria-hidden />
                              <span className='flex-1 text-sm'>{item.label}</span>
                              <span aria-disabled='true' className='text-xs text-text-muted'>Em desenvolvimento</span>
                            </li>
                          ))}
                        </ul>
                      </div>
                    ))}
                  </nav>
                )}
                <CapabilityGate requires={['session.self.read']}>
                  <p className='mt-4 text-sm text-text-muted'>Sessões próprias: recurso em desenvolvimento.</p>
                </CapabilityGate>
              </>
            )}
          </div>
        </CardContent>
      </Card>
    </section>
  );
}
export function PermissionsPage() {
  return <PermissionProvider><PermissionsContent /></PermissionProvider>;
}
