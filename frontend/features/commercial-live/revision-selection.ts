import type {Revision} from './proposal-client';
export type RevisionTarget={proposalId:string;revision:number};
export type RevisionSelectionState={
 target:RevisionTarget|null;status:'idle'|'loading'|'ready'|'error';snapshot:Revision|null;downloading:boolean;error:unknown;
};
const idle:RevisionSelectionState={target:null,status:'idle',snapshot:null,downloading:false,error:null};
export function sameTarget(a:RevisionTarget|null,b:RevisionTarget|null){return !!a&&!!b&&a.proposalId===b.proposalId&&a.revision===b.revision}
/** One generation for both snapshot and document. Abort is advisory; generation is authoritative. */
export class RevisionSelection {
 private value=idle;
 private generation=0;
 private read:AbortController|null=null;
 private transfer:AbortController|null=null;
 private listeners=new Set<()=>void>();
 subscribe=(f:()=>void)=>{this.listeners.add(f);return ()=>{this.listeners.delete(f)}};
 getSnapshot=()=>this.value;
 private set(v:RevisionSelectionState){this.value=v;this.listeners.forEach(f=>f())}
 reset=()=>{this.generation++;this.read?.abort();this.transfer?.abort();this.read=null;this.transfer=null;this.set(idle)};
 async select(target:RevisionTarget,load:(t:RevisionTarget,s:AbortSignal)=>Promise<Revision>,onError:(e:unknown)=>void){
  this.reset();const generation=this.generation,ac=new AbortController();this.read=ac;
  const copy={...target};this.set({target:copy,status:'loading',snapshot:null,downloading:false,error:null});
  try{const snapshot=await load(copy,ac.signal);if(ac.signal.aborted||generation!==this.generation)return;
   if(snapshot.revision!==copy.revision)throw new Error('REVISION_MISMATCH');
   this.set({target:copy,status:'ready',snapshot,downloading:false,error:null})
  }catch(e){if(!ac.signal.aborted&&generation===this.generation){this.set({target:copy,status:'error',snapshot:null,downloading:false,error:e});onError(e)}}
 }
 canDownload(target:RevisionTarget,authorized:boolean){
  return authorized&&this.value.status==='ready'&&sameTarget(this.value.target,target)&&this.value.snapshot?.revision===target.revision&&!this.value.downloading;
 }
 async download(target:RevisionTarget,authorized:boolean,load:(t:RevisionTarget,s:AbortSignal)=>Promise<Blob>,save:(t:RevisionTarget,b:Blob)=>void,onError:(e:unknown)=>void){
  if(!this.canDownload(target,authorized))return false;
  const generation=this.generation,ac=new AbortController(),copy={...target};this.transfer=ac;
  this.set({...this.value,downloading:true});
  try{const bytes=await load(copy,ac.signal);
   if(ac.signal.aborted||generation!==this.generation||!sameTarget(this.value.target,copy)||this.value.status!=='ready')return false;
   save(copy,bytes);this.set({...this.value,downloading:false});return true;
  }catch(e){if(!ac.signal.aborted&&generation===this.generation){this.set({target:copy,status:'error',snapshot:null,downloading:false,error:e});onError(e)}return false}
  finally{if(this.transfer===ac)this.transfer=null}
 }
}
