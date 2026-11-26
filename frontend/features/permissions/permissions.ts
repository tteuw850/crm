// Capability names are copied from the reviewed PERMISSIONS.md v0.2 catalog.
// This list is recognition only, never a role-to-grant matrix.
export const catalog = [
  'identity.user.read', 'identity.user.manage', 'identity.role.read', 'identity.role.assign',
  'identity.team.read', 'identity.team.manage', 'identity.seller.read', 'identity.seller.manage',
  'settings.global.manage', 'reports.global.read', 'reports.global.export', 'reports.team.read',
  'customer.read', 'customer.inactive.read', 'conversation.read', 'conversation.create',
  'conversation.claim', 'conversation.assign', 'conversation.transfer', 'conversation.close',
  'conversation.reopen', 'message.read', 'message.send', 'attachment.read', 'attachment.create',
  'conversation.mark_read', 'proposal.create', 'proposal.read', 'channel.read', 'channel.manage',
  'channel.personal.access', 'realtime.subscribe', 'alert.resolve', 'session.self.read',
  'session.self.revoke', 'session.other.revoke', 'audit.read', 'external.real.enable', 'broadcast.send',
] as const;
export type Capability = typeof catalog[number];
const known = new Set<string>(catalog);
// External real integrations and broadcasts remain disabled by the reviewed matrix.
const disabled = new Set<string>(['external.real.enable', 'broadcast.send']);
export type PermissionState =
  | { status: 'ready'; capabilities: readonly Capability[] }
  | { status: 'loading' | 'unauthenticated' | 'forbidden' | 'unavailable' }
  | { status: 'rate-limited'; retryAt: number | null };

export function fromCapabilities(values: readonly string[]): PermissionState {
  return { status: 'ready', capabilities: [...new Set(values.filter((v): v is Capability => known.has(v) && !disabled.has(v)))] };
}
export function canAccess(state: PermissionState, required: readonly Capability[]): boolean {
  return state.status === 'ready' && required.length > 0 &&
    required.every(c => known.has(c) && !disabled.has(c) && state.capabilities.includes(c));
}
export function failureState(status: number, retryAt: number | null = null): PermissionState {
  if (status === 401) return { status: 'unauthenticated' };
  if (status === 403) return { status: 'forbidden' };
  if (status === 429) return { status: 'rate-limited', retryAt };
  return { status: 'unavailable' };
}

// Conservative view requirements for existing A303 registry entries.
// No capability = no menu entry. No routes are created or inferred here.
export const moduleRequirements: Readonly<Record<string, readonly Capability[] | undefined>> = Object.freeze({
  customers: ['customer.read'],
  attendance: ['conversation.read', 'message.read'],
  inactive: ['customer.read', 'customer.inactive.read'],
  proposals: ['proposal.read'],
  reports: ['reports.global.read'],
  sellers: ['identity.seller.read'],
  settings: ['settings.global.manage'],
});
export function filterNavigation<T extends { id: string }, G extends { items: readonly T[] }>(
  state: PermissionState, groups: readonly G[],
): (Omit<G, 'items'> & { items: T[] })[] {
  return groups.flatMap(group => {
    const items = group.items.filter(item => {
      const required = Object.hasOwn(moduleRequirements, item.id) ? moduleRequirements[item.id] : undefined;
      return required !== undefined && canAccess(state, required);
    });
    return items.length ? [{ ...group, items }] : [];
  });
}
