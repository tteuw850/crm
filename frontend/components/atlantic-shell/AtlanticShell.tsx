'use client';

import Link from 'next/link';
import { useEffect, useState, type ReactNode } from 'react';
import { Button } from '@/components/ui/button';
import { Sheet, SheetContent, SheetDescription, SheetTitle, SheetTrigger } from '@/components/ui/sheet';
import { CaretDoubleLeft, CaretDoubleRight, CaretDown, List, Lock, Sun, Moon, MonitorPlay } from '@/lib/ui/icons';
import { useTheme } from '@/lib/theme';
import { cn } from '@/lib/utils';
import { homeItem, navGroups, type NavItem } from '@/features/shell/navigation';
import {usePermissions} from '@/features/permissions/PermissionProvider';
import {canAccess} from '@/features/permissions/permissions';

function NavigationItem({ item, compact, onNavigate }: {
  item: NavItem; compact: boolean; onNavigate?: () => void;
}) {
  const Icon = item.icon;
  const content = <>
    <Icon size={19} className='shrink-0' aria-hidden />
    {!compact && <span className='min-w-0 flex-1 text-left'>{item.label}</span>}
    {!item.href && !compact && <Lock size={13} className='shrink-0' aria-hidden />}
  </>;
  const classes = cn('flex min-h-11 w-full items-center gap-3 rounded-sm px-3 text-sm lg:min-h-9',
    compact && 'justify-center px-0');
  return item.href ? (
    <Link href={item.href} onClick={onNavigate} aria-current='page' aria-label={item.label}
      title={compact ? item.label : undefined}
      className={cn(classes, 'bg-accent-soft font-medium text-accent focus-visible:outline-2 focus-visible:outline-accent')}>
      {content}
    </Link>
  ) : (
    <button type='button' disabled aria-label={item.label + ' — Em desenvolvimento'}
      title={item.label + ' — Em desenvolvimento'}
      className={cn(classes, 'cursor-not-allowed text-text-muted')}>
      {content}
    </button>
  );
}

function Navigation({ compact = false, onNavigate }: { compact?: boolean; onNavigate?: () => void }) {
  const [closed, setClosed] = useState<string[]>([]);
  const {state}=usePermissions();
  const live=(item:NavItem):NavItem=>item.id==='proposals'&&canAccess(state,['proposal.read'])?{...item,href:'/proposals'}:item.id==='leads'&&canAccess(state,['lead.queue.read'])?{...item,href:'/leads'}:item.id==='sellers'&&canAccess(state,['identity.seller.read'])?{...item,href:'/sellers'}:item.id==='customers'&&canAccess(state,['customer.read'])?{...item,href:'/customers'}:item.id==='notices'&&canAccess(state,['notice.read'])?{...item,href:'/notices'}:item.id==='opportunities'&&canAccess(state,['opportunity.read'])?{...item,href:'/opportunities'}:item.id==='tasks'&&canAccess(state,['task.read'])?{...item,href:'/tasks'}:item.id==='imports'&&canAccess(state,['importcsv.preview','lead.create','lead.queue.read'])?{...item,href:'/lead-imports'}:item.id==='visits'&&canAccess(state,['visit.read','customer.read'])?{...item,href:'/visits'}:item.id==='aftersales'&&canAccess(state,['aftersales.read','sale.read','customer.read'])?{...item,href:'/aftersales'}:item.id==='campaigns'&&canAccess(state,['campaign.read'])?{...item,href:'/campaigns'}:item.id==='routing'&&canAccess(state,['routing.calendar.manage'])?{...item,href:'/routing'}:item.id==='alerts'&&canAccess(state,['alert.read'])?{...item,href:'/alerts'}:item;
  return (
    <nav aria-label='Menu principal' className='flex-1 space-y-4 overflow-y-auto px-3 py-4'>
      <NavigationItem item={homeItem} compact={compact} onNavigate={onNavigate} />
      {navGroups.map(group => {
        const expanded = compact || !closed.includes(group.id);
        return (
          <section key={group.id} aria-label={group.label}>
            {!compact && (
              <Button variant='ghost' size='sm' className='w-full justify-between px-3 text-xs font-semibold text-text-muted'
                aria-expanded={expanded} onClick={() => setClosed(old => old.includes(group.id) ? old.filter(id => id !== group.id) : [...old, group.id])}>
                {group.label}<CaretDown size={14} className={cn('transition-transform', !expanded && '-rotate-90')} aria-hidden />
              </Button>
            )}
            {expanded && <div className='space-y-1 pt-1'>{group.items.map(item =>
              <NavigationItem key={item.id} item={live(item)} compact={compact} onNavigate={onNavigate} />)}</div>}
          </section>
        );
      })}
    </nav>
  );
}

function Brand({ compact = false }: { compact?: boolean }) {
  return (
    <div className={cn('flex items-center gap-3', compact && 'justify-center')}>
      <span aria-hidden className='grid size-9 shrink-0 place-items-center rounded-md bg-accent font-semibold text-accent-foreground'>AD</span>
      {!compact && <div className='min-w-0'><p className='truncate text-sm font-semibold'>Atlantic Drones</p><p className='text-xs text-text-muted'>CRM</p></div>}
    </div>
  );
}

function ThemeControl() {
  const { theme, setTheme } = useTheme();
  const choices = [
    { value: 'light', label: 'Claro', Icon: Sun },
    { value: 'dark', label: 'Escuro', Icon: Moon },
    { value: 'system', label: 'Sistema', Icon: MonitorPlay },
  ] as const;
  return <div role='group' aria-label='Tema' className='flex shrink-0 gap-1 rounded-md border border-border p-1'>
    {choices.map(({ value, label, Icon }) => (
      <Button key={value} variant={theme === value ? 'secondary' : 'ghost'} size='icon'
        aria-label={'Tema ' + label.toLowerCase()} aria-pressed={theme === value}
        title={label} onClick={() => setTheme(value)}><Icon size={18} aria-hidden /></Button>
    ))}
  </div>;
}

export function AtlanticShell({ children }: { children: ReactNode }) {
  const [compact, setCompact] = useState(false);
  const [mobileOpen, setMobileOpen] = useState(false);
  useEffect(() => {
    const media = window.matchMedia('(min-width: 1024px)');
    const closeAtDesktop = () => { if (media.matches) setMobileOpen(false); };
    media.addEventListener('change', closeAtDesktop);
    return () => media.removeEventListener('change', closeAtDesktop);
  }, []);
  return (
    <div className='min-h-dvh bg-bg text-text'>
      <a href='#conteudo' className='sr-only focus:not-sr-only focus:fixed focus:left-4 focus:top-4 focus:z-[60] focus:rounded-md focus:bg-surface focus:p-3'>Pular para o conteúdo</a>
      <aside data-testid='desktop-sidebar' className={cn('fixed inset-y-0 left-0 z-20 hidden flex-col border-r border-border bg-surface lg:flex', compact ? 'w-20' : 'w-64')}>
        <div className='flex h-16 shrink-0 items-center border-b border-border px-4'><Brand compact={compact} /></div>
        <Navigation compact={compact} />
        <div className='border-t border-border p-3 pb-16'>
          {!compact && <p className='mb-2 text-xs text-text-muted'>Ambiente de desenvolvimento</p>}
          <Button variant='ghost' className='w-full' size={compact ? 'icon' : 'default'}
            aria-label={compact ? 'Expandir menu' : 'Recolher menu'} aria-expanded={!compact} onClick={() => setCompact(v => !v)}>
            {compact ? <CaretDoubleRight aria-hidden /> : <><CaretDoubleLeft aria-hidden /> Recolher menu</>}
          </Button>
        </div>
      </aside>
      <div className={cn('min-w-0', compact ? 'lg:ml-20' : 'lg:ml-64')}>
        <header className='sticky top-0 z-10 flex min-h-16 items-center justify-between gap-2 border-b border-border bg-surface px-3 sm:px-6'>
          <div className='flex min-w-0 items-center gap-2'>
            <Sheet open={mobileOpen} onOpenChange={setMobileOpen}>
              <SheetTrigger asChild><Button variant='ghost' size='icon' className='lg:hidden' aria-label='Abrir menu'><List size={22} aria-hidden /></Button></SheetTrigger>
              <SheetContent side='left' className='flex w-[min(88vw,320px)] flex-col gap-0 bg-surface p-0 text-text'>
                <div className='shrink-0 border-b border-border p-4 pr-12'>
                  <SheetTitle>Atlantic Drones</SheetTitle>
                  <SheetDescription>Menu do CRM</SheetDescription>
                </div>
                <Navigation onNavigate={() => setMobileOpen(false)} />
              </SheetContent>
            </Sheet>
            <div className='min-w-0'><p className='truncate text-sm font-semibold'>Início</p><p className='hidden text-xs text-text-muted sm:block'>Ambiente de desenvolvimento</p></div>
          </div>
          <ThemeControl />
        </header>
        <main id='conteudo' tabIndex={-1} className='mx-auto w-full min-w-0 max-w-7xl p-4 sm:p-6 lg:p-8'>{children}</main>
      </div>
    </div>
  );
}
