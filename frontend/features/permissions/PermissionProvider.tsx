'use client';

import { createContext, useCallback, useContext, useEffect, useRef, useState, type ReactNode } from 'react';
import { AuthFailure, createAuthClient } from '../login/auth-client';
import { canAccess, failureState, fromCapabilities, type Capability, type PermissionState } from './permissions';

const client = createAuthClient();
type PermissionContextValue = {
  state: PermissionState;
  refresh: () => Promise<void>;
  invalidate: (status: number, retryAt?: number | null) => void;
};
const unavailable: PermissionContextValue = {
  state: { status: 'unavailable' },
  refresh: async () => {},
  invalidate: () => {},
};
const Context = createContext<PermissionContextValue>(unavailable);
export const usePermissions = () => useContext(Context);

export function PermissionProvider({ children }: { children: ReactNode }) {
  const [state, setState] = useState<PermissionState>({ status: 'loading' });
  const generation = useRef(0);
  const inFlight = useRef<number | null>(null);
  const retryAt = useRef<number | null>(null);
  const live = useRef(false);
  const invalidate = useCallback((status: number, deadline: number | null = null) => {
    generation.current++;
    inFlight.current = null;
    retryAt.current = status === 429 ? deadline : null;
    if (live.current) setState(failureState(status, deadline));
  }, []);
  const refresh = useCallback(async () => {
    if (!live.current || document.visibilityState !== 'visible' || inFlight.current !== null ||
        (retryAt.current !== null && Date.now() < retryAt.current)) return;
    const request = ++generation.current;
    inFlight.current = request;
    setState({ status: 'loading' });
    try {
      const view = await client.me();
      if (live.current && generation.current === request) {
        retryAt.current = null;
        setState(fromCapabilities(view.capabilities));
      }
    } catch (error) {
      if (live.current && generation.current === request) {
        const failure = error instanceof AuthFailure ? error : new AuthFailure(503);
        retryAt.current = failure.status === 429 ? failure.retryAt : null;
        setState(failureState(failure.status, failure.retryAt));
      }
    } finally {
      if (inFlight.current === request) inFlight.current = null;
    }
  }, []);
  useEffect(() => {
    live.current = true;
    const suspend = () => {
      generation.current++;
      inFlight.current = null;
      if (live.current) setState({ status: 'loading' });
    };
    const visibility = () => {
      if (document.visibilityState === 'visible') void refresh();
      else suspend();
    };
    const wake = () => { void refresh(); };
    document.addEventListener('visibilitychange', visibility);
    window.addEventListener('focus', wake);
    window.addEventListener('pageshow', wake);
    window.addEventListener('pagehide', suspend);
    void refresh();
    // Backend /me does not extend idle expiry. Revalidate while visible only.

    return () => {
      live.current = false;
      generation.current++;
      inFlight.current = null;

      document.removeEventListener('visibilitychange', visibility);
      window.removeEventListener('focus', wake);
      window.removeEventListener('pageshow', wake);
      window.removeEventListener('pagehide', suspend);
    };
  }, [refresh]);
  useEffect(() => {
    if (state.status !== 'ready') return;
    const timer = window.setTimeout(() => { void refresh(); }, 30000);
    return () => window.clearTimeout(timer);
  }, [state, refresh]);
  return <Context.Provider value={{ state, refresh, invalidate }}>{children}</Context.Provider>;
}

// Purely visual. Never use this component as a backend authorization boundary.
export function CapabilityGate({ requires, children, fallback = null }: {
  requires: readonly Capability[];
  children: ReactNode;
  fallback?: ReactNode;
}) {
  const { state } = usePermissions();
  return canAccess(state, requires) ? <>{children}</> : <>{fallback}</>;
}
