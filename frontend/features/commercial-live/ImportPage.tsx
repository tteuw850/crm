'use client';
import {useEffect,useRef,useState} from 'react';
import {usePermissions} from '../permissions/PermissionProvider';
import {canAccess} from '../permissions/permissions';
import {work,Gate,field,button,panel,Assignees,errorText} from './work-ui';
import {type ImportPreview,type ImportResult} from './work-client';
const labels={READY:'Aprovado',DUPLICATE:'Duplicado',INVALID:'Inválido',CONFLICT:'Conflito',POLICY_DENIED:'Não permitido'} as const;
function Content(){
 const {state}=usePermissions();
 const canPreview=canAccess(state,['importcsv.preview','lead.create','lead.queue.read']);
 const canCommit=canAccess(state,['importcsv.preview','importcsv.commit','lead.create','lead.queue.read']);
 const [owner,setOwner]=useState(''),[csv,setCsv]=useState(''),[name,setName]=useState(''),[preview,setPreview]=useState<ImportPreview|null>(null),[result,setResult]=useState<ImportResult|null>(null),[error,setError]=useState(''),[busy,setBusy]=useState(false);
 const lock=useRef(false), generation=useRef(0), abort=useRef<AbortController|null>(null),key=useRef<string|null>(null);
 useEffect(()=>()=>abort.current?.abort(),[]);
 function reset(){generation.current++;abort.current?.abort();setPreview(null);setResult(null);setError('');key.current=null;}
 async function file(f:File|undefined){reset();setCsv('');setName('');if(!f)return;
 const g=generation.current;
 try{if(!f.name.toLowerCase().endsWith('.csv')||f.size>48*1024||f.size===0)throw new Error('format');const value=new TextDecoder('utf-8',{fatal:true}).decode(await f.arrayBuffer());if(g!==generation.current)return;if(!value.trim())throw new Error('empty');setCsv(value);setName(f.name)}catch{if(g===generation.current)setError('Selecione um CSV UTF-8 válido, de até 48 KiB.')}
 }
 async function execute(commit:boolean){if(lock.current||!owner||!csv||!canPreview||commit&&(!canCommit||!preview||preview.blocked>0||result))return;
 const g=generation.current,ac=new AbortController();abort.current=ac;lock.current=true;setBusy(true);setError('');
 try{if(commit){key.current??=crypto.randomUUID();const r=await work.commitImport(csv,owner,preview!.token,key.current,ac.signal);if(g===generation.current)setResult(r)}
 else{setPreview(null);setResult(null);key.current=null;const p=await work.previewImport(csv,owner,ac.signal);if(g===generation.current)setPreview(p)}}
 catch(e){if(g===generation.current&&!ac.signal.aborted)setError(errorText(e))}
 finally{lock.current=false;if(!ac.signal.aborted)setBusy(false)}
 }
 if(!canPreview)return <p role="alert">Acesso não autorizado.</p>;
 return <section className="space-y-4 p-4"><h1 className="text-2xl font-semibold">Importação CSV</h1><p>Selecione a carteira de destino e um arquivo UTF-8 separado por vírgulas. Campos obrigatórios: name, phone (E.164). Até 48 KiB e 250 registros.</p>
 <div className={panel+' space-y-3'}><Assignees module="imports" value={owner} disabled={busy} onChange={id=>{reset();setOwner(id)}}/><label>Arquivo CSV<input type="file" accept=".csv,text/csv" className={field} disabled={busy} onChange={e=>void file(e.target.files?.[0])}/></label>{name&&<p className="break-all">{name}</p>}
 <button className={button} disabled={busy||!owner||!csv} onClick={()=>void execute(false)}>Gerar prévia</button></div>
 {busy&&<p role="status">Processando...</p>}{error&&<p role="alert">{error}</p>}
 {preview&&<section className={panel+' space-y-3'}><h2 className="font-semibold">Prévia de importação</h2><p>Aprovados: {preview.ready} · Duplicados: {preview.duplicates} · Bloqueados: {preview.blocked}</p>
 <div className="overflow-x-auto"><table className="w-full text-left"><thead><tr><th>Linha</th><th>Situação</th><th>Motivo</th></tr></thead><tbody>{preview.rows.map(r=><tr key={r.row}><td>{r.row}</td><td>{labels[r.status]}</td><td>{r.code??'—'}</td></tr>)}</tbody></table></div>
 {preview.blocked>0&&<p role="alert">Corrija os registros bloqueados no arquivo. Nenhum registro deste lote será importado enquanto houver bloqueios.</p>}
 {canCommit&&!result&&<button className={button} disabled={busy||preview.blocked>0} onClick={()=>void execute(true)}>Confirmar importação</button>}</section>}
 {result&&<section className={panel} role="status"><h2 className="font-semibold">Importação concluída</h2><p>Importados: {result.created} · Duplicados ignorados: {result.duplicates} · Rejeitados: 0</p><p className="break-all">Lote: {result.id}</p></section>}
 </section>
}
export function ImportPage(){return <Gate cap="importcsv.preview" title="Importação CSV"><Content/></Gate>}
