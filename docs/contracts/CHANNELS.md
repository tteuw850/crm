# CHANNELS — A200 / proposta v0.1

AS-IS M04/E04: Oficial, Pessoal, Instagram; M19: conexão pessoal por vendedor; M12: templates aprovados e arquivo local. Origem técnica do pessoal NÃO comprovada. M11: disparos observados, não autorização; banner não prova políticas vigentes. DeskComm-ARCHITECTURE descreve WAHA/Supabase, não decisão Atlantic. ADR D03/D06 substitui backend/storage/auth; não copiar backend.

## Modelo candidato
Channel: id UUID, kind WHATSAPP_OFFICIAL|WHATSAPP_PERSONAL|INSTAGRAM, label, mode FAKE|SANDBOX|DISABLED, state ENABLED|DISABLED|UNAVAILABLE, teamIds, ownerUserId? (pessoal), createdAt, updatedAt, version. providerAccountRef interno; nunca retornar credenciais, assinatura, token ou URL privada; credentialConfigured boolean se necessário. Inicial FAKE explícito, integração real desabilitada; pessoal sem provedor definido. SANDBOX apenas com autorização separada.
ChannelIdentity: id, channelId, externalIdentityRef opaco único por canal, contactId?, normalizedPhone? (E.164 se disponível), displayName?. Instagram sem telefone válido. Resolver canal por configuração autenticada, nunca body não confiável. Não fundir por nome, CPF ou telefone isolado. Escopo equipe/canal/dono; gestor não recebe acesso global implícito.
Porta adapter (Java conceitual): capabilities(), normalizeInbound(verifiedEnvelope), send(SendCommand), queryDelivery(ProviderRef) opcional, fetchMedia(ProviderRef) opcional. SendCommand: outboundMessageId, channelId, identityId, type, contentRef, idempotencyToken interno, correlationId. Resultado Accepted(providerMessageId,acceptedAt), Rejected(code,retryable), Unknown(code). Adapter não decide RBAC, distribuição, métricas ou persistência. FakeAdapter sem rede/credenciais/dados reais; roteiro determinístico de sucesso, falha temporária/permanente, timeout ambíguo, duplicação, recibo fora de ordem, mídia inválida; Clock injetável. A203 porta, A209/A210 eventos/outbox, A218/A219 autorização sandbox. Proibir fallback fake -> real.

## REST candidato /api/v1
| Método/caminho | Entrada | Resultado/perm. |
|---|---|---|
| GET /channels | kind,limit,cursor | 200 {items,nextCursor}; leitura escopada |
| GET /channels/{id} | UUID | 200 ChannelView; leitura escopada |
| POST /channels | kind,label,teamIds,ownerUserId? | 201 FAKE; gestão escopada |
| PATCH /channels/{id} | expectedVersion,label?,teamIds?,state? | 200 gestão escopada; sem habilitar real |
| POST /test/channels/{id}/events | envelope fake EVENTS | 202 receiptId; ambiente isolado e perfil teste, ausente em prod |
JSON camelCase candidato, UTC; UUID/enum, label não vazio <=120 candidato, equipes existentes/autorizadas, owner pessoal elegível, rejeitar campos extras. Idempotency-Key em mutação; versão em PATCH; Problem Details conforme ATTENDANCE. Exemplo POST {"kind":"INSTAGRAM","label":"Canal sintético","teamIds":["00000000-0000-4000-8000-000000000003"]} -> 201 mode FAKE,state ENABLED,id gerado. DISABLED/UNAVAILABLE impedem envio e preservam histórico.
## Webhooks futuros
Rota, assinatura/algoritmo, challenge e versão dependem de provedor/ADR; envelope normalizado não é payload Meta. Validar assinatura sobre bytes brutos e conta antes de parse/efeito; segredo fora de código/logs, limites, replay conforme protocolo, rotação, TLS. ACK 2xx só após persistência durável inclusive duplicata; inválido sem efeito; 5xx transitório para retry. Sem rota real nesta fase.
Templates: aprovação externa distinta de arquivo local; envio individual fake e autorizado. Janela 24h observada não é política validada; A222/A218 revisam. Atalhos M21 não enviam sozinhos. M11 histórico/simulação posterior; envio em massa desativado. IA fake isolada A224, Bling fake A220 fora deste contrato. Pendências: provedor pessoal, titularidade, políticas Meta/Instagram, mídia privada, limites, papéis, migração.
