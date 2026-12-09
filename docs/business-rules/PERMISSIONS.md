# A102 — Matriz candidata de autorização v0.2

Status: proposta revisada, não concessões de produção. Ler com IDENTITY.md e IDENTITY-DATA.md. ADR-001, API v0.1, ATTENDANCE, CHANNELS, EVENTS, M16/M19/M20/M23. Master exclusivo configurações/relatórios observado na interface; Supervisor e demais perfis são candidatos. Um único perfil ativo por usuário, sem composição; PENDING_ACTIVATION/DISABLED não autenticam nem recebem atribuição.

## 1. Matriz de proposta
G = gestão global proposta sujeita a invariantes; E = equipe autorizada; P = próprio usuário ou recurso atribuído; F = fila elegível sem conteúdo de terceiros; C = política explícita pendente; — = negar. Asterisco em E/P/F indica concessão comercial candidata, não aprovada. Qualquer concessão comercial não confirmada, inclusive C e asterisco, resulta em NEGAR até aprovação; nem Master tem acesso implícito a canal pessoal. A matriz não é seed operacional aprovado.
| Capacidade candidata | MASTER | SUPERVISOR | SELLER_INTERNAL | SELLER_EXTERNAL |
|---|---|---|---|---|
| identity.user.read | G | — | — | — |
| identity.user.manage | G | — | — | — |
| identity.role.read | G | — | — | — |
| identity.role.assign | G | — | — | — |
| identity.team.read | G | E* | — | — |
| identity.team.manage | G | — | — | — |
| identity.seller.read | G | E* | P* | P* |
| identity.seller.manage | G | — | — | — |
| settings.global.manage | G | — | — | — |
| reports.global.read | G | — | — | — |
| reports.global.export | G | — | — | — |
| reports.team.read | C | E* | — | — |
| customer.read | C | E* | P* | P* |
| customer.inactive.read | C | C | C | — |
| conversation.read | C | E* | P/F* | P/F* |
| conversation.create | C | E* | P* | P* |
| conversation.claim | C | F* | F* | F* |
| conversation.assign | C | E* | — | — |
| conversation.transfer | C | E* | P* | P* |
| conversation.close | C | E* | P* | P* |
| conversation.reopen | C | E* | P* | P* |
| message.read | C | E* | P* | P* |
| message.send | C | E* | P* | P* |
| attachment.read | C | E* | P* | P* |
| attachment.create | C | E* | P* | P* |
| conversation.mark_read | C | E* | P* | P* |
| proposal.create | C | E* | P* | P* |
| proposal.read | C | E* | P* | P* |
| proposal.revise | C | E* | P* | P* |
| proposal.state.change | C | E* | P* | P* |
| proposal.accept | C | E* | P* | P* |
| proposal.history.read | C | E* | P* | P* |
| proposal.document.read | C | E* | P* | P* |
| proposal.assign | C | E* | — | — |
| proposal.send.fake | — | E* (atendimento próprio aceito) | P* (atendimento próprio aceito) | P* (atendimento próprio aceito) |
| proposal.transfer | — | — | — | — |
| channel.read | C | E* | C | C |
| channel.manage | C | C | — | — |
| channel.personal.access | C | C | C | C |
| realtime.subscribe | C | E* | P* | P* |
| alert.resolve | C | E* | — | — |
| session.self.read | P | P | P | P |
| session.self.revoke | P | P | P | P |
| session.other.revoke | G | — | — | — |
| audit.read | C | — | — | — |
| external.real.enable | — | — | — | — |
| broadcast.send | — | — | — | — |

Concessões G administrativas são propostas técnicas para revisão, não acesso irrestrito a dados. P de sessão própria é proposta técnica comum a usuário ACTIVE. Vendedor interno não vê inativos com configuração OFF; externo negado. Sem acesso a conteúdo da fila antes de atribuição autorizada. Sem disparos ou integração real. Capacidade ausente ou não aprovada = deny-by-default.
## 2. Regra de decisão e auditoria
Autenticar sessão opaca revogável (idle 30 minutos, absoluto 12 horas), validar usuário ACTIVE e exatamente um perfil ativo, capacidade aprovada, vínculo equipe/canal/dono/recurso, estado e invariantes. Perfil ausente, inativo ou múltiplo -> negar. Não inferir papel por tipo de vendedor, menu, payload ou e-mail. Vínculo a equipe não concede capacidade adicional. Atribuição e HUMAN actorId derivam do servidor; não confiar em cabeçalhos de identidade do browser/BFF.
Listagens, contagens, filtros, busca, exportações e paginação aplicam escopo na consulta. Revalidar anexos, destino de transferência, canal, ownerUserId e teamId; mark_read somente próprio marcador. Reautorizar replay idempotente antes do retorno, handshake/inscrição/entrega realtime e reconexão. Perda de perfil/equipe revoga ou invalida authzVersion, fecha WS e revalida ações críticas no limite transacional. Jobs e adaptadores sem poderes implícitos.
401 sessão inválida/expirada ou usuário não ACTIVE; 404 recurso inexistente/fora de escopo; 403 ação sem capacidade em recurso visível; 409 conflito de estado/versão/invariante; 429 rate limit. Nenhum detalhe de recurso invisível em resposta ou contagem. CSRF e Origin nas mutações via BFF mesma origem, inclusive login/logout/renew.
Operações POST/PATCH/PUT de negócio usam Idempotency-Key + expectedVersion nas atualizações: autorização atual antes de replay; mesma chave/hash retorna recibo original sem efeito, conflito de hash ou nova chave com versão obsoleta 409; recibo, sucesso e efeito no mesmo commit. Auth sem segredo em recibos. Auditar sucesso junto da mutação; negadas e falhas em transação independente após rollback, com metadados mínimos, correlationId e ator obtido do servidor (anônimo quando aplicável). Não registrar segredo nem revelar existência de alvo; falha de auditoria não autoriza ação.
Primeiro Master apenas operação administrativa local autorizada, única, sem endpoint ou seed de credencial; proteção transacional do último Master e mudanças de perfil/catálogo. Atribuir perfil único a terceiro exige identity.role.assign além de capacidade de criação quando aplicável. Nenhum perfil pode elevar a si mesmo por payload genérico.

## 3. Cenários candidatos de aceitação (sintéticos, não executados)
| ID | Cenário | Esperado |
|---|---|---|
| P01 | Anônimo consulta users | 401 |
| P02 | Interno configura global | 403/404 conforme visibilidade |
| P03 | Supervisor acessa conversa de equipe alheia | 404 |
| P04 | Filtro de equipe alheia | nenhum dado alheio |
| P05 | Anexo de conversa alheia | 404 |
| P06 | Transferência para destino inelegível | negar sem efeito |
| P07 | Redistribuição sem capacidade | 403 se visível |
| P08 | Master acessa canal pessoal sem política | negar |
| P09 | Interno consulta inativos OFF | negar/ocultar |
| P10 | Externo consulta inativos | negar |
| P11 | DISABLED reutiliza cookie | 401 |
| P12 | Sessão revogada tenta WS | negar e fechar |
| P13 | Replay após perda de escopo | negar sem corpo anterior |
| P14 | PATCH injeta hash/roleCode/ator | 400 |
| P15 | Claim com assigneeId de terceiro | rejeitar campo |
| P16 | Exportação escopada aprovada | só linhas permitidas |
| P17 | Desativação concorrente últimos Masters | preservar ao menos um |
| P18 | Supervisor revoga sessão alheia | 403/404 |
| P19 | Vendedor revoga sessão de terceiro por ID | 404 |
| P20 | FAKE tenta habilitar envio real | negar |
| P21 | Dois perfis ativos ou composição | negar; constraint impede segundo vínculo |
| P22 | Perda de equipe em ação sensível | rechecagem, sem efeito indevido |
| P23 | PENDING_ACTIVATION tenta login/claim | 401 no login; sem elegibilidade |
| P24 | Replay mesmo hash/chave/version antiga | resposta original, efeito único |
| P25 | Nova chave e versão antiga ou hash divergente | 409 |
| P26 | Negativa com rollback de negócio | tentativa preservada, sem auditoria de sucesso |
| P27 | Bootstrap concorrente/repetido | único sucesso, demais negados e auditados |
| P28 | Clock no limite idle/absoluto | 401, renew não ultrapassa limite |
| P29 | Mutação sem CSRF/origin válida | negar |
| P30 | Rotação concorrente | um token novo, anterior inválido |

Pendentes: aprovação de cada concessão comercial, perfis reais, Supervisor, multiequipe/filiais, titularidade canais, carteira/fila/transferência/inativos, delegação, dados pessoais/relatórios/exportação, retenção auditoria, MFA/reset e limites. Negar até decisão; A108 integra autorização após revisão, A102 não modifica segurança global. A103 não deve iniciar por conflito de nomes Windows.

## Commercial approval 2026-11-30
Owner-approved commercial matrix and rules: see docs/contracts/commercial-approved-20261130.md. Earlier conflicting candidate scopes are superseded; no automatic grants or production activation.

### A120/A321 — aprovação explícita 04/12/2026
Tetos acima não são concessões. proposal.assign permite somente designação inicial de vendedor elegível; nenhuma transferência. Envio FAKE exige própria conversa aceita, revisão atual, cliente/equipe/carteira compatíveis, channel.read, conversation.read, message.read, message.send, attachment.create e attachment.read; canal pessoal requer grant específico. V7 consolidada em docs/qa/2026-12-04-proposal-definitive. Não semear grants, não habilitar gate operacional.
