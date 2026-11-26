// Read-only transport for the development backend. Authentication and mutations
// require an approved identity/API contract; no browser credentials are forwarded.
const backendOrigin = 'http://127.0.0.1:8081';
export type BackendPath = '/actuator/health' | `/api/v1/${string}`;

export class HttpError extends Error {
  constructor(public readonly status: number) {
    super('Resposta HTTP não bem-sucedida');
    this.name = 'HttpError';
  }
}

export async function requestJson(path: BackendPath, fetcher: typeof fetch = fetch): Promise<unknown> {
  const url = new URL(path, backendOrigin);
  if (url.origin !== backendOrigin ||
      (url.pathname !== '/actuator/health' && !url.pathname.startsWith('/api/v1/'))) {
    throw new Error('Caminho de API inválido');
  }
  const response = await fetcher(url.href, {
    method: 'GET',
    cache: 'no-store',
    signal: AbortSignal.timeout(3000),
    headers: { Accept: 'application/json' },
    redirect: 'error',
  });
  if (!response.ok) throw new HttpError(response.status);
  return response.json();
}

export async function backendIsUp(fetcher: typeof fetch = fetch): Promise<boolean> {
  try {
    const body = await requestJson('/actuator/health', fetcher);
    return typeof body === 'object' && body !== null && 'status' in body && body.status === 'UP';
  } catch {
    return false;
  }
}
