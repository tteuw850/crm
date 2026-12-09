import { canAccess, catalog, type Capability, type PermissionState } from '../permissions/permissions';
export const customerCapabilities = {
  create:'customer.create', update:'customer.update', favorite:'customer.favorite.manage', history:'customer.history.read',
} as const;
// Candidate names in customer.md are not in the reviewed global catalog yet.
// Never cast an unknown permission into a grant or derive it from role names.
export function canUseCustomerAction(state:PermissionState, action:keyof typeof customerCapabilities){
  // Only the server-projected persisted capability enables portfolio creation.
  const approved = catalog.find(c => String(c)===customerCapabilities[action]);
  return approved !== undefined && canAccess(state,['customer.read',approved]);
}
