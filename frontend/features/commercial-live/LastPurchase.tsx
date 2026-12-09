'use client';
import {useEffect,useState} from 'react';
import {createCommercialClient,type Purchase} from './client';
import {AuthFailure} from '../login/auth-client';
const client=createCommercialClient();
export function LastPurchase({id}:{id:string}){
 const [data,setData]=useState<Purchase|null>(null),[status,setStatus]=useState('Carregando última compra...');
 useEffect(()=>{const ac=new AbortController();setData(null);setStatus('Carregando última compra...');
 client.purchase(id,ac.signal).then(v=>{if(!ac.signal.aborted)setData(v)}).catch(e=>{if(!ac.signal.aborted)setStatus(e instanceof AuthFailure&&[401,403,404].includes(e.status)?'Consulta não autorizada.':'Serviço indisponível.')});return()=>ac.abort()},[id]);
 const labels={FOUND:data?.lastPurchase??'',NO_PURCHASE:'Nenhuma compra registrada',UNMAPPED:'Cliente sem vínculo com o simulador',UNAVAILABLE:'Dados indisponíveis'};
 return <section aria-label="Última compra" className="rounded-md border border-border p-3"><h3 className="font-medium">Última compra · FAKE (simulação)</h3><p role="status">{data?labels[data.status]:status}</p></section>
}
