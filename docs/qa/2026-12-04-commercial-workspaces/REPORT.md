# A311 / A312 / A343 — encerramento da homologação local 2026-12-04

Branch dev/crm-single-chat-20261130, HEAD 122620a435d1ba65be456c17461cedf83d69ce50. Baseline de 01/12: 41/41 hashes coincidiram antes das alterações. Não há baseline byte a byte de toda a worktree fora do manifesto.
## Resultado
- Regressão direcionada anterior: 76/77; único erro de expectativa 403/404 na proteção anti-enumeração administrativa.
- Reteste: 2/2 (workspaceAdministrativeReadAndDeniedAccess + workspaceBrowserToDatabase), Maven BUILD SUCCESS. O teste administrativo exige 404 para não-Master com alvo, 403 para Master sem grant, comprova perfil/versão intactos e ausência de recibos, e valida alterações autorizadas de usuário/equipe/vendedor. Não alterou a política de segurança.
- Assim, 77 testes anteriores cobertos com sucesso entre execução original e reteste, mais um teste E2E dedicado, cinco cenários de navegador e asserções SQL de histórico e auditoria. Não se afirma uma execução única de 77/77 backend.
- Frontend 77/77 em nova execução. TypeScript e build Next.js aprovados 01/12, artefatos reutilizados sem alteração de código de produção. V7 exportado: 402 registros, 100 códigos humanos; catálogo não é grant.
## Persistência
- Backup atualizado main 20261204122821, SHA256 CD18036B90C360BD71FC93F64ACA8FAA24A8800544802920A33520F5581D4D46; restauração independente validada e limpa. 33 tabelas, sessões 0.
- Cópia restaurada workspaces-validation-20261204, volume crm-atlantic-demo-data-03e45eb7de01, iniciada e parada preservando volume. Schema de laboratório compatível, autenticação dos quatro perfis.
- Runtime validado promovido para .local-demo/runtime, anterior preservado em .local-demo/runtime-before-workspaces-20261204. Main mantém container e volume crm-atlantic-demo-data-dddc4da21986. Oito tabelas de negócio idênticas por contagem e impressão digital ordenada após upgrade; grants existentes idênticos. /login, /customers, /leads, /sellers HTTP 200; backend UP, DB healthy; BFF autenticado consulta equipamentos, fila e administração HTTP 200 para Master. GET leads atribuídos retorna 403 sem lead.read.
- Nenhuma concessão automática de novas capacidades. Mutations e histórico demonstrados na fixture com grants explícitos; no main permanecem condicionados a uma concessão explícita. Administração conserva teto Master e restrição ROUTING_POLICY_PENDING para retomada de participação; sem role assignment via BFF.
- Preservadas V1 V2 V6, gate, V3/bootstrap/A209/A313, sem banco operacional, integração real, Multi Agents, commit/push/merge/deploy.
## Matriz
A311 A312 A343 homologadas localmente no escopo aprovado; 41 H, 11 P, 15 B, 12 N. Formal 79/79 inalterado. Matriz anterior e atual arquivadas. Não significa autorização de instalação operacional.