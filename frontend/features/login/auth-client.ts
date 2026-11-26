// Consumer of the approved same-origin BFF contract. Never call Spring directly
// from the browser; cookies are managed by the browser and remain HttpOnly.
const root = '/api/v1/auth';
type Action = 'csrf' | 'login' | 'me' | 'renew' | 'logout';
export type SelfView = { id: string; name: string; email: string; status: 'ACTIVE'; roleCode: string; teamIds: string[]; capabilities: string[] };
export class AuthFailure extends Error {
  readonly status: number;
  readonly retryAt: number | null;
  constructor(status: number, retryAt: number | null = null) {
    super('Operação de autenticação não concluída');
    this.status = status;
    this.retryAt = retryAt;
  }
}
export function retryDeadline(value: string | null, now = Date.now()): number | null {
  if (!value) return null;
  const trimmed = value.trim();
  const result = /^\d+$/.test(trimmed) ? now + Number(trimmed) * 1000 : Date.parse(trimmed);
  return Number.isFinite(result) ? Math.max(now, result) : null;
}
const record = (value: unknown): value is Record<string, unknown> => typeof value === 'object' && value !== null && !Array.isArray(value);
const strings = (value: unknown): value is string[] => Array.isArray(value) && value.every(v => typeof v === 'string');
function self(value: unknown): SelfView {
  if (!record(value) || typeof value.id !== 'string' || typeof value.name !== 'string' ||
      typeof value.email !== 'string' || value.status !== 'ACTIVE' || typeof value.roleCode !== 'string' ||
      !strings(value.teamIds) || !strings(value.capabilities)) throw new AuthFailure(503);
  // Project only documented public fields; do not retain arbitrary response data.
  return { id: value.id, name: value.name, email: value.email, status: 'ACTIVE', roleCode: value.roleCode,
    teamIds: value.teamIds, capabilities: value.capabilities };
}

export function createAuthClient(fetcher: typeof fetch = fetch) {
  async function request(action: Action, method: 'GET' | 'POST', csrf?: string, body?: { email: string; password: string }): Promise<unknown> {
    const headers = new Headers({ Accept: 'application/json, application/problem+json' });
    if (csrf) headers.set('X-CSRF-Token', csrf);
    if (body) headers.set('Content-Type', 'application/json');
    try {
      const response = await fetcher(root + '/' + action, {
        method, headers, body: body ? JSON.stringify(body) : undefined,
        credentials: 'same-origin', cache: 'no-store', redirect: 'error',
        signal: AbortSignal.timeout(10000),
      });
      const expected = action === 'renew' || action === 'logout' ? 204 : 200;
      if (response.status !== expected) {
        const status = [400, 401, 403, 429, 503].includes(response.status) ? response.status : 503;
        throw new AuthFailure(status, status === 429 ? retryDeadline(response.headers.get('Retry-After')) : null);
      }
      if (expected === 204) return;
      if (!response.headers.get('Content-Type')?.toLowerCase().includes('application/json')) throw new AuthFailure(503);
      return await response.json();
    } catch (error) {
      if (error instanceof AuthFailure) throw error;
      throw new AuthFailure(503);
    }
  }
  async function csrf(): Promise<string> {
    const data = await request('csrf', 'GET');
    if (!record(data) || typeof data.csrfToken !== 'string' || !data.csrfToken.trim()) throw new AuthFailure(503);
    return data.csrfToken;
  }
  return {
    me: async () => self(await request('me', 'GET')),
    login: async (email: string, password: string) => {
      const token = await csrf();
      self(await request('login', 'POST', token, { email, password }));
      // An accepted login body alone is insufficient: verify the issued cookie.
      return self(await request('me', 'GET'));
    },
    renew: async () => { await request('renew', 'POST', await csrf()); return self(await request('me', 'GET')); },
    logout: async () => { await request('logout', 'POST', await csrf()); },
  };
}
