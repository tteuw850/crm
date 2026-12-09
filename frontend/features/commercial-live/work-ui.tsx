'use client';
import {useEffect,useRef,useState,type ReactNode} from 'react';
import {PermissionProvider,usePermissions} from '../permissions/PermissionProvider';
import {canAccess,type Capability} from '../permissions/permissions';
import {AuthFailure} from '../login/auth-client';
import {createWorkClient,type Option,type Page} from './work-client';
export const work=createWorkClient();
export const field='rounded-md border border-border bg-surface p-2 w-full';
export const button='rounded-md border border-border bg-surface px-3 py-2 disabled:opacity-40';
export const panel='rounded-lg border border-border bg-surface p-4';
export const fmt=(v:string)=>new Intl.DateTimeFormat('pt-BR',{dateStyle:'short',timeStyle:'short',timeZone:'America/Sao_Paulo'}).format(new Date(v));
export function Gate({cap,children,title}:{cap:Capability;children:ReactNode;title:string}){
 return <PermissionProvider><Inner cap={cap} title={title}>{children}</Inner></PermissionProvider>
}
function Inner({cap,children,title}:{cap:Capability;children:ReactNode;title:string}){
 const {state,refresh}=usePermissions();
 return canAccess(state,[cap])?<>{children}</>:<section className="p-5"><h1 className="text-xl font-semibold">{title}</h1><p role={state.status==='loading'?'status':'alert'}>{state.status==='loading'?'Verificando acesso...':state.status==='unavailable'?'Backend indisponível.':'Acesso não autorizado ou sessão expirada.'}</p><button className={button} onClick={()=>void refresh()}>Verificar novamente</button></section>
}
export function errorText(e:unknown){const s=e instanceof AuthFailure?e.status:503;return s===400?'Dados inválidos.':s===401?'Sessão expirada.':s===403?'Operação não autorizada.':s===404?'Registro não encontrado ou fora do seu escopo.':s===409?'Conflito de versão ou operação. Atualize antes de editar.':s===429?'Muitas tentativas.':'Backend indisponível ou operação não confirmada.'}
export function useCommands(after:()=>void){
 const {invalidate}=usePermissions();const [busy,setBusy]=useState(false),[error,setError]=useState(''),[message,setMessage]=useState('');
 const receipt=useRef<{signature:string;key:string}|null>(null),lock=useRef(false),abort=useRef<AbortController|null>(null);
 useEffect(()=>()=>abort.current?.abort(),[]);
 async function run(signature:string,fn:(key:string,signal:AbortSignal)=>Promise<unknown>){
   if(lock.current)return;
   if(receipt.current?.signature!==signature)receipt.current={signature,key:crypto.randomUUID()};
   const ac=new AbortController();abort.current=ac;lock.current=true;setBusy(true);setError('');setMessage('');
   try{await fn(receipt.current.key,ac.signal);if(!ac.signal.aborted){receipt.current=null;setMessage('Operação concluída.');after()}}
   catch(e){if(!ac.signal.aborted){setError(errorText(e));if(e instanceof AuthFailure&&[401,403,429].includes(e.status))invalidate(e.status,e.retryAt);if(e instanceof AuthFailure&&e.status===409){receipt.current=null;after()}}}
   finally{lock.current=false;if(!ac.signal.aborted)setBusy(false)}
 }
 return {busy,error,message,run};
}
export function usePage<T>(load:(s:AbortSignal)=>Promise<Page<T>>,deps:readonly unknown[]){
 const [page,setPage]=useState<Page<T>|null>(null),[loading,setLoading]=useState(true),[error,setError]=useState('');
 const {invalidate}=usePermissions();
 useEffect(()=>{const ac=new AbortController();setPage(null);setLoading(true);setError('');
  load(ac.signal).then(v=>{if(!ac.signal.aborted)setPage(v)}).catch(e=>{if(!ac.signal.aborted){setError(errorText(e));if(e instanceof AuthFailure&&[401,403,429].includes(e.status))invalidate(e.status,e.retryAt)}}).finally(()=>{if(!ac.signal.aborted)setLoading(false)});return()=>ac.abort()
 // deps are explicitly supplied by callers
 // eslint-disable-next-line react-hooks/exhaustive-deps
 },deps);
 return {page,loading,error};
}
export function Assignees({module,value,onChange,team,disabled}:{module:'opportunities'|'tasks'|'imports'|'visits'|'aftersales';value:string;onChange:(id:string)=>void;team?:string;disabled?:boolean}){
 const [items,setItems]=useState<Option[]>([]),[cursor,setCursor]=useState<string|null>(null),[error,setError]=useState(''),[busy,setBusy]=useState(false);
 useEffect(()=>{const ac=new AbortController();setItems([]);setCursor(null);setError('');setBusy(true);work.assignees(module,undefined,ac.signal).then(p=>{if(!ac.signal.aborted){setItems(p.items);setCursor(p.nextCursor)}}).catch(e=>{if(!ac.signal.aborted)setError(errorText(e))}).finally(()=>{if(!ac.signal.aborted)setBusy(false)});return()=>ac.abort()},[module]);
 async function more(){if(!cursor||busy)return;setBusy(true);try{const p=await work.assignees(module,cursor);setItems(old=>[...old,...p.items.filter(x=>!old.some(y=>y.id===x.id))]);setCursor(p.nextCursor)}catch(e){setError(errorText(e))}finally{setBusy(false)}}
 const rows=items.filter(x=>!team||x.teamId===team);
 return <div><label>Responsável<select aria-label="Responsável" required className={field} value={value} onChange={e=>onChange(e.target.value)} disabled={disabled||busy}><option value="">Selecione</option>{value&&!rows.some(r=>r.id===value)&&<option value={value}>Responsável atual</option>}{rows.map(x=><option key={x.id} value={x.id}>{x.name}</option>)}</select></label>{error&&<p role="alert">{error}</p>}{cursor&&<button type="button" className={button} disabled={busy||disabled} onClick={()=>void more()}>Mais responsáveis</button>}</div>
}
export function Pagination({cursor,next,onChange}:{cursor?:string;next?:string|null;onChange:(c?:string)=>void}){
 return <div className="flex gap-2">{cursor&&<button type="button" className={button} onClick={()=>onChange(undefined)}>Primeira página</button>}{next&&<button type="button" className={button} onClick={()=>onChange(next)}>Próxima página</button>}</div>
}
