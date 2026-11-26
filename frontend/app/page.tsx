import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";

export const dynamic = "force-dynamic";

async function backendIsUp(): Promise<boolean> {
  try {
    const response = await fetch("http://127.0.0.1:8081/actuator/health", {
      cache: "no-store",
      signal: AbortSignal.timeout(3000),
      headers: { Accept: "application/json" },
    });
    if (!response.ok) return false;
    const body: unknown = await response.json();
    return typeof body === "object" && body !== null && "status" in body && body.status === "UP";
  } catch {
    return false;
  }
}

export default async function Home() {
  const connected = await backendIsUp();
  return (
    <main className="min-h-screen bg-bg p-8 text-text">
      <div className="mx-auto max-w-5xl space-y-6">
        <header className="space-y-2">
          <p className="text-sm text-text-muted">Atlantic Drones / Desenvolvimento</p>
          <h1 className="text-3xl font-semibold">CRM Atlantic Drones</h1>
          <p className="text-text-muted">Base visual do DeskComm. Módulos em desenvolvimento.</p>
        </header>
        <Card>
          <CardHeader><CardTitle>Ambiente de desenvolvimento</CardTitle></CardHeader>
          <CardContent className="space-y-2">
            <p className="font-medium" role="status" data-backend-status={connected ? "up" : "down"}>
              <span aria-hidden="true" className={connected ? "mr-2 text-green-600" : "mr-2 text-red-600"}>●</span>
              {connected ? "Backend conectado" : "Backend indisponível"}
            </p>
            <p className="text-sm text-text-muted">
              {connected ? "Resposta real do Spring Boot: UP. Persistência e módulos de negócio ainda não habilitados." : "Não foi possível confirmar a saúde do Spring Boot. Atualize a página para tentar novamente."}
            </p>
          </CardContent>
        </Card>
        <div className="grid gap-4 sm:grid-cols-3">
          {["Atendimento", "Clientes", "Fila de leads", "Propostas", "Tarefas", "Relatórios"].map(label => (
            <Card key={label}>
              <CardHeader><CardTitle>{label}</CardTitle></CardHeader>
              <CardContent><Button variant="outline" disabled>Aguardando integração</Button></CardContent>
            </Card>
          ))}
        </div>
      </div>
    </main>
  );
}
