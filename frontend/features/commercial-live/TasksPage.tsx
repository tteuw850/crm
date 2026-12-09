'use client';
import {useEffect,useState,type FormEvent} from 'react';
import {usePermissions} from '../permissions/PermissionProvider';
import {canAccess,type Capability} from '../permissions/permissions';
import {type Task,type TaskDraft,type TaskStatus,type Priority,type Page,type TaskHistory} from './work-client';
import {work,Gate,field,button,panel,fmt,useCommands,usePage,Assignees,Pagination,errorText} from './work-ui';
import {localToUtc} from '../commercial-preview/model';
const dateLocal=(v:string)=>new Intl.DateTimeFormat('sv-SE',{timeZone:'America/Sao_Paulo',year:'numeric',month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit',hourCycle:'h23'}).format(new Date(v)).replace(' ','T');
const empty={title:'',description:'',assigneeId:'',priority:'NORMAL' as Priority,dueAt:'',customerId:''};
const labels={OPEN:'Aberta',COMPLETED:'Concluída',CANCELLED:'Cancelada'} as const;
function Content(){
 const {state}=usePermissions();const can=(...caps:Capability[])=>canAccess(state,caps);
 const [q,setQ]=useState(''),[search,setSearch]=useState(''),[status,setStatus]=useState<TaskStatus|'OVERDUE'|''>(''),[priority,setPriority]=useState<Priority|''>(''),[cursor,setCursor]=useState<string|undefined>(),[revision,refresh]=useState(0);
 const [selection,setSelection]=useState<Task|null>(null),[mode,setMode]=useState<'create'|'edit'|'detail'|null>(null),[form,setForm]=useState(empty),[history,setHistory]=useState<Page<TaskHistory>|null>(null),[historyCursor,setHistoryCursor]=useState<string|undefined>(),[error,setError]=useState('');
 const list=usePage(s=>work.tasks({q:search,status:status==='OVERDUE'?'OPEN':status||undefined,overdue:status==='OVERDUE'?true:undefined,priority:priority||undefined,cursor,limit:50},s),[search,status,priority,cursor,revision]);
 const cmd=useCommands(()=>{setSelection(null);setMode(null);setHistory(null);setCursor(undefined);refresh(n=>n+1)});
 function start(){setSelection(null);setForm(empty);setMode('create');setError('')}
 async function open(id:string){setConfirmation(null);setMode(null);setHistory(null);setHistoryCursor(undefined);setError('');try{setSelection(await work.task(id));setMode('detail')}catch(e){setError(errorText(e))}}
 useEffect(()=>{if(!selection||!canAccess(state,['task.history.read']))return;const ac=new AbortController();setHistory(null);work.taskHistory(selection.id,historyCursor,ac.signal).then(p=>{if(!ac.signal.aborted)setHistory(p)}).catch(e=>{if(!ac.signal.aborted)setError(errorText(e))});return()=>ac.abort()},[selection,historyCursor,state]);
 function edit(t:Task){setForm({title:t.title,description:t.description??'',assigneeId:t.assigneeId,priority:t.priority,dueAt:dateLocal(t.dueAt),customerId:t.customerId??''});setMode('edit')}
 function save(e:FormEvent){e.preventDefault();const due=localToUtc(form.dueAt);if(!due){setError('Prazo inválido.');return}
 const draft:TaskDraft={title:form.title.trim(),description:form.description.trim()||null,assigneeId:form.assigneeId,priority:form.priority,dueAt:mode==='edit'&&selection&&form.dueAt===dateLocal(selection.dueAt)?selection.dueAt:due,customerId:form.customerId||null};
 setError('');if(mode==='create')void cmd.run(JSON.stringify(['create',draft]),(k,s)=>work.createTask(draft,k,s));else if(selection){const t=selection;void cmd.run(JSON.stringify(['edit',t.id,t.version,draft]),(k,s)=>work.editTask(t,draft,k,s))}}
 const [confirmation,setConfirmation]=useState<'complete'|'cancel'|null>(null);
 const rows=list.page?.items??[];
 return <section className="space-y-4 p-4"><div className="flex flex-wrap items-center justify-between gap-2"><h1 className="text-2xl font-semibold">Tarefas comerciais</h1>{can('task.create','task.assign')&&<button className={button} onClick={start}>Nova tarefa</button>}</div>
 <form onSubmit={e=>{e.preventDefault();setSearch(q.trim());setCursor(undefined)}} className="grid gap-2 md:grid-cols-4"><label>Busca<input className={field} value={q} onChange={e=>setQ(e.target.value)}/></label><label>Situação<select className={field} value={status} onChange={e=>{setStatus(e.target.value as typeof status);setCursor(undefined)}}><option value="">Todas</option><option value="OPEN">Abertas</option><option value="OVERDUE">Atrasadas</option><option value="COMPLETED">Concluídas</option><option value="CANCELLED">Canceladas</option></select></label><label>Prioridade<select className={field} value={priority} onChange={e=>{setPriority(e.target.value as typeof priority);setCursor(undefined)}}><option value="">Todas</option><option value="NORMAL">Normal</option><option value="URGENT">Urgente</option></select></label><button className={button} type="submit">Buscar</button></form>
 <button className={button} onClick={()=>{setSelection(null);setMode(null);refresh(n=>n+1)}}>Atualizar</button>
 {[list.error,cmd.error,error].filter(Boolean).map((x,i)=><p key={i} role="alert">{x}</p>)}{cmd.message&&<p role="status">{cmd.message}</p>}
 {list.loading?<p role="status">Carregando tarefas...</p>:list.page&&<><div className="grid gap-2 md:grid-cols-2">{rows.map(t=><article key={t.id} className={panel}><button className="text-left font-semibold break-words" onClick={()=>void open(t.id)}>{t.title}</button><p>{t.priority==='URGENT'?'Urgente':'Normal'} · {t.overdue?'Atrasada':labels[t.status]}</p><p>Vencimento: {fmt(t.dueAt)}</p></article>)}</div>{!rows.length&&<p>Nenhuma tarefa encontrada.</p>}<Pagination cursor={cursor} next={list.page.nextCursor} onChange={setCursor}/></>}
 {mode==='detail'&&selection&&<article className={panel+' space-y-3'}><h2 className="font-semibold">{selection.title}</h2><p className="whitespace-pre-wrap break-words">{selection.description??'Sem descrição'}</p><p>{selection.overdue?'Atrasada':labels[selection.status]} · versão {selection.version} · {fmt(selection.dueAt)}</p>
 {selection.status==='OPEN'&&<div className="flex flex-wrap gap-2">{can('task.update','task.assign')&&<button className={button} onClick={()=>edit(selection)}>Editar tarefa</button>}
 {can('task.complete')&&<button className={button} disabled={cmd.busy} onClick={()=>{setConfirmation('complete')}}>Concluir tarefa</button>}
 {can('task.cancel')&&<button className={button} disabled={cmd.busy} onClick={()=>{setConfirmation('cancel')}}>Cancelar tarefa</button>}</div>}
 {confirmation&&selection.status==='OPEN'&&can(confirmation==='complete'?'task.complete':'task.cancel')&&<div role="group" aria-label="Confirmar tarefa" className={panel}><p>Confirma {confirmation==='complete'?'conclusão':'cancelamento'}?</p><button className={button} disabled={cmd.busy} onClick={()=>{const action=confirmation;setConfirmation(null);void cmd.run(JSON.stringify([action,selection.id,selection.version]),(k,s)=>work.transitionTask(selection,action,k,s))}}>Confirmar tarefa</button><button className={button} onClick={()=>setConfirmation(null)}>Voltar</button></div>}
 {can('task.history.read')&&<section><h3 className="font-semibold">Histórico da tarefa</h3>{history?.items.map(h=><p key={h.id}>v{h.version} · {h.action} · {h.changedFields.join(', ')} · {fmt(h.occurredAt)}</p>)}<Pagination cursor={historyCursor} next={history?.nextCursor} onChange={setHistoryCursor}/></section>}
 <button className={button} onClick={()=>setMode(null)}>Fechar detalhes</button></article>}
 {(mode==='create'||mode==='edit')&&<form onSubmit={save} className={panel+' grid gap-3 md:grid-cols-2'}><h2 className="font-semibold md:col-span-2">{mode==='create'?'Cadastrar tarefa':'Editar tarefa'}</h2><label>Título<input className={field} maxLength={120} value={form.title} required onChange={e=>setForm({...form,title:e.target.value})}/></label>
 <label>Descrição<textarea className={field} maxLength={4000} value={form.description} onChange={e=>setForm({...form,description:e.target.value})}/></label>
 <Assignees module="tasks" value={form.assigneeId} team={mode==='edit'?selection?.teamId:undefined} onChange={id=>setForm({...form,assigneeId:id})}/>
 <label>Prioridade<select className={field} value={form.priority} onChange={e=>setForm({...form,priority:e.target.value as Priority})}><option value="NORMAL">Normal</option><option value="URGENT">Urgente</option></select></label><label>Vencimento (São Paulo)<input type="datetime-local" required className={field} value={form.dueAt} onChange={e=>setForm({...form,dueAt:e.target.value})}/></label>
 {can('task.customer.link','customer.read')&&<label>ID do cliente (opcional)<input className={field} value={form.customerId} onChange={e=>setForm({...form,customerId:e.target.value})}/></label>}
 <button className={button} type="submit" disabled={cmd.busy||!form.assigneeId}>Salvar tarefa</button><button className={button} type="button" disabled={cmd.busy} onClick={()=>setMode(null)}>Cancelar edição</button></form>}
 </section>
}
export function TasksPage(){return <Gate cap="task.read" title="Tarefas comerciais"><Content/></Gate>}
