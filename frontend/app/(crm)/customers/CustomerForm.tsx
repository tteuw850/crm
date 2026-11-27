'use client';
import { useState, type FormEvent } from 'react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { blank, formFrom, validateForm, type FormValues } from '@/features/customers/customer-form';
import { ufs, type Customer, type Draft } from '@/features/customers/customer-client';

export function CustomerForm({customer,busy,onSave,onCancel}:{customer?:Customer;busy:boolean;onSave:(draft:Draft)=>void;onCancel:()=>void}){
 const [values,setValues]=useState<FormValues>(()=>customer?formFrom(customer):blank);
 const [errors,setErrors]=useState<Partial<Record<keyof Draft,string>>>({});
 function set(k:keyof Draft,v:string){setValues(prev=>({...prev,[k]:v}));setErrors(prev=>({...prev,[k]:undefined}));}
 function submit(e:FormEvent<HTMLFormElement>){
   e.preventDefault();if(busy)return;
   const result=validateForm(values);setErrors(result.errors);
   if(result.draft)onSave(result.draft);
   else {const k=Object.keys(result.errors)[0];document.getElementById('customer-form-'+k)?.focus();}
 }
 const fields=[['name','Nome',120],['email','E-mail',254],['phone','Telefone',40],['document',values.kind==='PERSON'?'CPF':'CNPJ',24],['city','Cidade',100]] as const;
 return <Card><CardHeader><CardTitle>{customer?'Editar cliente':'Novo cliente'}</CardTitle></CardHeader><CardContent>
  <form noValidate onSubmit={submit} className='space-y-4' aria-label={customer?'Editar cliente':'Cadastrar cliente'}>
   <p className='text-sm text-text-muted'>Informe o nome e pelo menos um e-mail, telefone ou documento.</p>
   <fieldset disabled={busy} className='grid grid-cols-1 gap-4 sm:grid-cols-2'>
    <div className='space-y-2'><Label htmlFor='customer-form-kind'>Tipo de pessoa</Label><select id='customer-form-kind' value={values.kind} onChange={e=>set('kind',e.target.value)} className='h-11 w-full rounded-md border border-border bg-surface px-3 text-sm'><option value='PERSON'>Pessoa física</option><option value='COMPANY'>Pessoa jurídica</option></select></div>
    {fields.map(([k,label,max])=><div key={k} className='space-y-2'><Label htmlFor={'customer-form-'+k}>{label}{k==='name'?' *':''}</Label>
      <Input id={'customer-form-'+k} value={values[k]} maxLength={max} required={k==='name'} type={k==='email'?'email':k==='phone'?'tel':'text'} onChange={e=>set(k,e.target.value)} aria-invalid={!!errors[k]} aria-describedby={errors[k]?'customer-error-'+k:undefined}/>
      {errors[k]&&<p id={'customer-error-'+k} className='text-sm text-error'>{errors[k]}</p>}</div>)}
    <div className='space-y-2'><Label htmlFor='customer-form-uf'>UF</Label><select id='customer-form-uf' value={values.uf} onChange={e=>set('uf',e.target.value)} className='h-11 w-full rounded-md border border-border bg-surface px-3 text-sm'><option value=''>Não informada</option>{ufs.map(uf=><option key={uf}>{uf}</option>)}</select></div>
   </fieldset>
   <div className='flex flex-wrap gap-2'><Button type='submit' disabled={busy}>{busy?'Salvando...':'Salvar cliente'}</Button><Button type='button' variant='outline' disabled={busy} onClick={onCancel}>Cancelar</Button></div>
  </form>
 </CardContent></Card>;
}
