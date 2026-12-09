'use client';
import {useState} from 'react';
import {pipeline,stageLabels,validateNotice,localToUtc,currentNotices,tasks,decodeCsv,importSummary,previewMatches,aftersales,campaigns} from './model';
import type {Opportunity,Stage,Outcome,Notice,NoticeDraft,Task,Preview,AfterSale,Campaign} from './model';

const NOW=Date.parse('2026-11-30T13:00:00Z');
const panel='rounded-xl border border-slate-200 bg-white p-4 text-slate-900 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-100';
const field='rounded-md border border-slate-400 bg-transparent px-3 py-2';
const button='rounded-md bg-slate-800 px-3 py-2 text-white disabled:opacity-40';
const DEMO_STAGES:Stage[]=stageLabels.map((label,i)=>({code:'demo-stage-'+(i+1),label}));
const DEMO_OPPS:Opportunity[]=[
 {id:'demo-op-1',title:'Demonstração de equipamento',stage:'demo-stage-1',outcome:'OPEN',version:0},
 {id:'demo-op-2',title:'Levantamento de área',stage:'demo-stage-2',outcome:'OPEN',version:0},
 {id:'demo-op-3',title:'Proposta de teste',stage:'demo-stage-3',outcome:'OPEN',version:0},
 {id:'demo-op-4',title:'Negociação simulada',stage:'demo-stage-4',outcome:'OPEN',version:0},
 {id:'demo-op-5',title:'Negócio exemplo concluído',stage:'demo-stage-4',outcome:'WON',version:1},
 {id:'demo-op-6',title:'Negócio exemplo perdido',stage:'demo-stage-2',outcome:'LOST',version:1},
];
const teamIds=['demo-team-a','demo-team-b'];
const teams=['Equipe A (demo)','Equipe B (demo)'];
const DEMO_NOTICES:Notice[]=[
 {id:'demo-notice-1',title:'Comunicado de exemplo',content:'Orientação comercial fictícia.',audience:'GLOBAL',teamIds:[],validFrom:'2026-11-30T11:00:00Z',validUntil:'2026-11-30T21:00:00Z'},
 {id:'demo-notice-2',title:'Reunião de exemplo',content:'Alinhamento da equipe A.',audience:'TEAMS',teamIds:[teamIds[0]],validFrom:'2026-11-30T11:00:00Z',validUntil:'2026-11-30T21:00:00Z'},
];
const DEMO_TASKS:Task[]=[
 {id:'demo-task-1',title:'Retornar contato fictício',status:'OPEN',priority:'URGENT',dueAt:'2026-11-30T12:00:00Z',assigneeId:'demo-seller-a'},
 {id:'demo-task-2',title:'Revisar proposta exemplo',status:'OPEN',priority:'NORMAL',dueAt:'2026-11-30T15:00:00Z',assigneeId:'demo-seller-a'},
 {id:'demo-task-3',title:'Tarefa concluída exemplo',status:'COMPLETED',priority:'NORMAL',dueAt:'2026-11-29T12:00:00Z',assigneeId:'demo-seller-b'},
];
const DEMO_AFTER:AfterSale[]=[
 {id:'demo-after-1',title:'Acompanhamento fictício',state:'PENDING',responsibleId:'demo-seller-a',saleId:'demo-sale-a',orderReference:null,tracking:null},
 {id:'demo-after-2',title:'Entrega de exemplo',state:'IN_PROGRESS',responsibleId:'demo-seller-b',saleId:'demo-sale-b',orderReference:'demo-order-b',tracking:{carrier:'Transportadora fictícia',trackingCode:'demo-code',trackingStatus:null}},
];
const DEMO_CAMPAIGNS:Campaign[]=[
 {id:'demo-campaign-1',name:'Campanha exemplo A',channel:'DEMO_CHANNEL',status:'DEMO_STATUS_A',startsOn:'2026-11-01',endsOn:'2026-11-30',assigneeId:'demo-seller-a'},
 {id:'demo-campaign-2',name:'Campanha exemplo B',channel:'DEMO_CHANNEL',status:'DEMO_STATUS_B',startsOn:'2026-12-01',endsOn:'2026-12-31',assigneeId:'demo-seller-b'},
];
const fmt=(v:string)=>new Intl.DateTimeFormat('pt-BR',{timeZone:'America/Sao_Paulo',dateStyle:'short',timeStyle:'short'}).format(new Date(v));
function Banner(){return <p role="note" className="mb-3 rounded-md bg-amber-100 p-2 text-sm text-amber-900">Prévia isolada · dados fictícios · nenhuma chamada ao CRM · relógio de teste: 30/11/2026 10h</p>}
export function PipelinePreview(){
 const [q,setQ]=useState('');const [outcome,setOutcome]=useState<Outcome|'ALL'>('ALL');
 const [selected,setSelected]=useState<string|null>(null);
 const board=pipeline(DEMO_OPPS,DEMO_STAGES,q,outcome);
 const visible=[...board.columns.flatMap(c=>c.items),...board.closed];
 const detail=visible.find(r=>r.id===selected);
 return <section className={panel}><Banner/><h2 className="text-xl font-semibold">Funil comercial</h2>
 <div className="my-3 flex flex-wrap gap-2"><label>Buscar <input className={field} value={q} onChange={e=>{setQ(e.target.value);setSelected(null)}}/></label>
 <label>Resultado <select className={field} value={outcome} onChange={e=>{setOutcome(e.target.value as Outcome|'ALL');setSelected(null)}}><option value="ALL">Todos</option><option value="OPEN">Abertos</option><option value="WON">Ganhos</option><option value="LOST">Perdidos</option></select></label></div>
 <div className="grid gap-3 md:grid-cols-2 xl:grid-cols-4">{board.columns.map(c=><article key={c.code} className={panel}><h3 className="font-semibold">{c.label}</h3><p>{c.items.length} nesta prévia</p>{c.items.map(r=><button type="button" key={r.id} className="my-2 block w-full rounded border p-2 text-left" onClick={()=>setSelected(r.id)}>{r.title}</button>)}{!c.items.length&&<p>Nenhuma oportunidade aberta.</p>}</article>)}</div>
 <h3 className="mt-4 font-semibold">Resultados finais (última etapa preservada)</h3>
 {board.closed.map(r=><button key={r.id} type="button" onClick={()=>setSelected(r.id)} className="my-2 block rounded border p-2">{r.title} — {r.outcome==='WON'?'Ganho':'Perdido'} · {r.lastStage}</button>)}
 {detail&&<aside className="mt-4 border-t pt-3"><h3>{detail.title}</h3><p>Versão: {detail.version} · {DEMO_STAGES.find(s=>s.code===detail.stage)?.label}</p></aside>}
 <p className="mt-3 text-sm">Movimentação, fechamento e indicadores financeiros não habilitados.</p></section>
}
export function NoticePreview(){
 const [title,setTitle]=useState('');const [content,setContent]=useState('');const [audience,setAudience]=useState<'GLOBAL'|'TEAMS'>('GLOBAL');
 const [targets,setTargets]=useState<string[]>([]);const [from,setFrom]=useState('2026-11-30T10:00');const [until,setUntil]=useState('2026-11-30T18:00');
 const [rows,setRows]=useState(DEMO_NOTICES);const [status,setStatus]=useState('');const [viewer,setViewer]=useState(teamIds[0]);
 const draft:NoticeDraft={title,content,audience,teamIds:targets,validFrom:localToUtc(from)??'',validUntil:localToUtc(until)??''};
 const errors=validateNotice(draft,teamIds,NOW);
 return <section className={panel}><Banner/><h2 className="text-xl font-semibold">Avisos internos</h2>
 <label className="my-2 block">Equipe simulada de leitura <select className={field} value={viewer} onChange={e=>setViewer(e.target.value)}>{teamIds.map((id,i)=><option key={id} value={id}>{teams[i]}</option>)}</select></label>
 {currentNotices(rows,NOW,[viewer]).map(r=><article key={r.id} className={'mb-2 '+panel}><h3>{r.title}</h3><p className="whitespace-pre-wrap">{r.content}</p><small>{r.audience==='GLOBAL'?'Global':'Por equipe'} · até {fmt(r.validUntil)}</small></article>)}
 <form className="grid gap-2" onSubmit={e=>{e.preventDefault();if(errors.length){setStatus('Confira os campos.');return}setRows(previous=>[...previous,{...draft,teamIds:[...draft.teamIds],id:'demo-'+crypto.randomUUID()}]);setTitle('');setContent('');setStatus('Simulação local concluída. Nada foi publicado no CRM.')}}>
 <h3 className="font-semibold">Simular novo aviso (sem permissão real)</h3>
 <label>Título <input className={field+' w-full'} value={title} maxLength={120} onChange={e=>setTitle(e.target.value)} required/></label>
 <label>Conteúdo <textarea className={field+' w-full'} value={content} maxLength={4000} onChange={e=>setContent(e.target.value)} required/></label>
 <label>Público <select className={field} value={audience} onChange={e=>{setAudience(e.target.value as 'GLOBAL'|'TEAMS');setTargets([])}}><option value="GLOBAL">Global</option><option value="TEAMS">Equipes</option></select></label>
 {audience==='TEAMS'&&<fieldset><legend>Destinatários fictícios</legend>{teamIds.map((id,i)=><label key={id} className="block"><input type="checkbox" checked={targets.includes(id)} onChange={e=>setTargets(prev=>e.target.checked?[...prev,id]:prev.filter(t=>t!==id))}/> {teams[i]}</label>)}</fieldset>}
 <label>Início (São Paulo) <input className={field} type="datetime-local" value={from} onChange={e=>setFrom(e.target.value)} required/></label>
 <label>Fim (São Paulo) <input className={field} type="datetime-local" value={until} onChange={e=>setUntil(e.target.value)} required/></label>
 <button className={button} type="submit" disabled={errors.length>0}>Simular publicação</button><p role="status">{status}</p></form></section>
}
export function TaskPreview(){
 const [status,setStatus]=useState<'ALL'|Task['status']|'OVERDUE'>('ALL');const [priority,setPriority]=useState<'ALL'|Task['priority']>('ALL');const [q,setQ]=useState('');
 const rows=tasks(DEMO_TASKS,NOW,status,priority,q);
 return <section className={panel}><Banner/><h2 className="text-xl font-semibold">Tarefas</h2>
 <label>Busca <input className={field} value={q} onChange={e=>setQ(e.target.value)}/></label>
 <label>Estado <select className={field} value={status} onChange={e=>setStatus(e.target.value as typeof status)}>{['ALL','OPEN','OVERDUE','COMPLETED','CANCELLED'].map(s=><option key={s}>{s}</option>)}</select></label>
 <label>Prioridade <select className={field} value={priority} onChange={e=>setPriority(e.target.value as typeof priority)}>{['ALL','NORMAL','URGENT'].map(s=><option key={s}>{s}</option>)}</select></label>
 <ul>{rows.map(r=><li key={r.id} className="border-b py-2">{r.title} · {r.priority==='URGENT'?'Urgente':'Normal'} · {r.overdue?'Atrasada':r.status} · {fmt(r.dueAt)}</li>)}</ul>{!rows.length&&<p>Nenhuma tarefa.</p>}</section>
}
const EXAMPLE='name,phone\nLead ficticio,+5537999990000';
export function CsvPreview(){
 const [csv,setCsv]=useState(EXAMPLE);const [p,setP]=useState<Preview|null>(null);const [snapshot,setSnapshot]=useState('');const [message,setMessage]=useState('');
 function simulate(){
  setP(null);setSnapshot('');setMessage('');
  try{decodeCsv(new TextEncoder().encode(csv));if(csv!==EXAMPLE){setMessage('Somente o exemplo sintético pode ser simulado. A validação real exige o backend.');return}
   setP({rows:[{row:2,status:'READY'}],ready:1,duplicates:0,blocked:0,token:'synthetic-token'});setSnapshot(csv);
  }catch{setMessage('CSV inválido ou acima do limite de 48 KiB.')}
 }
 return <section className={panel}><Banner/><h2 className="text-xl font-semibold">Importação CSV</h2>
 <label>CSV de exemplo (não use dados reais)<textarea className={field+' w-full'} value={csv} onChange={e=>{setCsv(e.target.value);setP(null);setSnapshot('');setMessage('')}}/></label>
 <button type="button" className={button} onClick={simulate}>Simular prévia</button>
 {p&&<><p>{importSummary(p).ready} pronta · {p.duplicates} duplicadas · {p.blocked} bloqueadas</p><ul>{p.rows.map(r=><li key={r.row}>Linha {r.row} — {r.status}</li>)}</ul></>}
 <button type="button" className={button} disabled={!p||!previewMatches(csv,snapshot,p)} onClick={()=>{setP(null);setSnapshot('');setMessage('Simulação encerrada; nenhum lead criado.')}}>Simular confirmação</button><p role="status">{message}</p></section>
}
export function AfterSalesPreview(){
 const [state,setState]=useState<'ALL'|AfterSale['state']>('ALL');const [q,setQ]=useState('');
 return <section className={panel}><Banner/><h2 className="text-xl font-semibold">Pós-venda</h2><label>Busca <input className={field} value={q} onChange={e=>setQ(e.target.value)}/></label>
 <label>Estado <select className={field} value={state} onChange={e=>setState(e.target.value as typeof state)}>{['ALL','PENDING','IN_PROGRESS','COMPLETED'].map(s=><option key={s}>{s}</option>)}</select></label>
 <ul>{aftersales(DEMO_AFTER,state,'',q).map(r=><li key={r.id} className="border-b py-2"><strong>{r.title}</strong> · {r.state}<p>Pedido: {r.orderReference??'Não vinculado'}</p><p>Rastreio: {r.tracking?.trackingCode??'Não disponível'}</p></li>)}</ul></section>
}
export function CampaignPreview(){
 const [day,setDay]=useState('');const [q,setQ]=useState('');
 return <section className={panel}><Banner/><h2 className="text-xl font-semibold">Campanhas</h2><label>Busca <input className={field} value={q} onChange={e=>setQ(e.target.value)}/></label>
 <label>Vigência em <input className={field} type="date" value={day} onChange={e=>setDay(e.target.value)}/></label>
 <ul>{campaigns(DEMO_CAMPAIGNS,day,q).map(r=><li key={r.id} className="border-b py-2">{r.name} · {r.startsOn} a {r.endsOn} · {r.status}</li>)}</ul><p>Conversão, vendas e disparos não habilitados.</p></section>
}
