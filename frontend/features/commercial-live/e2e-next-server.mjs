import next from 'next';
import {createServer} from 'node:http';
const app=next({dev:false,hostname:'127.0.0.1',port:3000});
await app.prepare();
const server=createServer(app.getRequestHandler());
server.listen(3000,'127.0.0.1');
let stopping=false;
async function shutdown(){if(stopping)return;stopping=true;server.closeIdleConnections();await new Promise((resolve,reject)=>server.close(e=>e?reject(e):resolve()));await app.close();if(process.connected)process.disconnect();process.exit(0);}
process.on('message',msg=>{if(msg==='shutdown')void shutdown().catch(e=>{console.error(e);process.exitCode=1;if(process.connected)process.disconnect()})});
process.on('disconnect',()=>void shutdown());

