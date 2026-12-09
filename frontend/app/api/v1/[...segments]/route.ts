import {forwardCommercial} from '@/lib/api/commercial-bff';
export const runtime='nodejs';
export const dynamic='force-dynamic';
const forward=(request:Request)=>forwardCommercial(request,process.env.CRM_BFF_BACKEND,process.env.CRM_BFF_BROWSER_ORIGIN);
export const GET=forward;
export const POST=forward;
export const PATCH=forward;
export const PUT=forward;
