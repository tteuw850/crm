import {
  House, Gauge, Inbox, Users, ListChecks, Bell, CalendarBlank, MapPin,
  Clock, Megaphone, PaperPlaneTilt, FileText, ChartBar, Kanban,
  ChartLineUp, Warning, FlowArrow, UsersThree, Gear, ChatCircle, Robot, CheckCircle,
} from '@/lib/ui/icons';

export type NavItem = {
  id: string;
  label: string;
  icon: typeof House;
  href?: '/'|'/customers'|'/notices'|'/opportunities'|'/tasks'|'/lead-imports'|'/visits'|'/aftersales'|'/campaigns'|'/routing'|'/alerts'|'/leads'|'/sellers'|'/proposals';
};

export type NavGroup = { id: string; label: string; items: readonly NavItem[] };

// Only the development home exists. Pending modules deliberately have no href.
export const homeItem: NavItem = { id: 'home', label: 'Início', icon: House, href: '/' };

export const navGroups: readonly NavGroup[] = [
  { id: 'principal', label: 'Principal', items: [
    { id: 'dashboard', label: 'Painel gerencial', icon: Gauge },
  ] },
  { id: 'comercial', label: 'Comercial', items: [
    { id: 'leads', label: 'Fila de leads', icon: Inbox },
    { id: 'imports', label: 'Importar CSV', icon: FileText },
    { id: 'customers', label: 'Clientes', icon: Users },
    { id: 'attendance', label: 'Atendimento', icon: ChatCircle },
  ] },
  { id: 'operacao', label: 'Operação', items: [
    { id: 'tasks', label: 'Tarefas', icon: ListChecks },
    { id: 'notices', label: 'Avisos', icon: Bell },
    { id: 'visits', label: 'Visitas', icon: MapPin },
    { id: 'aftersales', label: 'Pós-venda', icon: CheckCircle },
    { id: 'inactive', label: 'Inativos', icon: Clock },
  ] },
  { id: 'marketing', label: 'Marketing', items: [
    { id: 'campaigns', label: 'Campanhas', icon: Megaphone },
    { id: 'broadcasts', label: 'Disparos', icon: PaperPlaneTilt },
    { id: 'templates', label: 'Templates da Meta', icon: FileText },
  ] },
  { id: 'analise', label: 'Análise', items: [
    { id: 'analytics', label: 'Análise', icon: ChartLineUp },
    { id: 'proposals', label: 'Propostas', icon: FileText },
    { id: 'opportunities', label: 'Oportunidades', icon: Kanban },
    { id: 'reports', label: 'Relatórios', icon: ChartBar },
    { id: 'alerts', label: 'Alertas', icon: Warning },
    { id: 'routing', label: 'Roteamento', icon: FlowArrow },
  ] },
  { id: 'sistema', label: 'Sistema', items: [
    { id: 'sellers', label: 'Vendedores', icon: UsersThree },
    { id: 'settings', label: 'Configurações', icon: Gear },
    { id: 'shortcuts', label: 'Atalhos de mensagem', icon: CalendarBlank },
    { id: 'ai-test', label: 'Teste IA', icon: Robot },
  ] },
];

export const pendingCount = navGroups.reduce((total, group) => total + group.items.length, 0);
