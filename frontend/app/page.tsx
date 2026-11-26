import { Suspense } from 'react';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Skeleton } from '@/components/ui/skeleton';
import { RefreshHealth } from '@/components/atlantic-shell/RefreshHealth';
import { navGroups, pendingCount } from '@/features/shell/navigation';
import { backendIsUp } from '@/services/backend-http';
import { CheckCircle, Warning, Lock } from '@/lib/ui/icons';

export const dynamic = 'force-dynamic';

async function BackendStatus() {
  const connected = await backendIsUp();
  const Icon = connected ? CheckCircle : Warning;
  return (
    <div className='space-y-4'>
      <p role='status' data-backend-status={connected ? 'up' : 'down'}
        className={connected ? 'flex items-center gap-2 font-medium text-success' : 'flex items-center gap-2 font-medium text-error'}>
        <Icon size={20} aria-hidden />{connected ? 'Backend conectado' : 'Backend indisponível'}
      </p>
      <p className='text-sm leading-relaxed text-text-muted'>
        {connected ? 'Resposta real do Spring Boot: UP. Persistência e módulos de negócio ainda não habilitados.' :
          'Não foi possível confirmar a saúde do Spring Boot. Verifique novamente após conferir o serviço.'}
      </p>
      <RefreshHealth />
    </div>
  );
}

function BackendLoading() {
  return <div role='status' aria-live='polite' className='space-y-3'>
    <p className='text-sm text-text-muted'>Verificando conexão com o backend...</p>
    <Skeleton className='h-5 w-40' />
    <Skeleton className='h-4 w-full max-w-sm' />
  </div>;
}

export default function Home() {
  return (
    <div className='space-y-8'>
      <header className='space-y-2'>
        <p className='text-sm font-medium text-accent'>Atlantic Drones / Desenvolvimento</p>
        <h1 className='text-2xl font-semibold tracking-tight sm:text-3xl'>CRM Atlantic Drones</h1>
        <p className='max-w-2xl text-sm leading-relaxed text-text-muted'>Base visual do DeskComm. Acompanhe a conexão do ambiente e os módulos previstos para a integração.</p>
      </header>
      <Card>
        <CardHeader><CardTitle>Ambiente de desenvolvimento</CardTitle>
          <CardDescription>Saúde do serviço Spring Boot. O indicador não confirma acesso a dados de negócio.</CardDescription>
        </CardHeader>
        <CardContent><Suspense fallback={<BackendLoading />}><BackendStatus /></Suspense></CardContent>
      </Card>
      <section aria-labelledby='modulos-titulo' className='space-y-4'>
        <div className='flex flex-wrap items-baseline justify-between gap-2'>
          <h2 id='modulos-titulo' className='text-lg font-semibold'>Módulos em desenvolvimento</h2>
          <span className='text-xs text-text-muted'>{pendingCount} módulos previstos</span>
        </div>
        <p className='text-sm text-text-muted'>As rotas de negócio permanecem desabilitadas até a implementação e autorização.</p>
        <div className='grid gap-4 md:grid-cols-2 xl:grid-cols-3'>
          {navGroups.map(group => <Card key={group.id}>
            <CardHeader><CardTitle>{group.label}</CardTitle></CardHeader>
            <CardContent>
              <ul className='space-y-3'>
                {group.items.map(item => <li key={item.id} className='flex items-center gap-2 text-sm text-text-muted'>
                  <item.icon size={18} aria-hidden className='shrink-0' />
                  <span className='flex-1'>{item.label}</span><Lock size={14} aria-label='Em desenvolvimento' />
                </li>)}
              </ul>
            </CardContent>
          </Card>)}
        </div>
      </section>
    </div>
  );
}
