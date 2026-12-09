# A326 — Visitas comerciais: impedimento específico
A109 publicada; A326 tem entrada Visitas na navegação A303 sem rota. Não foi localizado contrato dedicado em docs/contracts da base publicada. O documento CRM Ideal não define ciclo, campos, estados, visibilidade ou vínculo de visitas. Propostas para revisão: consulta por equipe/carteira, criação de compromisso com responsável e data, atualização/cancelamento mediante autorização, histórico. Confirmar se exige cliente, endereço, localização, resultado, timezone, conflito de agenda e estados. Não presumir GPS, automação, integração de calendário ou dados de cliente. Capacidades candidatas visit.read/create/update/cancel/assign na matriz, não reconhecidas ou concedidas. Sem API, persistência ou interface que invente contrato nesta etapa.

## Commercial approval 2026-11-30
Owner-approved commercial matrix and rules: see docs/contracts/commercial-approved-20261130.md. Earlier conflicting candidate scopes are superseded; no automatic grants or production activation.

## Approved local API
GET/POST /api/v1/visits, GET/PUT /{id}, PUT /{id}/state, GET /{id}/history. SCHEDULED/COMPLETED/CANCELLED/NO_SHOW. 1..1440 minutes, observations <=4000. Half-open intervals, only SCHEDULED blocks; seller lock, global identity lock and disposable GiST exclusion. Fixed portfolio match, same-team reassignment, terminal states do not reopen. HTTP lifecycle and concurrent overlapping create passed. No official migration.
