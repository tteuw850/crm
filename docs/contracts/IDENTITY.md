# A102 — Contrato candidato de identidade v0.2

Status: proposta técnica revisada conforme sete ajustes do proprietário, pendente de revisão formal. CodeBridge contrato 1; API v0.1. Base da worktree f925de403201033f20c87912d9d982eef8e9c905; checkout oficial consultado 6ab7af07f9f27f1bd61c435efb87c0bc7fe04b18. ADR-001 D01-D14 prevalece (Java 21/Spring Boot, Next.js, PostgreSQL, sem Supabase). Consultar PERMISSIONS.md, IDENTITY-DATA.md, ATTENDANCE, CHANNELS e EVENTS; evidências e hashes no modelo de dados. A102 somente documentação; A103/A104/A108 implementam após aprovação, sem mudança global nesta etapa.

## 1. Evidências e domínio
M19 confirma vendedor interno/externo, ativo/inativo, rodízio/pausa e WhatsApp pessoal; M16/M20 indicam relatórios e configurações exclusivos Master. Inativos para interno configurável, observado OFF. M23 mostra login, não mecanismo de autenticação. Demais regras de perfis não demonstradas; propostas não equivalem a permissões observadas.
- User: UUID, name, email, status, version, createdAt, updatedAt; passwordHash e authzVersion internos. PENDING_ACTIVATION: conta administrativa criada, sem credencial utilizável, sem sessão e sem elegibilidade. ACTIVE: credencial provisionada, exatamente um perfil ativo e demais invariantes; DISABLED: bloqueada, sessões revogadas e histórico preservado. Criação sempre PENDING_ACTIVATION; ativação apenas fluxo de provisionamento aprovado (não PATCH genérico). Desativação de ACTIVE ou PENDING_ACTIVATION; reativação DISABLED -> PENDING_ACTIVATION após autorização, com credencial anterior invalidada e novo provisionamento; sem reutilizar sessão.
- Role/Permission: catálogo de capacidades; UserRole e RolePermission preservam histórico. MASTER, SUPERVISOR, SELLER_INTERNAL, SELLER_EXTERNAL candidatos. Um único perfil ativo por usuário inicialmente (zero permitido fora de ACTIVE); troca atômica e revogação. Sem composição de privilégios.
- SellerProfile: id, userId único, type INTERNAL/EXTERNAL, active, routingStatus PARTICIPATING/PAUSED/NOT_APPLICABLE, contato profissional opcional, version. Status comercial não equivale a conta; pausar não apaga atribuições. Vendedor sem conta pendente.
- Team/TeamMember: equipe/setor e vínculo explícito user-team, histórico; multiequipe/filiais pendentes, não ampliar escopo automaticamente.
- Session: token opaco revogável, somente hash persistido; AuditEvent: registros separados de sucesso e tentativa negada, sem segredos.
Conversation.assigneeId, Channel.ownerUserId e Message.actorId HUMAN referenciam User.id; teamId refere Team.id. Atribuição exige conta ACTIVE, perfil operacional elegível, equipe/canal e regra aprovada. Canal pessoal não implica acesso global. Cliente e identidade de canal distintos de User (A109).

## 2. DTOs e REST candidatos
JSON camelCase UTF-8, UTC ISO 8601, UUID, Problem Details. UserView {id,name,email,status,roleCode,teamIds,version,createdAt,updatedAt}; roleCode anulável somente fora de ACTIVE. SelfView: dados próprios/capacidades e escopos atuais. SellerView {id,userId,type,active,routingStatus,version}; TeamView {id,name,active,version}; RoleView {code,name,permissionCodes}; SessionView {id,createdAt,lastSeenAt,idleExpiresAt,absoluteExpiresAt,current,revokedAt?}. Sem hashes, tokens ou IP bruto. Page {items,nextCursor}, limit 50/max100, cursor opaco ligado a principal/filtro/escopo.
| Método e caminho /api/v1 | Entrada / saída | Controle |
|---|---|---|
| GET /users | filtros status,teamId,q,cursor; 200 Page | identity.user.read |
| GET /users/{id} | UUID; 200 UserView | identity.user.read por recurso |
| POST /users | name,email,roleCode?,teamIds; 201 PENDING_ACTIVATION | identity.user.manage; roleCode exige também identity.role.assign |
| PATCH /users/{id} | expectedVersion,name?,status?; 200 | identity.user.manage; status apenas transições administrativas acima |
| PUT /users/{id}/role | expectedVersion,roleCode; 200 | identity.role.assign; troca única atômica |
| GET /roles | 200 catálogo | identity.role.read |
| GET /teams | 200 Page | identity.team.read |
| POST /teams | name; 201 | identity.team.manage |
| PATCH /teams/{id} | expectedVersion,name?,active?; 200 | identity.team.manage |
| PUT /teams/{id}/members | expectedVersion,userIds; 200 | identity.team.manage; preservar histórico |
| GET /sellers | 200 Page | identity.seller.read |
| POST /sellers | userId,type; 201 | identity.seller.manage |
| PATCH /sellers/{id} | expectedVersion,type?,active?,routingStatus?; 200 | identity.seller.manage |
| POST /auth/login | email,password; 200 SelfView + cookie | anônimo, CSRF/origin/rate limit |
| GET /auth/me | 200 SelfView | sessão válida |
| POST /auth/renew | 204 + cookie rotacionado | sessão válida, CSRF |
| POST /auth/logout | 204 + remoção cookie | CSRF, revogação corrente |
| GET /auth/sessions | 200 sessões próprias | session.self.read |
| DELETE /auth/sessions/{id} | 204 | session.self.revoke, próprio recurso |
| POST /users/{id}/sessions/revoke | reason; 204 | session.other.revoke; escopo e auditoria |

Validação: UUID, nome não vazio max120 candidato, e-mail normalizado max254 candidato, perfil/equipes existentes e autorizados, enum, expectedVersion >=0. Rejeitar campos extras, passwordHash, ator e privilégios fora de DTO. Paginação/ordenação allowlist. 400 entrada inválida, 401 sem sessão, 403 ação proibida em recurso visível, 404 fora de escopo/inexistente, 409 conflito, 429 rate limit; Problem Details sem PII ou stack trace. Rota de ativação ordinária, reset, convite e MFA pendentes; nenhuma rota de bootstrap público. Não retornar senha temporária.

### Idempotência e versão (EVENTS)
POST/PATCH/PUT de negócio exigem Idempotency-Key (inclui substituição de perfil e membros). Escopo principal autenticado + método + rota canônica com ID + chave; chave 1-128 ASCII, retenção candidata 24h. Hash SHA256 do corpo validado canônico inclui expectedVersion, referências e campos relevantes. Autenticar e reautorizar recurso/ação ANTES de consultar ou devolver replay. Mesmo hash e recibo concluído retorna status/body originais mesmo se versão atual avançou; nunca repete efeito. Chave igual e hash diferente -> 409; em andamento -> 409 com retry orientado; nova chave e versão antiga -> 409 sem efeito. Na mesma transação reservar chave, comparar versão (CAS/lock), alterar recurso e vínculos, incrementar version uma vez, auditar sucesso/outbox e gravar recibo; rollback tudo em falha. Não persistir recibo de sucesso para falha; tentativa negada segue auditoria independente. Após expirar recibo, expectedVersion/constraints ainda impedem duplicação; criação exige identificador/unique de negócio quando aplicável. Reautorização inclui campos de resposta; negar replay se visibilidade mudou.
Auth: não guardar senha, token, cookie ou hash de corpo com senha em recibo. Renovação usa rotação atômica; logout/revogação própria são idempotentes pelo estado e autorização, sem devolver segredo. Revogação administrativa POST usa regra de idempotência de negócio. Exceções a revisar em A104/A108.

Exemplos sintéticos:
```json
{"expectedVersion":3,"roleCode":"SELLER_INTERNAL"}
```
```json
{"type":"about:blank","title":"Conflito","status":409,"detail":"A versão informada não corresponde à versão atual.","instance":"/api/v1/users/00000000-0000-4000-8000-000000000001"}
```
## 3. Autenticação e sessão — propostas técnicas
Argon2id com salt individual e parâmetros calibrados, rehash quando necessário; parâmetros e política de senha pendentes. Sessão opaca CSPRNG 256 bits, persistir SHA256 do token de alta entropia, não da senha. Cookie HttpOnly, Secure em HTTPS, SameSite=Lax candidato, host-only, Path definido conforme BFF; nunca localStorage, URL, logs ou DTO. Mesma origem via BFF Next.js: browser fala apenas com origem frontend; BFF encaminha credencial exclusivamente ao backend fixo, sem confiar em cabeçalhos de identidade fornecidos pelo browser, sem cache de resposta privada, preservando Set-Cookie e controles de origem. Backend valida sessão e autorização; BFF não substitui. Dev HTTP loopback exceção explícita e restrita a localhost, nunca produção. CSRF (token vinculado à sessão ou pré-sessão para login, não ao cookie secreto) e Origin estrito nas mutações inclusive login/logout/renew; rejeitar origem ausente/inválida no fluxo browser conforme A108. Sem CORS amplo; topologia WebSocket via mesma origem a validar.
Login somente ACTIVE com perfil válido, falha uniforme, rate limit e auditoria sem senha. Sessão nova a cada login. Em cada request validar hash, revogação, status, authzVersion, idle e prazo absoluto. Idle 30 minutos desde última atividade autenticada válida, absoluto 12 horas desde criação; agora >= qualquer prazo -> 401. Atualização monotônica apenas em atividade válida, não estender por polling/heartbeat/renew automático; sem cache que enfraqueça expiração. Clock controlável. Renew rotaciona token atomicamente, um vencedor, anterior inválido; não estende absoluto, nem idle sem atividade válida. Logout/reset/desativação/troca de perfil/perda de escopo revogam ou invalidam versão atomicamente; checar sempre estado atual. Reuso de token anterior não autentica; política de alerta e limite de sessões pendentes. WS reautoriza handshake/inscrição/entrega, fecha quando revogado/expirado ou perde escopo; nenhuma autorização por claims do browser.

## 4. Primeiro Master — proposta operacional
Somente após autorização do proprietário, migrations reservadas e schema verificado em ambiente explicitamente autorizado. Operador autorizado usa comando administrativo local de execução única, fora do HTTP e sem senha em argumento, histórico, variável versionada ou log. Confirmar banco alvo e identidade do operador; inserir/selecionar conta PENDING_ACTIVATION identificada por e-mail verificado pelo proprietário. Obter senha pelo prompt protegido ou fluxo de ativação de uso único aprovado, sem transmitir em texto claro; Argon2id no servidor. Em transação serializada pelo mesmo lock de invariante do último Master, conferir ausência de Master ACTIVE e ausência de bootstrap concluído, catálogo válido, atribuir único MASTER, provisionar hash, transicionar ACTIVE, registrar marcador de bootstrap concluído e auditoria de sucesso atômicos. Em falha rollback, registrar tentativa negada/falha em transação independente; nenhum segredo registrado. Reexecução após sucesso recusa mesmo se conta desativada indevidamente; recuperação exige procedimento separado autorizado, não reabrir bootstrap. Sem seed de usuário/credencial, endpoint público, bypass ou senha padrão; remover/desabilitar capacidade operacional após sucesso. Proteger último Master contra desativação/troca concorrente e alterações do catálogo que removam capacidade administrativa. MFA, recuperação, canal de ativação e autorização operacional final pendentes; não implementar nesta tarefa.

## 5. Auditoria e pendências
Sucesso de mutação, versão, outbox e recibo no commit de negócio. Tentativa negada/falha de autenticação/violação de invariante é registro mínimo em transação independente após rollback (ou antes de iniciar transação de negócio); não compartilhar rollback. Falha de auditoria sensível não libera ação, sinaliza operação; política de disponibilidade/retenção e monitoramento pendentes. Sem token, senha, hash, conteúdo privado ou ID não autorizado exposto na resposta. Ator derivado do servidor; correlationId; distinguir anônimo/sistema/humano.
Pendentes: perfis reais, supervisor, delegação, multi-equipe/filial, vendedor sem login, titularidade canal pessoal, carteira/fila/transferência/inativos, aprovação de cada concessão comercial, login por e-mail, provisionamento normal, reset/MFA, parâmetros Argon2id, limite de sessões/rate limit, WS/BFF detalhes, retenção LGPD, reautorização jobs e reserva de migrations. Negar enquanto não houver decisão. A103 bloqueada por conflito Windows IDENTITY.md vs identity.md (evento 171); não iniciar. A104/A108 revisam e testam fluxo, A102 não altera código, configuração ou DB.
