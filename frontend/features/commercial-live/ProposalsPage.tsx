'use client';
import {useState,useEffect,useLayoutEffect,useSyncExternalStore,type FormEvent} from 'react';
import {RevisionSelection,sameTarget} from './revision-selection';
import {AuthFailure} from '../login/auth-client';
import {usePermissions} from '../permissions/PermissionProvider';
import {canAccess,type Capability} from '../permissions/permissions';
import {createCustomerClient} from '../customers/customer-client';
import {createProposalClient,formatMoney,proposalStates,type Draft,type Proposal,type ProposalState,type Revision,type Payment,type Destination} from './proposal-client';
import {work,Gate,field,button,panel,fmt,usePage,useCommands,Pagination,errorText,Assignees} from './work-ui';
const api=createProposalClient(),customers=createCustomerClient();
const labels:Record<ProposalState,string>={DRAFT:'Rascunho',WAITING:'Aguardando',COUNTEROFFER:'Contraproposta',ACCEPTED:'Aceita',REJECTED:'Recusada'};
const newLine=()=>({description:'',quantity:'1',unitValue:''});
const cash=():Payment=>({kind:'CASH',installments:null,details:null});
const empty=():Draft=>({title:'',validUntil:null,discount:'0.00',items:[newLine()],payment:cash()});
function RevisionView({r}:{r:Revision}){
 return <section className={panel+' space-y-3'} aria-label={'Revisão '+r.revision}>
  <h3 className="font-semibold">{r.terms.title} · Revisão {r.revision}</h3>{r.commercialNumber&&<p>Proposta nº {r.commercialNumber}</p>}{r.terms.payment&&<p>Pagamento: {r.terms.payment.kind==='CASH'?'À vista':r.terms.payment.kind==='INSTALLMENTS'?r.terms.payment.installments+' parcelas':r.terms.payment.details}</p>}<p>Validade: {r.terms.validUntil??'Não informada'} · Criada em {fmt(r.createdAt)}</p>
  <div className="overflow-x-auto"><table className="w-full text-left text-sm"><thead><tr><th>Produto / descrição</th><th>Quantidade</th><th>Unitário</th><th>Subtotal</th></tr></thead><tbody>{r.terms.items.map((i,n)=><tr key={n} className="border-t border-border"><td className="py-2 pr-2 break-words">{i.description}</td><td className="whitespace-nowrap pr-2">{i.quantity}</td><td className="whitespace-nowrap pr-2">{formatMoney(i.unitValue)}</td><td className="whitespace-nowrap">{formatMoney(i.subtotal)}</td></tr>)}</tbody></table></div>
  <dl className="space-y-1 text-right"><div>Subtotal: {formatMoney(r.terms.subtotal)}</div><div>Desconto: {formatMoney(r.terms.discount)}</div><div className="text-xl font-semibold">Total: {formatMoney(r.terms.total)}</div></dl>
 </section>
}
function Links({customer,opportunity,owner,onCustomer,onOpportunity}:{customer:string;opportunity:string;owner:string;onCustomer:(id:string)=>void;onOpportunity:(id:string)=>void}){
 const {state}=usePermissions();const cr=canAccess(state,['customer.read']),or=canAccess(state,['opportunity.read']);
 const [cc,setCc]=useState<string|undefined>(),[oc,setOc]=useState<string|undefined>();
 const c=usePage(s=>cr?customers.list({limit:20,cursor:cc},s):Promise.resolve({items:[],nextCursor:null}),[cc,cr]);
 const o=usePage(s=>or?work.opportunities({limit:20,cursor:oc,assigneeId:owner||undefined},s):Promise.resolve({items:[],nextCursor:null}),[oc,or,owner]);
 return <div className="grid gap-3 sm:grid-cols-2">
 {cr&&<div><label>Cliente vinculado<select className={field} aria-label="Cliente da proposta" value={customer} onChange={e=>onCustomer(e.target.value)}><option value="">Sem vínculo</option>{customer&&!c.page?.items.some(x=>x.id===customer)&&<option value={customer}>Cliente selecionado</option>}{c.page?.items.filter(x=>x.active&&(!owner||x.ownerUserId===owner)).map(x=><option key={x.id} value={x.id}>{x.name}</option>)}</select></label>{c.loading&&<p role="status">Carregando clientes...</p>}{c.error&&<p role="alert">{c.error}</p>}<Pagination cursor={cc} next={c.page?.nextCursor} onChange={setCc}/></div>}
 {or&&<div><label>Oportunidade vinculada<select className={field} aria-label="Oportunidade da proposta" value={opportunity} onChange={e=>onOpportunity(e.target.value)}><option value="">Sem vínculo</option>{opportunity&&!o.page?.items.some(x=>x.id===opportunity)&&<option value={opportunity}>Oportunidade selecionada</option>}{o.page?.items.filter(x=>!customer||!x.customerId||x.customerId===customer).map(x=><option key={x.id} value={x.id}>{x.title}</option>)}</select></label>{o.loading&&<p role="status">Carregando oportunidades...</p>}{o.error&&<p role="alert">{o.error}</p>}<Pagination cursor={oc} next={o.page?.nextCursor} onChange={setOc}/></div>}
 </div>
}
function Editor({p,done,cancel}:{p:Proposal|null;done:()=>void;cancel:()=>void}){
 const {state}=usePermissions();const can=(...caps:Capability[])=>canAccess(state,caps);
 const [d,setD]=useState<Draft>(()=>p?{title:p.currentRevision.terms.title,validUntil:p.currentRevision.terms.validUntil,discount:p.currentRevision.terms.discount,payment:p.currentRevision.terms.payment??cash(),items:p.currentRevision.terms.items.map(({description,quantity,unitValue})=>({description,quantity,unitValue}))}:empty());
 const [owner,setOwner]=useState(''),[customer,setCustomer]=useState(''),[opportunity,setOpportunity]=useState('');const cmd=useCommands(done);
 function save(e:FormEvent){e.preventDefault();if(!(p?can('proposal.revise'):can('proposal.create')))return;const terms={...d,title:d.title.trim(),items:d.items.map(x=>({...x,description:x.description.trim()}))};
  const input={...terms,...(owner?{assigneeId:owner}:{}),...(customer?{customerId:customer}:{}),...(opportunity?{opportunityId:opportunity}:{})};
  void cmd.run(JSON.stringify([p?.id,p?.version,input]),(k,s)=>p?api.revise(p,terms,k,s):api.create(input,k,s));}
 return <form onSubmit={save} className={panel+' space-y-4'}><h2 className="text-lg font-semibold">{p?'Criar nova revisão':'Nova proposta'}</h2>
 <label>Título da proposta<input aria-label="Título da proposta" className={field} required maxLength={120} value={d.title} onChange={e=>setD({...d,title:e.target.value})}/></label>
 {!p&&can('proposal.assign','opportunity.assign')&&<Assignees module="opportunities" value={owner} onChange={v=>{setOwner(v);setCustomer('');setOpportunity('')}}/>}
 {!p&&<Links owner={owner} customer={customer} opportunity={opportunity} onCustomer={v=>{setCustomer(v);setOpportunity('')}} onOpportunity={setOpportunity}/>}
 <div className="grid gap-3 sm:grid-cols-2"><label>Validade (padrão de 15 dias se não informada)<input aria-label="Validade da proposta" type="date" className={field} value={d.validUntil??''} onChange={e=>setD({...d,validUntil:e.target.value||null})}/></label><label>Desconto absoluto (BRL)<input aria-label="Desconto absoluto" className={field} inputMode="decimal" pattern="[0-9]{1,16}([.][0-9]{1,2})?" required value={d.discount} onChange={e=>setD({...d,discount:e.target.value})}/></label></div>
 <div className="grid gap-3 sm:grid-cols-2"><label>Condição de pagamento<select aria-label="Condição de pagamento" className={field} value={d.payment?.kind??'CASH'} onChange={e=>{const kind=e.target.value as Payment['kind'];setD({...d,payment:{kind,installments:kind==='INSTALLMENTS'?2:null,details:kind==='CUSTOM'?'':null}})}}><option value="CASH">À vista</option><option value="INSTALLMENTS">Parcelado</option><option value="CUSTOM">Personalizado</option></select></label>
 {d.payment?.kind==='INSTALLMENTS'&&<label>Número de parcelas<input aria-label="Número de parcelas" type="number" min={2} max={2147483647} step={1} required className={field} value={d.payment.installments??''} onChange={e=>setD({...d,payment:{kind:'INSTALLMENTS',installments:e.target.value?Number(e.target.value):null,details:null}})}/></label>}
 {d.payment?.kind==='CUSTOM'&&<label>Condições personalizadas<textarea aria-label="Condições personalizadas" required maxLength={240} className={field} value={d.payment.details??''} onChange={e=>setD({...d,payment:{kind:'CUSTOM',installments:null,details:e.target.value}})}/></label>}</div>
 <div className="space-y-3">{d.items.map((item,n)=><fieldset key={n} className="grid gap-2 rounded-md border border-border p-3 sm:grid-cols-3"><legend>Item {n+1}</legend>
 <label>Descrição<input aria-label={'Descrição item '+(n+1)} className={field} required maxLength={240} value={item.description} onChange={e=>setD({...d,items:d.items.map((x,i)=>i===n?{...x,description:e.target.value}:x)})}/></label>
 <label>Quantidade<input aria-label={'Quantidade item '+(n+1)} className={field} required inputMode="decimal" pattern="[0-9]{1,9}([.][0-9]{1,3})?" value={item.quantity} onChange={e=>setD({...d,items:d.items.map((x,i)=>i===n?{...x,quantity:e.target.value}:x)})}/></label>
 <label>Valor unitário (BRL)<input aria-label={'Valor unitário item '+(n+1)} className={field} required inputMode="decimal" pattern="[0-9]{1,16}([.][0-9]{1,2})?" value={item.unitValue} onChange={e=>setD({...d,items:d.items.map((x,i)=>i===n?{...x,unitValue:e.target.value}:x)})}/></label>
 {d.items.length>1&&<button type="button" className={button} onClick={()=>setD({...d,items:d.items.filter((_,i)=>i!==n)})}>Remover item {n+1}</button>}</fieldset>)}</div>
 <button type="button" className={button} disabled={d.items.length>=100} onClick={()=>setD({...d,items:[...d.items,newLine()]})}>Adicionar item</button>
 <p className="text-sm text-text-muted">O servidor calcula os valores exatos e valida a política comercial. Nenhum total é enviado pelo formulário. Sem impostos, frete ou juros calculados automaticamente.</p>
 {cmd.error&&<p role="alert">{cmd.error}</p>}<div className="flex gap-2"><button className={button} disabled={cmd.busy}>Salvar proposta</button><button type="button" className={button} onClick={cancel}>Cancelar</button></div>
 </form>
}
function DispatchPanel({p,terminal}:{p:Proposal;terminal:boolean}){
 const [cursor,setCursor]=useState<string|undefined>(),[historyCursor,setHistoryCursor]=useState<string|undefined>(),[refresh,setRefresh]=useState(0),[selected,setSelected]=useState(''),[intent,setIntent]=useState(false);
 const active=!terminal&&!!p.customerId;
 const destinations=usePage(s=>active?api.destinations(p.id,cursor,s):Promise.resolve({items:[],nextCursor:null}),[p.id,p.version,active,cursor,refresh]);
 const history=usePage(s=>api.dispatches(p.id,historyCursor,s),[p.id,historyCursor,refresh]);
 const cmd=useCommands(()=>{setSelected('');setIntent(false);setHistoryCursor(undefined);setRefresh(n=>n+1)});
 const current=history.page?.items.filter(x=>x.revision===p.currentRevision.revision).at(-1);
 const destination=destinations.page?.items.find(x=>x.conversationId===selected);
 const completeHistory=!history.loading&&!history.error&&!!history.page&&!history.page.nextCursor&&(!historyCursor||!!current);
 const eligible=!!current&&['DONE','DEAD'].includes(current.state);
 const canSend=active&&completeHistory&&!!destination&&!destinations.loading&&!destinations.error&&!cmd.busy&&(!current||(eligible&&intent&&destination.conversationId===current.conversationId));
 return <section className={panel+' space-y-3'} aria-label="Envios FAKE"><h3 className="font-semibold">Envio de documento — FAKE (A210)</h3>
 <p className="text-sm">Somente o PDF da revisão atual. Nenhuma mensagem real; o envio não altera o estado comercial.</p>
 {active&&<div><label>Atendimento autorizado<select className={field} aria-label="Atendimento autorizado" value={selected} onChange={e=>{setSelected(e.target.value);setIntent(false)}}><option value="">Selecione explicitamente</option>{destinations.page?.items.map(d=><option key={d.conversationId} value={d.conversationId}>Atendimento {d.conversationId}</option>)}</select></label>
 {destinations.loading&&<p role="status">Carregando atendimentos...</p>}{destinations.error&&<p role="alert">{destinations.error}</p>}{destinations.page&&!destinations.page.items.length&&<p>Nenhum atendimento próprio, aceito e elegível.</p>}
 <Pagination cursor={cursor} next={destinations.page?.nextCursor} onChange={v=>{setSelected('');setIntent(false);setCursor(v)}}/>
 {current&&eligible&&<label className="flex items-center gap-2"><input type="checkbox" aria-label="Confirmar reenvio intencional" checked={intent} onChange={e=>setIntent(e.target.checked)}/> Confirmo novo envio intencional da revisão {current.revision} ao mesmo atendimento.</label>}
 {current&&!eligible&&<p>Reenvio indisponível: resultado anterior {current.state}. Aguarde reconciliação técnica.</p>}
 <button className={button} disabled={!canSend} onClick={()=>{if(!destination||!canSend)return;const previous=current?.id??null;if(window.confirm(previous?'Confirmar novo envio FAKE intencional?':'Enfileirar PDF FAKE da revisão atual?'))void cmd.run(JSON.stringify([p.id,p.version,destination,previous]),(k,s)=>api.send(p,destination,previous,k,s))}}>{current?'Reenviar PDF FAKE':'Enviar PDF FAKE'}</button></div>}
 {!active&&<p>Envio indisponível para proposta terminal ou sem cliente.</p>}
 {cmd.error&&<p role="alert">{cmd.error}</p>}{cmd.message&&<p role="status">{cmd.message}</p>}
 <h4>Histórico de envios FAKE</h4><button type="button" className={button} onClick={()=>setRefresh(n=>n+1)}>Atualizar situação dos envios</button>
 {history.loading&&<p role="status">Carregando histórico de envios...</p>}{history.error&&<p role="alert">{history.error}</p>}{history.page&&!history.page.items.length&&<p>Nenhum envio FAKE registrado.</p>}
 {history.page?.items.map(d=><div key={d.id} className="border-t border-border py-2 text-sm break-all"><p>{d.state} · revisão {d.revision} · FAKE · {fmt(d.occurredAt)}</p><p>Atendimento: {d.conversationId} · Tentativas: {d.attempts}</p><p>SHA256: {d.documentSha256}</p>{d.previousSendId&&<p>Reenvio explícito de {d.previousSendId}</p>}{d.failureCode&&<p>Resultado: {d.failureCode}</p>}</div>)}
 <Pagination cursor={historyCursor} next={history.page?.nextCursor} onChange={v=>{setIntent(false);setHistoryCursor(v)}}/>
 </section>
}

function Details({id,refresh}:{id:string;refresh:()=>void}){
 const {state,invalidate}=usePermissions();const can=(...caps:Capability[])=>canAccess(state,caps);
 const [rev,setRev]=useState(0),[edit,setEdit]=useState(false),[hc,setHc]=useState<string|undefined>(),[selected,setSelected]=useState<number|null>(null);
 const [selectionCycle,setSelectionCycle]=useState(0);const [selection]=useState(()=>new RevisionSelection());const snapshot=useSyncExternalStore(selection.subscribe,selection.getSnapshot,selection.getSnapshot);
 const detail=usePage(async s=>({items:[await api.get(id,s)],nextCursor:null}),[id,rev]);const p=detail.page?.items[0];
 const history=usePage(s=>can('proposal.history.read')?api.history(id,hc,s):Promise.resolve({items:[],nextCursor:null}),[id,hc,rev,state]);
 const revision=selected??p?.currentRevision.revision;const historyAllowed=can('proposal.history.read'),documentAllowed=can('proposal.history.read','proposal.document.read');
 const target=revision===undefined?null:{proposalId:id,revision};
 function onRevisionError(e:unknown){if(e instanceof AuthFailure&&[401,403,429].includes(e.status))invalidate(e.status,e.retryAt)}
 function choose(r:number|null){selection.reset();setSelected(r);setSelectionCycle(n=>n+1)}
 useLayoutEffect(()=>{if(revision!==undefined&&historyAllowed&&!detail.loading&&!detail.error)void selection.select({proposalId:id,revision},(t,s)=>api.revision(t.proposalId,t.revision,s),onRevisionError);else selection.reset();return selection.reset},[selection,id,revision,state,detail.loading,detail.error,rev,selectionCycle]);
 const [evidence,setEvidence]=useState(''),[synthetic,setSynthetic]=useState(false);
 const cmd=useCommands(()=>{setEdit(false);choose(null);setEvidence('');setSynthetic(false);setRev(n=>n+1);refresh()});
 useEffect(()=>{choose(null);setHc(undefined);setEvidence('');setSynthetic(false)},[id]);
 async function download(){if(!target)return;await selection.download(target,documentAllowed,(t,s)=>api.document(t.proposalId,t.revision,s),(t,blob)=>{const url=URL.createObjectURL(blob);const a=document.createElement('a');a.href=url;a.download='proposal-'+t.proposalId+'-r'+t.revision+'.pdf';a.click();setTimeout(()=>URL.revokeObjectURL(url),1000)},onRevisionError)}
 if(detail.loading)return <p role="status">Carregando proposta...</p>;
 if(detail.error||!p)return <p role="alert">{detail.error||'Proposta indisponível.'}</p>;
 const terminal=p.state==='ACCEPTED'||p.state==='REJECTED';
 const matched=sameTarget(snapshot.target,target);const ready=matched&&snapshot.status==='ready';
 const r=selected===null?p.currentRevision:ready?snapshot.snapshot:null;
 const targets:('WAITING'|'COUNTEROFFER'|'REJECTED')[]=p.state==='DRAFT'?['WAITING']:p.state==='WAITING'?['COUNTEROFFER','REJECTED']:p.state==='COUNTEROFFER'?['REJECTED']:[];
 return <article className="space-y-3"><div className={panel}><h2 className="text-lg font-semibold">{p.currentRevision.terms.title}</h2><p>{labels[p.state]} · versão {p.version}</p>{p.currentRevision.commercialNumber&&<p>Proposta nº {p.currentRevision.commercialNumber}</p>}<p className="break-all text-sm">Responsável: {p.assigneeId} · Equipe: {p.teamId}</p><p className="break-all">Cliente: {p.customerId??'Não disponível'} · Oportunidade: {p.opportunityId??'Não disponível'}</p>{p.acceptedRevision&&<p>Aceite manual da revisão {p.acceptedRevision}</p>}</div>
 {r&&<RevisionView r={r}/>} {selected!==null&&<button className={button} onClick={()=>choose(null)}>Voltar à revisão atual</button>}
 {selected!==null&&historyAllowed&&!ready&&(!matched||snapshot.status==='loading')&&<p role="status">Carregando revisão {selected}...</p>}
 {matched&&snapshot.status==='error'&&<p role="alert">{errorText(snapshot.error)}</p>}
 {documentAllowed&&<button className={button} disabled={!target||!selection.canDownload(target,documentAllowed)} onClick={()=>void download()}>Baixar PDF</button>}
 {!terminal&&<div className="flex flex-wrap gap-2">{can('proposal.revise')&&<button className={button} onClick={()=>setEdit(true)}>Nova revisão</button>}
 {((can('proposal.state.change')&&targets.length>0)||(p.state==='WAITING'&&can('proposal.accept')))&&<fieldset className="basis-full space-y-2 border border-border rounded p-3"><legend>Registro comercial sintético</legend><label>Evidência da confirmação, solicitação ou recusa<textarea aria-label="Evidência comercial" className={field} maxLength={500} value={evidence} onChange={e=>setEvidence(e.target.value)}/></label><label className="flex gap-2 items-center"><input type="checkbox" aria-label="Confirmar simulação comercial" checked={synthetic} onChange={e=>setSynthetic(e.target.checked)}/> Confirmo que este registro é uma simulação, não comprova envio ou aceite real.</label></fieldset>}
 {can('proposal.state.change')&&targets.map(t=><button key={t} className={button} disabled={cmd.busy||!synthetic||!evidence.trim()||(t==='WAITING'&&!p.customerId)} onClick={()=>{if(window.confirm('Registrar '+labels[t]+'? Nenhuma mensagem será enviada.'))void cmd.run('state:'+id+':'+p.version+':'+t+':'+evidence,(k,s)=>api.state(p,t,k,s,evidence.trim()))}}>Marcar {labels[t]}</button>)}
 {p.state==='WAITING'&&can('proposal.accept')&&<button className={button} disabled={cmd.busy||!synthetic||!evidence.trim()||!p.customerId} onClick={()=>{if(window.confirm('Registrar aceite manual sintético desta revisão? Não representa assinatura digital.'))void cmd.run('accept:'+id+':'+p.version+':'+evidence,(k,s)=>api.accept(p,k,s,evidence.trim()))}}>Registrar aceite manual</button>}</div>}
 {cmd.error&&<p role="alert">{cmd.error}</p>}{cmd.message&&<p role="status">{cmd.message}</p>}
 {edit&&!terminal&&can('proposal.revise')&&<Editor p={p} done={()=>{setEdit(false);choose(null);setRev(n=>n+1);refresh()}} cancel={()=>setEdit(false)}/>}
 {can('proposal.history.read')&&<section className={panel+' space-y-2'}><h3>Histórico de versões e alterações</h3>{history.loading&&<p role="status">Carregando histórico...</p>}{history.error&&<p role="alert">{history.error}</p>}{history.page?.items.map(h=><div key={h.id} className="border-t border-border py-2"><p>{h.action} · versão {h.version} · {fmt(h.occurredAt)}{h.synthetic?' · SIMULAÇÃO':''}</p>{h.evidence&&<p className="break-words">Evidência: {h.evidence}</p>}<p className="break-all text-sm">Autor: {h.actorId} · {h.fromState?labels[h.fromState]:'—'} → {labels[h.toState]}</p><button className={button} onClick={()=>choose(h.revision)}>Ver revisão {h.revision}</button></div>)}<Pagination cursor={hc} next={history.page?.nextCursor} onChange={setHc}/></section>}
 {can('proposal.history.read','proposal.document.read','proposal.send.fake','message.send','message.read','attachment.create','attachment.read','conversation.read','channel.read')&&<DispatchPanel key={id+':'+p.version} p={p} terminal={terminal}/>}
 </article>
}
function Content(){
 const {state}=usePermissions();const [q,setQ]=useState(''),[status,setStatus]=useState<ProposalState|''>(''),[owner,setOwner]=useState(''),[filters,setFilters]=useState<{q?:string;state?:ProposalState;assigneeId?:string}>({}),[cursor,setCursor]=useState<string|undefined>(),[rev,refresh]=useState(0),[selected,setSelected]=useState<string|null>(null),[create,setCreate]=useState(false);
 const list=usePage(s=>api.list({...filters,cursor},s),[filters,cursor,rev]);
 return <section className="space-y-4 p-4"><h1 className="text-2xl font-semibold">Propostas comerciais</h1><p className="text-sm text-text-muted">Versões imutáveis e documentos de laboratório. Nenhum envio real.</p>
 <form className={panel+' grid gap-2 sm:grid-cols-3'} onSubmit={e=>{e.preventDefault();setCursor(undefined);setSelected(null);setFilters({q:q.trim()||undefined,state:status||undefined,assigneeId:owner.trim()||undefined})}}><label>Pesquisar propostas<input className={field} maxLength={100} value={q} onChange={e=>setQ(e.target.value)}/></label><label>Situação<select className={field} value={status} onChange={e=>setStatus(e.target.value as ProposalState|'')}><option value="">Todas</option>{proposalStates.map(s=><option key={s} value={s}>{labels[s]}</option>)}</select></label><label>ID do responsável<input className={field} pattern="[0-9a-fA-F-]{36}" value={owner} onChange={e=>setOwner(e.target.value)}/></label><button className={button}>Pesquisar</button></form>
 {canAccess(state,['proposal.create'])&&<button className={button} onClick={()=>{setSelected(null);setCreate(true)}}>Nova proposta</button>}
 {create&&canAccess(state,['proposal.create'])&&<Editor p={null} done={()=>{setCreate(false);setCursor(undefined);refresh(n=>n+1)}} cancel={()=>setCreate(false)}/>}
 {list.loading&&<p role="status">Carregando propostas...</p>}{list.error&&<p role="alert">{list.error}</p>}
 {list.page&&<><div className="grid gap-3 md:grid-cols-2">{!list.page.items.length&&<p>Nenhuma proposta encontrada.</p>}{list.page.items.map(p=><article key={p.id} className={panel+' space-y-2'}><h2 className="font-semibold">{p.currentRevision.terms.title}</h2><p>{labels[p.state]} · Revisão {p.currentRevision.revision}{p.currentRevision.commercialNumber?' · Nº '+p.currentRevision.commercialNumber:''}</p><p>{p.currentRevision.terms.items.length} itens · {formatMoney(p.currentRevision.terms.total)}</p><button className={button} onClick={()=>{setCreate(false);setSelected(p.id)}}>Visualizar proposta</button></article>)}</div><Pagination cursor={cursor} next={list.page.nextCursor} onChange={setCursor}/></>}
 {selected&&<Details key={selected} id={selected} refresh={()=>refresh(n=>n+1)}/>}</section>
}
export function ProposalsPage(){return <Gate cap="proposal.read" title="Propostas comerciais"><Content/></Gate>}
