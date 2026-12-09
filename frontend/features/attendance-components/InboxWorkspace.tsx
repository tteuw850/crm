'use client';
import {useState} from 'react';
import {canShowContent,deadlineLabel,filterRows,labels} from './model';
import type {AttendanceState,ConversationRow,Detail,Load} from './model';

type Props={
 list:Load<{items:readonly ConversationRow[];nextCursor:string|null}>;
 selectedId:string|null; detail:Load<Detail>|null;
 onSelect:(id:string)=>void; onReload:()=>void;
 onLoadMore?:(cursor:string)=>void;
 onHistoryMore?:(conversationId:string,cursor:string)=>void;
 onDownload?:(conversationId:string,attachmentId:string)=>void;
};
const panel='min-w-0 rounded-xl border border-slate-200 bg-white text-slate-900 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-100';
const field='w-full rounded-md border border-slate-400 bg-transparent px-3 py-2 text-sm';
const button='rounded-md border border-slate-400 px-3 py-2 text-sm hover:bg-slate-100 dark:hover:bg-slate-800 disabled:opacity-50';
const tones:Record<AttendanceState,string>={WAITING:'bg-amber-100 text-amber-900',IN_PROGRESS:'bg-emerald-100 text-emerald-900',ESCALATED:'bg-red-100 text-red-900',CLOSED:'bg-slate-200 text-slate-800'};
function Status({state}:{state:AttendanceState}){return <span className={'rounded-full px-2 py-1 text-xs font-medium '+tones[state]}>{labels[state]}</span>}
function Notice({text,error=false}:{text:string;error?:boolean}){return <p role={error?'alert':'status'} className="p-4 text-sm text-slate-600 dark:text-slate-300">{text}</p>}

/** Independent presentational workspace. No routes, HTTP requests, grant inference or external send. */
export function InboxWorkspace({list,selectedId,detail,onSelect,onReload,onLoadMore,onHistoryMore,onDownload}:Props){
 const [q,setQ]=useState('');const [state,setState]=useState<AttendanceState|'ALL'>('ALL');const [channel,setChannel]=useState('');
 const all=list.status==='ready'?list.data.items:[];
 const visible=filterRows(all,state,channel,q);
 const selected=visible.find(r=>r.id===selectedId);
 const data=detail?.status==='ready'?detail.data:undefined;
 const content=canShowContent(selected,data);
 return <section aria-label="Central de atendimento" className="space-y-3">
 <header className="flex flex-wrap items-center justify-between gap-2"><div><h1 className="text-xl font-semibold">Central de atendimento</h1><p className="text-sm text-slate-500">Consulta de atendimentos autorizados</p></div><button type="button" className={button} onClick={onReload}>Atualizar</button></header>
 <div className="grid gap-3 lg:grid-cols-[minmax(240px,0.9fr)_minmax(320px,1.8fr)] xl:grid-cols-[minmax(245px,0.9fr)_minmax(360px,1.8fr)_minmax(225px,0.85fr)]">
 <aside className={panel+' flex flex-col'} aria-label="Lista de conversas">
 <div className="space-y-2 border-b p-3"><h2 className="font-semibold">Conversas</h2>
 <label className="block text-sm">Pesquisar nos resultados carregados<input className={field} value={q} onChange={e=>setQ(e.target.value)} placeholder="Identificador, canal ou cliente autorizado"/></label>
 <div className="grid grid-cols-2 gap-2"><label className="text-sm">Estado<select className={field} value={state} onChange={e=>setState(e.target.value as AttendanceState|'ALL')}><option value="ALL">Todos</option>{Object.entries(labels).map(([k,v])=><option key={k} value={k}>{v}</option>)}</select></label>
 <label className="text-sm">Canal<select className={field} value={channel} onChange={e=>setChannel(e.target.value)}><option value="">Todos</option>{[...new Set(all.map(r=>r.channelLabel))].map(c=><option key={c}>{c}</option>)}</select></label></div></div>
 {list.status==='loading'?<Notice text="Carregando atendimentos…"/>:list.status==='error'?<Notice error text="Não foi possível carregar os atendimentos."/>:!visible.length?<Notice text="Nenhum atendimento encontrado."/>:
 <ul className="max-h-[65vh] divide-y overflow-y-auto">{visible.map(r=><li key={r.id}><button type="button" aria-pressed={r.id===selectedId} className={'w-full space-y-2 px-3 py-3 text-left hover:bg-slate-100 dark:hover:bg-slate-800 '+(r.id===selectedId?'bg-slate-100 dark:bg-slate-800':'')} onClick={()=>onSelect(r.id)}>
 <div className="flex flex-wrap items-center justify-between gap-2"><span className="font-medium">{r.metadataOnly?'Atendimento na fila':r.customerLabel||'Atendimento'}</span><Status state={r.state}/></div><p className="break-all text-xs text-slate-500">{r.id}</p><p className="text-sm">{r.channelLabel}{r.teamLabel?' · '+r.teamLabel:''}</p><p className="text-xs">{r.assigneeLabel||'Sem responsável'}</p></button></li>)}</ul>}
 {list.status==='ready'&&list.data.nextCursor&&onLoadMore&&<button className={button+' m-3'} type="button" onClick={()=>onLoadMore(list.data.nextCursor!)}>Carregar mais</button>}
 </aside>
 <main className={panel+' flex min-h-[420px] flex-col'} aria-label="Histórico de mensagens">
 <div className="border-b p-3"><h2 className="font-semibold">Histórico</h2>{selected&&<div className="mt-2 flex flex-wrap gap-2"><Status state={selected.state}/><span className="text-sm">Prazo da tentativa: {deadlineLabel(selected.deadlineAt)}</span>{selected.expiredAttempts!=null&&<span className="text-sm">Expirações: {selected.expiredAttempts}/3</span>}</div>}</div>
 {!selected?<Notice text="Selecione um atendimento."/>:selected.metadataOnly?<Notice text="Conteúdo protegido. Atendimento disponível somente como metadados até o aceite autorizado."/>:detail?.status==='loading'?<Notice text="Carregando histórico…"/>:detail?.status==='error'?<Notice error text="Não foi possível carregar o atendimento."/>:!content?<Notice text="Histórico indisponível para esta seleção ou autorização."/>:
 data.messages.status==='loading'?<Notice text="Carregando mensagens…"/>:data.messages.status==='error'?<Notice error text="Não foi possível carregar as mensagens."/>:!data.messages.data.items.length?<Notice text="Nenhuma mensagem disponível."/>:
 <div className="max-h-[65vh] flex-1 space-y-3 overflow-y-auto p-3">{data.messages.data.items.map(m=><article key={m.id} className={'max-w-[90%] rounded-xl border p-3 '+(m.direction==='OUTBOUND'?'ml-auto bg-emerald-50 dark:bg-slate-800':'mr-auto bg-slate-50 dark:bg-slate-800')}>
 {m.text&&<p className="whitespace-pre-wrap break-words text-sm">{m.text}</p>}
 {m.attachments.map(a=><button key={a.id} className={button+' my-1 block break-all'} disabled={!onDownload} type="button" onClick={()=>onDownload?.(selected.id,a.id)}>Anexo: {a.label}</button>)}
 <p className="mt-2 text-xs text-slate-500">{deadlineLabel(m.occurredAt)} · {m.status}</p></article>)}
 {data.messages.data.nextCursor&&onHistoryMore&&<button className={button} type="button" onClick={()=>onHistoryMore(selected.id,data.messages.status==='ready'?data.messages.data.nextCursor!: '')}>Carregar mais mensagens</button>}</div>}
 <p className="mt-auto border-t p-3 text-xs text-slate-500">Envio e comunicação externa não habilitados.</p>
 </main>
 <aside className={panel+' lg:col-span-2 xl:col-span-1'} aria-label="Dados comerciais">
 <div className="border-b p-3"><h2 className="font-semibold">Dados do atendimento</h2></div>
 {!selected?<Notice text="Nenhum atendimento selecionado."/>:<div className="space-y-3 p-3 text-sm"><dl className="space-y-2"><div><dt className="text-slate-500">Responsável</dt><dd>{selected.assigneeLabel||'Não atribuído'}</dd></div><div><dt className="text-slate-500">Equipe</dt><dd>{selected.teamLabel||'Não disponível'}</dd></div><div><dt className="text-slate-500">Canal</dt><dd>{selected.channelLabel}</dd></div></dl>
 <h3 className="border-t pt-3 font-medium">Cliente</h3>
 {!content?<p className="text-slate-500">Dados comerciais protegidos.</p>:data.customer.status==='loading'?<Notice text="Carregando cliente…"/>:data.customer.status==='error'?<Notice error text="Não foi possível consultar o cliente."/>:!data.customer.data?<p className="text-slate-500">Cliente não vinculado ou indisponível.</p>:<dl className="space-y-2"><div><dt className="text-slate-500">Nome</dt><dd>{data.customer.data.name}</dd></div><div><dt className="text-slate-500">Cidade / UF</dt><dd>{[data.customer.data.city,data.customer.data.uf].filter(Boolean).join(' / ')||'Não informado'}</dd></div><div><dt className="text-slate-500">Carteira</dt><dd>{data.customer.data.portfolioOwner||'Não disponível'}</dd></div><div><dt className="text-slate-500">Última compra</dt><dd>{data.customer.data.lastPurchase||'Não disponível'}</dd></div></dl>}</div>}
 </aside>
 </div></section>;
}
