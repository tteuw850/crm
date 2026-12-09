'use client';
import {useEffect,useRef,useState,type FormEvent} from 'react';
import {PermissionProvider,usePermissions} from '../permissions/PermissionProvider';
import {canAccess} from '../permissions/permissions';
import {AuthFailure} from '../login/auth-client';
import {createCommercialClient,type Draft,type Notice,type Page} from './client';
import {localToUtc} from '../commercial-preview/model';
const client=createCommercialClient();
const field='rounded-md border border-border bg-surface p-2 w-full';
const button='rounded-md bg-accent text-accent-foreground px-3 py-2 disabled:opacity-40';
const format=(s:string)=>new Intl.DateTimeFormat('pt-BR',{dateStyle:'short',timeStyle:'short',timeZone:'America/Sao_Paulo'}).format(new Date(s));
function Content(){
 const {state,invalidate}=usePermissions();
 const [history,setHistory]=useState(false),[cursor,setCursor]=useState<string|undefined>(),[page,setPage]=useState<Page<Notice>|null>(null),[revision,refresh]=useState(0),[error,setError]=useState(''),[loading,setLoading]=useState(true);
 const [title,setTitle]=useState(''),[content,setContent]=useState(''),[audience,setAudience]=useState<'GLOBAL'|'TEAMS'>('GLOBAL'),[targets,setTargets]=useState<string[]>([]),[from,setFrom]=useState(''),[until,setUntil]=useState('');
 const [teams,setTeams]=useState<{id:string;name:string;active:boolean}[]>([]),[teamsError,setTeamsError]=useState(''),[teamCursor,setTeamCursor]=useState<string|null>(null),[busy,setBusy]=useState(false),[notice,setNotice]=useState('');
 const command=useRef<{body:string;key:string}|null>(null),lock=useRef(false),write=useRef<AbortController|null>(null);
 const global=canAccess(state,['notice.publish','notice.publish.global']),targeted=canAccess(state,['notice.publish','notice.publish.team','identity.team.read']);
 const canHistory=canAccess(state,['notice.history.read']);
 useEffect(()=>{const ac=new AbortController();setLoading(true);setError('');setPage(null);
 client.notices(history,cursor,ac.signal).then(p=>{if(!ac.signal.aborted)setPage(p)}).catch(e=>{if(!ac.signal.aborted){setError('Não foi possível consultar avisos.');if(e instanceof AuthFailure&&[401,403,429].includes(e.status))invalidate(e.status,e.retryAt)}}).finally(()=>{if(!ac.signal.aborted)setLoading(false)});return()=>ac.abort()},[history,cursor,revision,invalidate]);
 useEffect(()=>{if(!targeted)return;const ac=new AbortController();client.teams(undefined,ac.signal).then(p=>{if(!ac.signal.aborted){setTeams(p.items.filter(t=>t.active));setTeamCursor(p.nextCursor)}}).catch(()=>{if(!ac.signal.aborted)setTeamsError('Equipes indisponíveis.');});return()=>ac.abort()},[targeted]);
 useEffect(()=>()=>write.current?.abort(),[]);
 async function moreTeams(){if(!teamCursor||busy)return;setBusy(true);try{const p=await client.teams(teamCursor);setTeams(t=>[...t,...p.items.filter(x=>x.active&&!t.some(y=>x.id===y.id))]);setTeamCursor(p.nextCursor)}catch{setTeamsError('Equipes indisponíveis.')}finally{setBusy(false)}}
 async function publish(e:FormEvent){
  e.preventDefault();if(lock.current)return;
  const validFrom=localToUtc(from),validUntil=localToUtc(until);
  if(!title.trim()||!content.trim()||!validFrom||!validUntil||validUntil<=validFrom||audience==='GLOBAL'&&!global||audience==='TEAMS'&&(!targeted||!targets.length||targets.length>10)){setError('Confira os campos e destinatários.');return}
  const d:Draft={title:title.trim(),content:content.trim(),audience,teamIds:audience==='GLOBAL'?[]:targets,validFrom,validUntil};
  const body=JSON.stringify(d);if(command.current?.body!==body)command.current={body,key:crypto.randomUUID()};
  lock.current=true;setBusy(true);setError('');setNotice('');const ac=new AbortController();write.current=ac;
  try{await client.publish(d,command.current.key,ac.signal);if(!ac.signal.aborted){command.current=null;setTitle('');setContent('');setTargets([]);setHistory(false);setCursor(undefined);refresh(n=>n+1);setNotice('Aviso publicado.')}}catch(e){if(!ac.signal.aborted){setError(e instanceof AuthFailure&&e.status===409?'Conflito de publicação.':'Publicação não confirmada. Confira ou tente novamente com os mesmos dados.');if(e instanceof AuthFailure&&[401,403,429].includes(e.status))invalidate(e.status,e.retryAt)}}finally{lock.current=false;if(!ac.signal.aborted)setBusy(false)}
 }
 return <section aria-label="Avisos internos" className="mx-auto max-w-5xl space-y-4 py-6"><h1 className="text-2xl font-semibold">Avisos internos</h1>
 <div className="flex flex-wrap gap-2"><button className={button} onClick={()=>{setHistory(false);setCursor(undefined)}}>Vigentes</button>{canHistory&&<button className={button} onClick={()=>{setHistory(true);setCursor(undefined)}}>Histórico</button>}<button className={button} onClick={()=>refresh(n=>n+1)}>Atualizar</button></div>
 {error&&<p role="alert">{error}</p>}{notice&&<p role="status">{notice}</p>}
 {loading?<p role="status">Carregando avisos...</p>:page&&page.items.length===0?<p>Nenhum aviso encontrado.</p>:page?.items.map(n=><article key={n.id} className="rounded-lg border border-border bg-surface p-4"><h2 className="font-semibold break-words">{n.title}</h2><p className="whitespace-pre-wrap break-words">{n.content}</p><p className="text-sm text-text-muted">{n.audience==='GLOBAL'?'Global':'Equipe'} · {format(n.validFrom)} até {format(n.validUntil)}</p></article>)}
 {cursor&&<button onClick={()=>setCursor(undefined)}>Primeira página</button>}{page?.nextCursor&&<button onClick={()=>setCursor(page.nextCursor??undefined)}>Próxima página</button>}
 {(global||targeted)&&<form onSubmit={publish} className="grid gap-3 rounded-lg border border-border bg-surface p-4"><h2 className="font-semibold">Publicar aviso</h2>
 <label>Título<input className={field} maxLength={120} required value={title} onChange={e=>setTitle(e.target.value)}/></label>
 <label>Conteúdo<textarea className={field} maxLength={4000} required value={content} onChange={e=>setContent(e.target.value)}/></label>
 <label>Destinatários<select className={field} value={audience} onChange={e=>{setAudience(e.target.value as typeof audience);setTargets([])}}><option value="GLOBAL" disabled={!global}>Global</option><option value="TEAMS" disabled={!targeted}>Equipes</option></select></label>
 {audience==='TEAMS'&&<fieldset><legend>Equipes autorizadas (até 10)</legend>{teamsError&&<p role="alert">{teamsError}</p>}{teams.map(t=><label key={t.id} className="block"><input type="checkbox" checked={targets.includes(t.id)} disabled={targets.length>=10&&!targets.includes(t.id)} onChange={e=>setTargets(old=>e.target.checked?[...old,t.id]:old.filter(x=>x!==t.id))}/> {t.name}</label>)}{teamCursor&&<button type="button" disabled={busy} onClick={()=>void moreTeams()}>Carregar mais equipes</button>}</fieldset>}
 <label>Início (São Paulo)<input className={field} type="datetime-local" value={from} required onChange={e=>setFrom(e.target.value)}/></label>
 <label>Fim (São Paulo)<input className={field} type="datetime-local" value={until} required onChange={e=>setUntil(e.target.value)}/></label>
 <button className={button} type="submit" disabled={busy}>{busy?'Publicando...':'Publicar'}</button></form>}
 </section>
}
function Gate(){const {state,refresh}=usePermissions();return canAccess(state,['notice.read'])?<Content/>:<section className="p-5"><h1 className="text-xl font-semibold">Avisos internos</h1><p role={state.status==='loading'?'status':'alert'}>{state.status==='loading'?'Verificando acesso...':state.status==='unavailable'?'Backend indisponível.':'Acesso não autorizado ou sessão expirada.'}</p><button onClick={()=>void refresh()}>Verificar novamente</button></section>}
export function NoticesPage(){return <PermissionProvider><Gate/></PermissionProvider>}
