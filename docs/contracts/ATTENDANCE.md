# ATTENDANCE — A200 / proposta v0.1

Contrato candidato, não publicado. CodeBridge v1, API v0.1, ADR-001 D01-D14. Java 21/Spring Boot + PostgreSQL próprios, sem Supabase. Ver CHANNELS.md e EVENTS.md.

## AS-IS
Mapeamento v0.3 M04/E04: inbox três colunas, Oficial/Pessoal/Instagram, filtros, responsáveis, contadores e Escalou (3ª); M02 fila de leads distinta. M17/E17: intervenção após 3 tentativas, alerta >1h. M13/E13 exclui IA da resposta humana. M18/E18 parado >24h. M20/E20/E21: manual/rotativo, abandono IA 10min, fechamento automático desligado, parâmetros 2h/24h/25 e proteção proposta aberta. São observações/declaradas, não testes. Numeração RN baseline diverge do inventário (RN10 resposta humana no inventário, RN12 baseline); usar semântica, pedir revisão. CRM Ideal e DeskComm referências, ADR prevalece.

## Modelo e máquina TO-BE
Conversation: id UUID, channelId, channelIdentityId, contactId?, leadId?, teamId, assigneeId?, state, version, episodeId, createdAt, updatedAt, lastActivityAt, waitingSince?, firstHumanResponseAt?, closedAt?. Episode: id, conversationId, openedAt, closedAt?, firstInboundAt?, firstHumanResponseAt?, waitingSince?. UTC ISO 8601. Identidade sem telefone permitida. Lead, contato, oportunidade e conversa distintos. Uma conversa ativa por (channelId,channelIdentityId), constraint candidata. Reabrir inicia episódio, preserva histórico.
| Estado | Transições |
|---|---|
| WAITING | assumir -> IN_PROGRESS; escalar -> ESCALATED; fechar -> CLOSED |
| IN_PROGRESS | transferir -> WAITING; fechar -> CLOSED |
| ESCALATED | atribuir -> WAITING; assumir autorizado -> IN_PROGRESS; fechar -> CLOSED |
| CLOSED | reabrir manual ou novo inbound válido -> WAITING |
Oferta distinta de aceite; WAITING pode ter responsável ofertado. Transferência exige motivo e destino elegível. Reabertura prefere responsável anterior elegível, senão fila; política a confirmar. Recibo/duplicata não reabre. Estado, versão, evento e auditoria atômicos; lock e rechecagem em corridas. Apenas OUTBOUND HUMAN aceito (SENT ou superior) conta resposta, não QUEUED, nota, IA, sistema ou falha. waitingSince mantém primeiro inbound pendente; confirmação tardia não encerra inbound posterior ao envio; primeira resposta por episódio. Clock controlável.
Tentativa conta oferta efetiva, não cron ou ausência de elegíveis. Três vencidas -> alerta único por episódio/tipo, intervenção manual. Falta de cobertura distinta. SLA/expediente/desempate pendentes; 10min abandono IA no oficial sem humano, não SLA vendedor; devolução sem mensagem. Alertas >1h, parado >24h, cron 1min observados. Autoencerramento OFF; parâmetros observados 2h/24h/25 não ativos, proposta aberta protegida. Sem disparo.

## REST candidato /api/v1
JSON UTF-8 camelCase proposto; lista {items,nextCursor}, cursor opaco ligado a escopo/filtro; limit 50/max100, updatedAt DESC,id DESC; histórico sequence ASC. Capacidades conceituais, nomes finais A102; servidor revalida identidade/equipe/canal/recurso. 400 validação, 401 sem sessão, 403 ação proibida em recurso visível, 404 inexistente/fora de escopo, 409 versão/estado/chave, 413 tamanho, 415 mídia. Problem Details baseline. Idempotency-Key em POST mutável (EVENTS).
| Método/caminho | Entrada | Saída/perm. |
|---|---|---|
| GET /conversations | state,channelId,teamId,assigneeId,waiting,q,limit,cursor opcionais | 200 lista escopada |
| GET /conversations/{id} | UUID | 200 detalhe + ações permitidas |
| POST /conversations | channelId,channelIdentityId,contactId? | 201 criação autorizada sem envio |
| POST /conversations/{id}/claim | expectedVersion | 200 próprio usuário elegível |
| POST /conversations/{id}/transfer | expectedVersion,targetTeamId,targetAssigneeId?,reason | 200 dono/gestor escopado |
| POST /conversations/{id}/close | expectedVersion,reason | 200 dono/gestor |
| POST /conversations/{id}/reopen | expectedVersion,reason | 200 dono/gestor |
| GET /conversations/{id}/messages | limit,cursor | 200 lista escopada |
| POST /conversations/{id}/messages | type,text?,attachmentIds?,templateId?,templateParameters? | 202 Message QUEUED; humano autorizado |
| POST /conversations/{id}/read | throughSequence | 200 marcador próprio monotônico |
| POST /conversations/{id}/attachments | multipart file | 201 Attachment privado |
| GET /conversations/{id}/attachments/{attachmentId} | UUID | 200 stream autorizado |
Validar UUID, version >=0, motivo não vazio <=500, q <=100, enum, vínculos; rejeitar campos desconhecidos. Exemplo claim {"expectedVersion":2} -> 200 state IN_PROGRESS, version 3, assigneeId da sessão. Replay não cria nova atribuição. CSRF/sessão conforme A108. UI mostra erro, vazio, loading e status real; não marca entregue otimisticamente.

Pendências: A102/A108 papéis; A109 identidade; A203/A204 constraints; A206 mídia; A215-A217 SLA e reabertura; A338 métricas; A218/A219 provedores. OpenAPI global reservado ao orquestrador.
