import type { ReactNode } from 'react';
import { AtlanticShell } from '@/components/atlantic-shell/AtlanticShell';
import { PermissionProvider } from '@/features/permissions/PermissionProvider';

export default function CrmLayout({ children }: { children: ReactNode }) {
  return <PermissionProvider><AtlanticShell>{children}</AtlanticShell></PermissionProvider>;
}
