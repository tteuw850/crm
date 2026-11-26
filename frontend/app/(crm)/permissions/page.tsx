import type { Metadata } from 'next';
import { PermissionsPage } from './PermissionsPage';

export const metadata: Metadata = { title: 'Navegação autorizada | CRM Atlantic Drones' };

export default function Page() {
  return <PermissionsPage />;
}
