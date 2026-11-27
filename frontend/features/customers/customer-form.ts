import type { Draft, Customer } from './customer-client';
import { ufs } from './customer-client';
export type FormValues = { [K in keyof Draft]: string };
export const blank:FormValues={kind:'PERSON',name:'',email:'',phone:'',document:'',city:'',uf:''};
export function formFrom(c:Customer):FormValues {return {kind:c.kind,name:c.name,email:c.email??'',phone:c.phone??'',document:c.document??'',city:c.city??'',uf:c.uf??''};}
export function validateForm(f:FormValues):{draft?:Draft;errors:Partial<Record<keyof Draft,string>>}{
 const errors:Partial<Record<keyof Draft,string>>={};
 const clean=(v:string)=>v.trim()||null;
 const name=f.name.trim(),email=clean(f.email)?.toLowerCase()??null,city=clean(f.city),uf=clean(f.uf)?.toUpperCase()??null;
 let phone=clean(f.phone),document=clean(f.document);
 const control=(v:string)=>/[\u0000-\u001f\u007f-\u009f]/.test(v);
 if(f.kind!=='PERSON'&&f.kind!=='COMPANY')errors.kind='Selecione o tipo.';
 if(!name||name.length>120||control(name))errors.name='Informe um nome de até 120 caracteres.';
 if(email&&(email.length>254||control(email)||!(/^[^\s@]+@[^\s@]+\.[^\s@]+$/).test(email)))errors.email='E-mail inválido.';
 if(city&&(city.length>100||control(city)))errors.city='Cidade inválida.';
 if(uf&&!ufs.includes(uf))errors.uf='Selecione uma UF válida.';
 if(phone){
   const digits=phone.replace(/[^0-9]/g,'');
   const international=phone.startsWith('+');
   if(phone.length>40||!(/^\+?[0-9(). -]+$/).test(phone)||(!international&&!(/^[1-9][0-9]{9,10}$/).test(digits)))errors.phone='Informe telefone com DDD ou código internacional.';
   const n=international?digits:'55'+digits;
   if(!(/^[1-9][0-9]{7,14}$/).test(n)||(n.startsWith('55')&&![12,13].includes(n.length)))errors.phone='Telefone inválido.';
   phone='+'+n;
 }
 if(document){
   const d=document.replace(/[^0-9]/g,'');
   const weights=d.length===11?[[10,9,8,7,6,5,4,3,2],[11,10,9,8,7,6,5,4,3,2]]:[[5,4,3,2,9,8,7,6,5,4,3,2],[6,5,4,3,2,9,8,7,6,5,4,3,2]];
   const digit=(w:number[])=>{const r=w.reduce((sum,k,i)=>sum+k*Number(d[i]),0)%11;return r<2?0:11-r;};
   if(document.length>24||!(/^[0-9./ -]+$/).test(document)||d.length!==(f.kind==='PERSON'?11:14)||new Set(d).size===1||Number(d.at(-2))!==digit(weights[0])||Number(d.at(-1))!==digit(weights[1]))errors.document='CPF ou CNPJ inválido para o tipo selecionado.';
   document=d;
 }
 if(!email&&!phone&&!document)errors.email='Informe e-mail, telefone ou documento.';
 if(Object.keys(errors).length)return {errors};
 return {errors,draft:{kind:f.kind as Draft['kind'],name,email,phone,document,city,uf}};
}
export function changes(before:Customer,after:Draft):Partial<Draft>{
 return Object.fromEntries((Object.keys(blank) as (keyof Draft)[]).filter(k=>before[k]!==after[k]).map(k=>[k,after[k]])) as Partial<Draft>;
}
