'use client';
import Link from 'next/link';
import { useEffect, useRef, useState, type FormEvent } from 'react';
import { Button } from '@/components/ui/button';
import { Card, CardHeader, CardTitle, CardContent } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Skeleton } from '@/components/ui/skeleton';
import { CapabilityGate, PermissionProvider, usePermissions } from '@/features/permissions/PermissionProvider';
import { canAccess } from '@/features/permissions/permissions';
import { AuthFailure } from '@/features/login/auth-client';
import { canUseCustomerAction } from '@/features/customers/customer-permissions';
import { createCustomerClient, ufs, type Customer, type Draft, type Filters, type History, type Kind, type Page } from '@/features/customers/customer-client';
import { changes } from '@/features/customers/customer-form';
import { CustomerForm } from './CustomerForm';
import { LastPurchase } from '@/features/commercial-live/LastPurchase';
import { EquipmentPanel } from '@/features/commercial-live/EquipmentPanel';

const client=createCustomerClient();
const emptyFilters:Filters={limit:20};
const date=(value:string)=>new Intl.DateTimeFormat('pt-BR',{dateStyle:'short',timeStyle:'short',timeZone:'America/Sao_Paulo'}).format(new Date(value));
function message(status:number){
 return status===400?'Dados inválidos. Confira os campos e filtros.':status===404?'Cliente não encontrado ou indisponível.':status===409?'Conflito de dados ou versão. Consulte novamente antes de editar.':'Serviço indisponível. Não foi possível confirmar a operação.';
}
function AuthorizedCustomers(){
 const {state,invalidate}=usePermissions();
 const allow=(a:Parameters<typeof canUseCustomerAction>[1])=>canUseCustomerAction(state,a);
 const [draftFilters,setDraftFilters]=useState<Filters>(emptyFilters);
 const [filters,setFilters]=useState<Filters>(emptyFilters);
 const [trail,setTrail]=useState<(string|undefined)[]>([undefined]);
 const [list,setList]=useState<Page<Customer>|null>(null);
 const [selected,setSelected]=useState<Customer|null>(null);
 const [history,setHistory]=useState<Page<History>|null>(null);
 const [historyCursor,setHistoryCursor]=useState<string|undefined>();
 const [mode,setMode]=useState<'list'|'create'|'detail'|'edit'>('list');
 const [loading,setLoading]=useState(true);
 const [busy,setBusy]=useState(false);
 const [error,setError]=useState('');
 const [notice,setNotice]=useState('');
 const [revision,setRevision]=useState(0);
 const request=useRef<AbortController|null>(null);
 const lock=useRef(false);
 const alive=useRef(true);
 const detailId=useRef<string|null>(null);
 const createReceipt=useRef<{signature:string;key:string}|null>(null);
 function fail(e:unknown){
   if(!alive.current)return;
   const f=e instanceof AuthFailure?e:new AuthFailure(503);
   if([401,403,429,503].includes(f.status)){setList(null);setSelected(null);setHistory(null);invalidate(f.status,f.retryAt);}
   else {setError(message(f.status));if(f.status===404){setSelected(null);setHistory(null);setMode('list');}if(f.status===409){setSelected(null);setHistory(null);setMode('list');setRevision(n=>n+1);}}
 }
 useEffect(()=>{alive.current=true;return()=>{alive.current=false;request.current?.abort();};},[]);
 useEffect(()=>{
   const controller=new AbortController();
   setLoading(true);setList(null);setError('');
   const cursor=trail[trail.length-1];
   client.list({...filters,includeInactive:canAccess(state,['customer.read','customer.inactive.read'])&&!!filters.includeInactive,cursor},controller.signal).then(p=>{if(!controller.signal.aborted)setList(p);}).catch(e=>{if(!controller.signal.aborted)fail(e);}).finally(()=>{if(!controller.signal.aborted)setLoading(false);});
   return()=>controller.abort();
 // Refresh only from the applied filters, page cursor or explicit revision; parent unmounts on permission revalidation.
 // eslint-disable-next-line react-hooks/exhaustive-deps
 },[filters,trail,revision]);
 function search(e:FormEvent){e.preventDefault();if(busy)return;setError('');setNotice('');setMode('list');setSelected(null);setHistory(null);setTrail([undefined]);setFilters({...draftFilters,q:draftFilters.q?.trim()||undefined,city:draftFilters.city?.trim()||undefined});}
 async function action<T>(work:(signal:AbortSignal)=>Promise<T>,done:(value:T)=>void){
   if(lock.current||!alive.current)return;
   lock.current=true;setBusy(true);setError('');setNotice('');
   const ac=new AbortController();request.current=ac;
   try{const result=await work(ac.signal);if(alive.current&&!ac.signal.aborted)done(result);}
   catch(e){if(!ac.signal.aborted)fail(e);}
   finally{lock.current=false;if(alive.current&&!ac.signal.aborted)setBusy(false);}
 }
 function open(id:string){detailId.current=id;setSelected(null);setHistory(null);setHistoryCursor(undefined);void action(signal=>client.get(id,signal),v=>{if(detailId.current===id){setSelected(v);setMode('detail');}});}
 function save(d:Draft,destination?:{ownerId:string;teamId:string}){
   if(mode==='create'&&allow('create')&&destination){const input={...d,...destination};const signature=JSON.stringify(input);if(createReceipt.current?.signature!==signature)createReceipt.current={signature,key:crypto.randomUUID()};const key=createReceipt.current.key;void action(signal=>client.create(input,key,signal),()=>{createReceipt.current=null;setMode('list');setNotice('Cliente cadastrado.');setTrail([undefined]);setRevision(n=>n+1);});}
   else if(mode==='edit'&&selected&&allow('update')){
     const before=selected, patch=changes(before,d);
     if(!Object.keys(patch).length){setMode('detail');setNotice('Nenhuma alteração.');return;}
     void action(signal=>client.update(before.id,before.version,patch,crypto.randomUUID(),signal),()=>{setSelected(null);setHistory(null);setMode('list');setNotice('Cliente atualizado.');setRevision(n=>n+1);});
   }
 }
 function favorite(){if(!selected||!allow('favorite'))return;const c=selected;void action(signal=>client.favorite(c.id,c.version,!c.favorite,crypto.randomUUID(),signal),r=>{setSelected({...c,favorite:r.favorite});setRevision(n=>n+1);});}
 function loadHistory(cursor?:string){if(!selected||!allow('history'))return;const id=selected.id;void action(signal=>client.history(id,20,cursor,signal),p=>{setHistory(p);setHistoryCursor(cursor);});}
 const locked=busy||loading;
 return <div className='space-y-5'>
  <div className='flex flex-wrap items-center justify-between gap-3'><div><h1 className='text-2xl font-semibold'>Clientes</h1><p className='text-sm text-text-muted'>Consulte os clientes disponíveis para a sua sessão.</p></div>
   {allow('create')&&<Button disabled={locked} onClick={()=>{setMode('create');setSelected(null);setHistory(null);}}>Novo cliente</Button>}
  </div>
  {error&&<p role='alert' className='rounded-md border border-error bg-error-bg p-3 text-sm text-error'>{error}</p>}
  {notice&&<p role='status' className='text-sm text-text-muted'>{notice}</p>}
  {busy&&<p role='status' className='text-sm text-text-muted'>Consultando servidor...</p>}
  {mode==='create'&&allow('create')&&<CustomerForm busy={busy} onSave={save} onCancel={()=>setMode('list')}/>}
  {mode==='edit'&&selected&&allow('update')&&<CustomerForm key={selected.id} customer={selected} busy={busy} onSave={save} onCancel={()=>setMode('detail')}/>}
  {mode==='detail'&&selected&&<Card><CardHeader><CardTitle>Detalhes do cliente</CardTitle></CardHeader><CardContent className='space-y-4'>
   <h2 className='break-words text-lg font-semibold'>{selected.name}</h2>
   <dl className='grid grid-cols-1 gap-3 sm:grid-cols-2'>
    {([['Tipo',selected.kind==='PERSON'?'Pessoa física':'Pessoa jurídica'],['E-mail',selected.email],['Telefone',selected.phone],['Documento',selected.document],['Cidade',selected.city],['UF',selected.uf],['Cadastro',selected.active?'Ativo':'Inativo cadastral'],['Favorito',selected.favorite?'Sim':'Não'],['Criado em',date(selected.createdAt)],['Atualizado em',date(selected.updatedAt)]] as const).map(([label,value])=><div key={label} className='min-w-0'><dt className='text-xs text-text-muted'>{label}</dt><dd className='break-all text-sm'>{value??'Não informado'}</dd></div>)}
   </dl>
   <CapabilityGate requires={['customer.read','customer.purchase.read']}><LastPurchase key={selected.id} id={selected.id}/></CapabilityGate>
   <EquipmentPanel key={selected.id} customerId={selected.id}/>
   <div className='flex flex-wrap gap-2'>
    <Button variant='outline' disabled={locked} onClick={()=>{setMode('list');setSelected(null);setHistory(null);}}>Voltar à lista</Button>
    {allow('update')&&<Button disabled={locked} onClick={()=>setMode('edit')}>Editar</Button>}
    {allow('favorite')&&<Button variant='outline' disabled={locked} aria-pressed={selected.favorite} onClick={favorite}>{selected.favorite?'Remover favorito':'Favoritar'}</Button>}
    {allow('history')&&<Button variant='outline' disabled={locked} onClick={()=>loadHistory()}>Ver histórico</Button>}
   </div>
   {allow('history')&&history&&<section aria-label='Histórico cadastral' className='space-y-3'><h3 className='font-semibold'>Histórico cadastral</h3>
    {history.items.length===0?<p className='text-sm text-text-muted'>Nenhuma alteração registrada.</p>:<ul className='space-y-2'>{history.items.map(h=><li key={h.id} className='rounded-md border border-border p-3 text-sm'><p>{h.action} · versão {h.version}</p><p className='text-text-muted'>{date(h.occurredAt)}</p><p className='break-words'>Campos: {h.changedFields.join(', ')||'—'}</p></li>)}</ul>}
    <div className='flex flex-wrap gap-2'>{historyCursor&&<Button variant='outline' disabled={busy} onClick={()=>loadHistory()}>Primeira página do histórico</Button>}{history.nextCursor&&<Button variant='outline' disabled={busy} onClick={()=>loadHistory(history.nextCursor??undefined)}>Próxima página do histórico</Button>}</div>
   </section>}
  </CardContent></Card>}
  {mode==='list'&&<Card><CardHeader><CardTitle>Busca e filtros</CardTitle></CardHeader><CardContent className='space-y-4'>
   <form onSubmit={search} aria-label='Filtrar clientes' className='space-y-3'>
    <div className='grid grid-cols-1 gap-3 sm:grid-cols-2 xl:grid-cols-4'>
     <div className='space-y-1'><Label htmlFor='customer-q'>Buscar</Label><Input id='customer-q' maxLength={100} value={draftFilters.q??''} placeholder='Nome, e-mail, cidade ou telefone' onChange={e=>setDraftFilters(f=>({...f,q:e.target.value}))}/></div>
     <div className='space-y-1'><Label htmlFor='customer-city'>Cidade</Label><Input id='customer-city' maxLength={100} value={draftFilters.city??''} onChange={e=>setDraftFilters(f=>({...f,city:e.target.value}))}/></div>
     <div className='space-y-1'><Label htmlFor='customer-uf'>UF</Label><select id='customer-uf' className='h-11 w-full rounded-md border border-border bg-surface px-3 text-sm' value={draftFilters.uf??''} onChange={e=>setDraftFilters(f=>({...f,uf:e.target.value||undefined}))}><option value=''>Todas</option>{ufs.map(uf=><option key={uf}>{uf}</option>)}</select></div>
     <div className='space-y-1'><Label htmlFor='customer-kind'>Tipo</Label><select id='customer-kind' className='h-11 w-full rounded-md border border-border bg-surface px-3 text-sm' value={draftFilters.kind??''} onChange={e=>setDraftFilters(f=>({...f,kind:(e.target.value||undefined) as Kind|undefined}))}><option value=''>Todos</option><option value='PERSON'>Pessoa física</option><option value='COMPANY'>Pessoa jurídica</option></select></div>
    </div>
    <div className='flex flex-wrap items-center gap-4 text-sm'><label className='flex items-center gap-2'><input type='checkbox' checked={!!draftFilters.favoriteOnly} onChange={e=>setDraftFilters(f=>({...f,favoriteOnly:e.target.checked}))}/>Somente favoritos</label>
     <CapabilityGate requires={['customer.read','customer.inactive.read']}><label className='flex items-center gap-2'><input type='checkbox' checked={!!draftFilters.includeInactive} onChange={e=>setDraftFilters(f=>({...f,includeInactive:e.target.checked}))}/>Incluir inativos cadastrais</label></CapabilityGate>
    </div>
    <div className='flex flex-wrap gap-2'><Button type='submit' disabled={locked}>Buscar</Button><Button type='button' variant='outline' disabled={locked} onClick={()=>{setDraftFilters(emptyFilters);setFilters({...emptyFilters});setTrail([undefined]);}}>Limpar filtros</Button></div>
   </form>
   <section aria-label='Lista de clientes' aria-busy={loading} className='space-y-3'>
    {loading?<><p role='status' className='text-sm text-text-muted'>Carregando clientes...</p><div aria-hidden className='space-y-2'><Skeleton className='h-16 w-full'/><Skeleton className='h-16 w-full'/></div></>:list&&list.items.length===0?<p className='rounded-md border border-border p-5 text-sm text-text-muted'>Nenhum cliente encontrado.</p>:list&&<ul className='divide-y divide-border rounded-md border border-border'>{list.items.map(c=><li key={c.id} className='flex flex-wrap items-center justify-between gap-3 p-4'><div className='min-w-0 flex-1'><p className='break-words font-medium'>{c.name}{c.favorite&&<span className='ml-2 text-xs text-text-muted'>· Favorito</span>}</p><p className='break-all text-sm text-text-muted'>{c.email??c.phone??'Contato não informado'}</p><p className='text-xs text-text-muted'>{[c.city,c.uf].filter(Boolean).join(' / ')||'Localidade não informada'} · {c.kind==='PERSON'?'Pessoa física':'Pessoa jurídica'}{!c.active?' · Inativo cadastral':''}</p></div><Button variant='outline' disabled={locked} aria-label={'Detalhes de '+c.name} onClick={()=>open(c.id)}>Detalhes</Button></li>)}</ul>}
    <div className='flex flex-wrap items-center justify-between gap-2'><p className='text-sm text-text-muted'>Página {trail.length}{list?' · '+list.items.length+' nesta página':''}</p><div className='flex gap-2'><Button variant='outline' disabled={locked||trail.length===1} onClick={()=>setTrail(t=>t.slice(0,-1))}>Anterior</Button><Button variant='outline' disabled={locked||!list?.nextCursor} onClick={()=>{if(list?.nextCursor)setTrail(t=>[...t,list.nextCursor!]);}}>Próxima</Button></div></div>
   </section>
  </CardContent></Card>}
 </div>;
}
function Access(){
 const {state,refresh}=usePermissions();
 const deadline=state.status==='rate-limited'?state.retryAt:null;
 const [now,setNow]=useState(0);
 useEffect(()=>{if(deadline===null)return;const tick=()=>setNow(Date.now());tick();const timer=window.setInterval(tick,1000);return()=>window.clearInterval(timer);},[deadline]);
 if(canAccess(state,['customer.read']))return <AuthorizedCustomers/>;
 const loading=state.status==='loading';
 const text=loading?'Verificando permissões...':state.status==='unauthenticated'?'Sessão expirada ou revogada. Entre novamente.':state.status==='rate-limited'?'Limite de consultas atingido. Aguarde antes de tentar novamente.':state.status==='unavailable'?'Serviço de autenticação ou clientes indisponível.': 'Acesso a clientes não autorizado.';
 return <div className='space-y-4'><h1 className='text-2xl font-semibold'>Clientes</h1><Card><CardContent className='space-y-3 pt-6'><p role={loading?'status':'alert'}>{text}</p>{loading?<Skeleton className='h-12 w-full'/>:state.status==='unauthenticated'?<Button asChild><Link href='/login'>Entrar novamente</Link></Button>:<Button variant='outline' disabled={deadline!==null&&now<deadline} onClick={()=>void refresh()}>Verificar novamente</Button>}</CardContent></Card></div>;
}
export function CustomersPage(){return <PermissionProvider><section aria-label='Clientes' className='mx-auto w-full max-w-5xl space-y-4 py-6'><Access/></section></PermissionProvider>;}
