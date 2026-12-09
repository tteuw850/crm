'use client';
import {useEffect,useState,type FormEvent} from 'react';
import {usePermissions} from '../permissions/PermissionProvider';
import {canAccess} from '../permissions/permissions';
import {type IdentityUser,type IdentityRole,type IdentitySeller} from './work-client';
import {work,Gate,button,panel,field,usePage,Pagination,errorText,useCommands} from './work-ui';

const roles:Record<string,string>={MASTER:'Master',SUPERVISOR:'Supervisor',SELLER_INTERNAL:'Vendedor interno',SELLER_EXTERNAL:'Vendedor externo'};
const statuses:Record<IdentityUser['status'],string>={ACTIVE:'Ativo',DISABLED:'Desativado',PENDING_ACTIVATION:'Aguardando ativação'};
const routing={PARTICIPATING:'Participando',PAUSED:'Pausado',NOT_APPLICABLE:'Não aplicável'};
function PageStatus({loading,error,empty}:{loading:boolean;error:string;empty:boolean}){
 return <>{loading&&<p role="status">Carregando registros...</p>}{error&&<p role="alert">{error}</p>}{!loading&&!error&&empty&&<p>Nenhum registro encontrado.</p>}</>;
}
function Rename({name,label,save,after}:{name:string;label:string;save:(n:string,k:string,s:AbortSignal)=>Promise<unknown>;after:()=>void}){
 const [value,setValue]=useState(name);const cmd=useCommands(after);
 return <form className="space-y-1" onSubmit={e=>{e.preventDefault();if(value.trim()&&value.trim()!==name)void cmd.run(label+':'+value.trim(),(k,s)=>save(value.trim(),k,s))}}><label>{label}<input className={field} value={value} required maxLength={120} onChange={e=>setValue(e.target.value)}/></label><button className={button} disabled={cmd.busy||value.trim()===name}>Salvar nome</button>{cmd.error&&<p role="alert">{cmd.error}</p>}{cmd.message&&<p role="status">{cmd.message}</p>}</form>
}
function SellerActions({seller,after}:{seller:IdentitySeller;after:()=>void}){
 const cmd=useCommands(after);
 return <div className="space-y-1">{seller.type==='INTERNAL'&&seller.routingStatus==='PARTICIPATING'&&<button className={button} disabled={cmd.busy} onClick={()=>void cmd.run('pause:'+seller.id+':'+seller.version,(k,s)=>work.patchSeller(seller,{routingStatus:'PAUSED'},k,s))}>Pausar distribuição</button>}
 <button className={button} disabled={cmd.busy} onClick={()=>{if(window.confirm(seller.active?'Desativar perfil de vendedor?':'Ativar perfil existente?'))void cmd.run('active:'+seller.id+':'+seller.version,(k,s)=>work.patchSeller(seller,{active:!seller.active},k,s))}}>{seller.active?'Desativar perfil':'Ativar perfil'}</button>
 {cmd.error&&<p role="alert">{cmd.error}</p>}{cmd.message&&<p role="status">{cmd.message}</p>}<p className="text-xs">Participação ativa exige a política de distribuição existente.</p></div>
}
function TeamDirectory(){
 const {state}=usePermissions();const [cursor,setCursor]=useState<string|undefined>(),[rev,refresh]=useState(0);const r=usePage(s=>work.identityTeams(cursor,s),[cursor,rev]);
 return <section className="space-y-3" aria-label="Equipes"><h2 className="text-lg font-semibold">Equipes</h2><PageStatus loading={r.loading} error={r.error} empty={r.page?.items.length===0}/>{r.page&&<><ul className="space-y-2">{r.page.items.map(t=><li key={t.id} className={panel}><strong>{t.name}</strong><p>{t.active?'Ativa':'Inativa'} · Versão {t.version}</p><p className="break-all text-xs">{t.id}</p>{canAccess(state,['identity.team.manage'])&&<Rename key={t.id+":"+t.version} name={t.name} label="Nome da equipe" save={(n,k,s)=>work.patchTeam(t,{name:n},k,s)} after={()=>refresh(v=>v+1)}/>}</li>)}</ul><Pagination cursor={cursor} next={r.page.nextCursor} onChange={setCursor}/></>}</section>
}
function RolesDirectory(){
 const [rows,setRows]=useState<IdentityRole[]|null>(null),[error,setError]=useState(''),[loading,setLoading]=useState(true);
 const {invalidate}=usePermissions();
 useEffect(()=>{const ac=new AbortController();work.identityRoles(ac.signal).then(v=>{if(!ac.signal.aborted)setRows(v)}).catch(e=>{if(!ac.signal.aborted){setRows(null);setError(errorText(e));if(e.status===401||e.status===403||e.status===429)invalidate(e.status,e.retryAt)}}).finally(()=>{if(!ac.signal.aborted)setLoading(false)});return()=>ac.abort()},[invalidate]);
 return <section aria-label="Perfis" className="space-y-3"><h2 className="text-lg font-semibold">Perfis cadastrados</h2><PageStatus loading={loading} error={error} empty={rows?.length===0}/>{rows?.map(r=><article key={r.code} className={panel}><h3 className="font-semibold">{roles[r.code]??r.name}</h3><p>{r.permissionCodes.length} capacidades cadastradas no perfil</p><details><summary>Consultar capacidades (somente leitura)</summary><ul className="break-all text-sm">{r.permissionCodes.map(p=><li key={p}>{p}</li>)}</ul></details></article>)}</section>
}
function UsersDirectory(){
 const {state}=usePermissions();const [q,setQ]=useState(''),[status,setStatus]=useState<IdentityUser['status']|''>(''),[team,setTeam]=useState('');
 const [filters,setFilters]=useState<{q?:string;status?:IdentityUser['status'];teamId?:string}>({}),[cursor,setCursor]=useState<string|undefined>();
 const [rev,refresh]=useState(0);const r=usePage(s=>work.identityUsers({...filters,cursor},s),[filters,cursor,rev]);
 function search(e:FormEvent){e.preventDefault();setCursor(undefined);setFilters({q:q.trim()||undefined,status:status||undefined,teamId:team.trim()||undefined})}
 return <section aria-label="Usuários e vínculos" className="space-y-3"><h2 className="text-lg font-semibold">Usuários e vínculos</h2><form onSubmit={search} className={panel+' grid gap-2 sm:grid-cols-2'}>
  <label>Buscar usuário<input className={field} value={q} maxLength={100} onChange={e=>setQ(e.target.value)}/></label>
  <label>Situação<select className={field} value={status} onChange={e=>setStatus(e.target.value as IdentityUser['status']|'')}><option value="">Todas</option>{Object.entries(statuses).map(([k,v])=><option key={k} value={k}>{v}</option>)}</select></label>
  {canAccess(state,['identity.team.read'])&&<label>Identificador da equipe<input className={field} value={team} maxLength={36} pattern="[0-9a-fA-F-]{36}" onChange={e=>setTeam(e.target.value)}/></label>}
  <button className={button}>Pesquisar usuários</button></form>
  <PageStatus loading={r.loading} error={r.error} empty={r.page?.items.length===0}/>{r.page&&<><ul className="space-y-2">{r.page.items.map(u=><li key={u.id} className={panel}><strong>{u.name}</strong><p className="break-all">{u.email}</p><p>{u.roleCode?roles[u.roleCode]:'Sem perfil'} · {statuses[u.status]}</p><p className="break-all text-sm">Equipes: {u.teamIds.join(', ')||'Sem vínculo'}</p>{canAccess(state,['identity.user.manage'])&&<Rename key={u.id+':'+u.version} name={u.name} label="Nome do usuário" save={(n,k,s)=>work.patchUser(u,{name:n},k,s)} after={()=>refresh(v=>v+1)}/>}</li>)}</ul><Pagination cursor={cursor} next={r.page.nextCursor} onChange={setCursor}/></>}</section>
}
function SellersDirectory(){
 const {state,invalidate}=usePermissions();const [cursor,setCursor]=useState<string|undefined>(),[selected,setSelected]=useState<string|null>(null),[user,setUser]=useState<IdentityUser|null>(null),[error,setError]=useState(''),[loading,setLoading]=useState(false);
 const [rev,refresh]=useState(0);const r=usePage(s=>work.identitySellers(cursor,s),[cursor,rev]);
 useEffect(()=>{setUser(null);setError('');setLoading(false);if(!selected||!canAccess(state,['identity.user.read']))return;const ac=new AbortController();setLoading(true);work.identityUser(selected,ac.signal).then(v=>{if(!ac.signal.aborted)setUser(v)}).catch(e=>{if(!ac.signal.aborted){setError(errorText(e));if(e.status===401||e.status===403||e.status===429)invalidate(e.status,e.retryAt)}}).finally(()=>{if(!ac.signal.aborted)setLoading(false)});return()=>ac.abort()},[selected,state,invalidate]);
 return <section aria-label="Vendedores" className="space-y-3"><h2 className="text-lg font-semibold">Vendedores e distribuição</h2><PageStatus loading={r.loading} error={r.error} empty={r.page?.items.length===0}/>{r.page&&<><ul className="space-y-2">{r.page.items.map(s=><li key={s.id} className={panel}><strong>{s.type==='INTERNAL'?'Vendedor interno':'Vendedor externo'}</strong><p>{s.active?'Ativo':'Inativo'} · Distribuição: {routing[s.routingStatus]}</p><p className="break-all text-xs">Usuário: {s.userId}</p>{canAccess(state,['identity.user.read'])&&<button className={button} onClick={()=>setSelected(s.userId)}>Consultar vínculo do vendedor</button>}{canAccess(state,['identity.seller.manage'])&&<SellerActions key={s.id+':'+s.version} seller={s} after={()=>refresh(v=>v+1)}/>}</li>)}</ul><Pagination cursor={cursor} next={r.page.nextCursor} onChange={c=>{setSelected(null);setCursor(c)}}/></>}
 {selected&&<div className={panel}><PageStatus loading={loading} error={error} empty={!user}/>{user&&<><strong>{user.name}</strong><p>{statuses[user.status]} · {user.roleCode?roles[user.roleCode]:'Sem perfil'}</p><p className="break-all">Equipes: {user.teamIds.join(', ')||'Sem vínculo'}</p></>}<button className={button} onClick={()=>setSelected(null)}>Fechar vínculo</button></div>}</section>
}
function Admin(){
 const {state}=usePermissions();const [tab,setTab]=useState<'sellers'|'users'|'teams'|'roles'>('sellers');
 const tabs=[{id:'sellers',label:'Vendedores',cap:'identity.seller.read'},{id:'users',label:'Usuários e vínculos',cap:'identity.user.read'},{id:'teams',label:'Equipes',cap:'identity.team.read'},{id:'roles',label:'Perfis',cap:'identity.role.read'}] as const;
 return <section className="space-y-4 p-4"><h1 className="text-2xl font-semibold">Gestão de vendedores e equipes</h1><p className="text-sm text-text-muted">Consulta de identidades, vínculos e situação de distribuição. Nenhuma capacidade é concedida por esta tela.</p><nav aria-label="Gestão administrativa" className="flex flex-wrap gap-2">{tabs.filter(t=>canAccess(state,[t.cap])).map(t=><button key={t.id} className={button} aria-pressed={tab===t.id} onClick={()=>setTab(t.id)}>{t.label}</button>)}</nav>
 {tab==='sellers'&&canAccess(state,['identity.seller.read'])&&<SellersDirectory/>}
 {tab==='users'&&canAccess(state,['identity.user.read'])&&<UsersDirectory/>}
 {tab==='teams'&&canAccess(state,['identity.team.read'])&&<TeamDirectory/>}
 {tab==='roles'&&canAccess(state,['identity.role.read'])&&<RolesDirectory/>}
 </section>
}
export function IdentityAdminPage(){return <Gate cap="identity.seller.read" title="Gestão de vendedores e equipes"><Admin/></Gate>}
