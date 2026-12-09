# Evidencias do ciclo de integracao comercial
- Regressao completa clean test exec_6c8c5afc0a484d856cda4d8f718c5109: 157 fontes main e 57 fontes test compiladas; AfterSalesPostgresTest erro de infraestrutura ContainerLaunchException readiness timeout. AfterSalesUnitTest 6 aprovados; cancelamento direcionado durante AttachmentPostgresTest. REGRESSION-INITIAL.md guarda evidencias; nao ha aprovacao completa.
- Teste direcionado exec_133dc03d8279b6afcd1888b951536659: 53 testes, zero falhas/erros/skips, BUILD SUCCESS, 65s, 13:07:32. Bling 16, calendario 13, coordenador 21 (2 novos), HTTP comercial 3 novos. HTTP real com cookie/CSRF, Spring/Tomcat, PG17.12 descartavel; master/supervisor/interno/externo, carteira e equipe, ausencia de grant, excesso de grants, revogacao sessao, publish idempotente e historico Master. Sem BFF/browser no teste HTTP.
- Frontend exec_9b2ba7d6d120226524be82534c9988e6: pnpm typecheck global exit0; Node 48/48 (42 anteriores + 6 novos BFF/client). Os 17 testes de previews do ciclo anterior nao reexecutados nesta chamada. Mocks de fetch nao equivalem a E2E.
- Falha inicial de compilacao corrigida nos controllers; lote frontend grande expirou sem gravar e foi dividido em lotes menores. Sem commit/push/merge/deploy, sem uso de banco operacional, Multi Agents ou worktrees antigas. Todos os novos arquivos e mudancas locais preservados.
- Contrato e limites: docs/contracts/commercial-approved-20261130.md.

com.atlantic.crm.bling.FakeBlingPurchaseLookupTest: 16/0/0/0 SHA256 2ABFC7364DB55C7E9AEF88708696150885570E7AEA759BF96ADEB70C98579FA1
com.atlantic.crm.routing.BusinessCalendarTest: 13/0/0/0 SHA256 65E5FCBC7188FF0CF63BAC795898E3D7A8B0B1014687BEDF9DEEC61B427D2063
com.atlantic.crm.routing.RoutingCoordinatorPostgresTest: 21/0/0/0 SHA256 2982EE4EB2D1C898CBA45439DF2B734098AB52B5E18F692587288A1D14B230CB
com.atlantic.crm.security.CommercialHttpPostgresTest: 3/0/0/0 SHA256 EBE68FE4EC5F73964AEC091A4BC2B1884735F3326826AB2558D3CB63B825A348
Next build exec_6feb6ece07388c2afa885b9b03ecfd2e: Turbopack compiled successfully in 24.2s; cancelled during TypeScript phase because session time limit; no full build or browser E2E approval. Global tsc separately passed.
