# CRM Atlantic Drones

CRM interno em desenvolvimento: backend Java 21 / Spring Boot 4.1.3, frontend Next.js / TypeScript (pnpm 9.15.9) e PostgreSQL 17 para homologação isolada. A camada visual foi inicialmente extraída do DeskComm (MIT, commit d9b1cbe6caeff751e8e6fb3c3a3f5be17a9bff9b2); consulte LICENSE e docs/frontend-inventory.json.

## Clonar e preparar em outro Windows

Pré-requisitos: Git, JDK 21 (JAVA_HOME), Node.js 22, Corepack/pnpm 9.15.9, PowerShell 5.1 e Docker Desktop com containers Linux para testes PostgreSQL e demonstração. Use um diretório de sua escolha; não é necessário ter disco D:. Mantenha o acesso ao repositório autorizado.

```powershell
git clone --config core.autocrlf=false --branch dev/crm-single-chat-20261130 https://github.com/tteuw850/crm.git
cd crm
cd frontend
corepack pnpm install --frozen-lockfile
corepack pnpm typecheck
corepack pnpm build --webpack
cd ../backend
.\mvnw.cmd -B -ntp -DskipTests test
cd ..
```

A opção core.autocrlf=false preserva os bytes usados nos manifestos SHA256. O cache pnpm usa o padrão do sistema; se desejar um cache específico, passe --store-dir explicitamente na instalação. Não reutilize node_modules, target ou .next de outro computador.

## Demonstração comercial sintética (opcional)

Com Docker Desktop ativo e portas 3000 e 8181 livres, execute a partir da raiz:

```powershell
docker pull postgres:17-alpine
cd backend
.\mvnw.cmd -B -ntp "-Dtest=CommercialHttpPostgresTest#purchaseEnforcesPortfolioTeamAndGlobalWithFakeStatus" test
cd ..
.\scripts\demo\Start-Demo.ps1 -Instance main -Create
```

O teste dirigido produz o relatório Surefire com o classpath usado pelo launcher. O build frontend precisa existir antes da inicialização. A demonstração cria um banco sintético exclusivo, gera credenciais locais protegidas por DPAPI e usa http://localhost:3000/login. Não é uma instalação operacional. Para consultar a credencial sintética de um perfil somente no próprio Windows, use Import-Clixml no arquivo .local-demo/main/credentials/<perfil>.clixml (master, supervisor, interno, externo); mantenha o resultado privado. Para reiniciar uma instância existente, omita -Create; para parar, use .\scripts\demo\Stop-Demo.ps1 -Instance main. Não execute dois ambientes nas mesmas portas.

## Estado atual

- 41 de 79 tarefas homologadas localmente (51,90%); 12 parciais, 15 bloqueadas, 11 não iniciadas. A matriz está em docs/qa/2026-12-01-final-corrections/TASKS-79-UPDATED.csv.
- A120/A321 (propostas) têm homologação funcional em laboratório, PDF e integração A210 FAKE por HTTP/BFF, porém não estão liberadas na demonstração persistente: faltam schema definitivo, composição de atendimento/anexos/Outbox, autoridade técnica e concessões explícitas.
- Consulte docs/qa/2026-12-04-proposal-installation/REPORT.md, PENDING-GRANTS.csv e ROLLBACK.md. Os relatórios QA representam os ambientes históricos onde foram gerados; caminhos absolutos neles são evidências, não configuração.
- V1, V2, V6 e o gate operacional permanecem preservados. Não ativar integrações externas, scheduler ou banco operacional, nem reproduzir operações bloqueadas V3/bootstrap/A209/A313. Não aplicar fixtures como migrações operacionais.

## Dados e segredos

O Git contém código, contratos, testes e evidências de homologação; não contém o volume Docker, credenciais da demonstração, backups, dependências instaladas ou artefatos de build. Clonar recria o código; não transfere os registros da instância original. Se houver necessidade de migrar dados, usar um backup verificado e um procedimento separado de restauração autorizada, sem reutilizar arquivos DPAPI de outra máquina ou expor credenciais.

## Organização

- backend/src: aplicação, migrations aprovadas, recursos e testes.
- frontend/app, components, features, lib: aplicação e BFF.
- frontend/reference: material visual de referência, não rotas operacionais.
- docs: contratos, arquitetura, inventários e evidências QA.
- scripts/demo: ciclo de vida da demonstração local; scripts/dev: supervisor de desenvolvimento básico.
