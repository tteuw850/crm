# A200 — critérios e relatório de revisão (proposta)

Somente documentação. Referências lidas diretamente no checkout principal D:/CRM-Atlantic-Frontend/docs, contrato v1, API v0.1, ADR D01-D14. Worktree cbma/crm-atlantic-frontend/a200-70640074 HEAD base 921311e9bbff1dc076c68373515648dfab1a2d8e. RAG local READY 348, oficial REQUIRES_SOURCE_APPROVAL; nenhuma passagem RAG usada como verdade. SHA256 fontes locais (não commitadas):
- AGENT-2 BEB797BD202F4ED2BF5C86EDE3D807BF938E031AEAAFBF8F01B841ACB2FDBAFB
- ADR B9B5075C61C1AB6389D64CF5F0D7CEC7E5D2927042E70B8C07600F97BC7C8D8A
- API B55F36C1D51D6C67AD10555BD353DFAC90D6277BEC63C615D3CF05611F4E773F
- openapi 3BDA01077D80166F62A3DE176B32E88914DAF7426187A2B6684DB578895D085D
- BUSINESS-RULES DFD3BA50EAC785E41E1C89AD8F97F00586DD335BF89118FC163BE6810746C9A6
- ROUTING 90A681F14716213EEA94C4F1C4A474EFF319FE0E34AD2FDD1F0AE7FE68B9E0DF
- CRM-Ideal 5A797831B288D457E377B2792752A2B1598925857A8E57ED84E5D6F4E449A894
- DeskComm-ARCHITECTURE 1A3920A697C9DF1B728FBFF6CA5875630B762629211491ACC9FF91214D03CB29
- Mapeamento v0.3 27B725B5BB3237FD645D6112543416728D3475CE0FE9307F89DBEEB9E7C13DD0
- ACCEPTANCE 9A3329B448994782FA5AEBBD45F9942149608044F8FA016C486122B9EFC7249E

## Matriz sintética de aceitação (não executada; backend posterior)
| ID / tarefa | Cenário | Resultado esperado |
|---|---|---|
| T01 A203 | três canais fake; Instagram sem telefone | isolados, nenhuma rede externa |
| T02 A203/A108 | sem sessão, equipe alheia, body role | 401/404/400, nenhum efeito |
| T03 A204 | dois claims mesma versão | um 200, um 409, um evento |
| T04 A204 | transferir, fechar, reabrir por inbound novo | histórico intacto, novo episódio, destino elegível |
| T05 A204 | recibo/duplicata após CLOSED | não reabre |
| T06 A205 | dois inbound sem resposta | waitingSince original, 2 mensagens |
| T07 A205 | IA/nota/QUEUED/falha | não conta primeira resposta |
| T08 A205 | confirmação antiga após inbound novo | espera nova preservada |
| T09 A206 | executável/extensão falsa/tamanho excedido | 415/413, não READY |
| T10 A206 | anexo alheio | 404 sem bytes |
| T11 A209 | 20 reentregas concorrentes mesmo ID | 1 mensagem/evento/contador |
| T12 A209 | mesmo texto IDs distintos; colisão ID conteúdo diferente | 2 mensagens; colisão quarentena |
| T13 A209 | READ antes de SENT e antes de mensagem | pendente, reconcilia, não regride |
| T14 A210 | mesma chave/hash; hash diferente; recurso distinto | replay; 409; escopo independente |
| T15 A210 | commit falha antes de recibo/outbox | rollback total, retry 1 efeito |
| T16 A210 | fake timeout após aceitar | UNKNOWN/reconciliação, sem duplicar |
| T17 A210 | lease expira, dois workers, retry final | token único, DLQ auditada |
| T18 A212 | reconectar, duplicata, gap, sessão revogada | GET resync, dedupe, conexão fechada |
| T19 A212 | leitura inversa e outro usuário | marcador monotônico e isolamento |
| T20 A216 | Clock 3 ofertas vencidas | 1 alerta, manual, sem quarta oferta |
| T21 A216 | humano responde concorrente a timer | serialização, 1 resultado efetivo |
| T22 A215/A217 | nenhum elegível, 10min abandono IA | falta cobertura distinta, devolução sem envio |
| T23 A217 | autoencerramento OFF, proposta aberta | não encerra; lote/Clock se aprovado |
| T24 A218/A219 | assinatura inválida, conta alheia | sem efeito/segredo em log |
| T25 A223/A224 | disparo em massa, IA teste | desativado; fake isolado |
| T26 A226 | reinício após persistência e reentrega | recuperação sem duplicação local |
Testes funcionais planejados 26; executados 0; aprovados 0; falhas 0; não executados 26. A200 é docs; não alegar homologação. Validação documental: quatro arquivos, exemplos JSON, escopo Git e diff --check antes do commit; evidência no deliver.

## Riscos e revisão
Divergência numeração RN entre baseline/inventário a conciliar pelo orquestrador; semântica Mxx/Exx preservada. Endpoints, DTOs, enums, limites, 24h de recibo, retry, timestamps e métricas são propostas, não AS-IS. Pendentes A102/A108 sessão/CSRF, A109 identidade, A206 mídia, A215-A217 SLA/expediente, reabertura, A218/A219 provedor, A222 templates, A338 métricas; reservar migrations com orquestrador. Sem serviços reais, banco principal, push, merge, deploy. OpenAPI global reservado. Aguardar revisão antes de A203.
