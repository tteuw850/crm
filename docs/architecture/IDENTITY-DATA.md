# A102 — Modelo relacional e proposta de migrations v0.2

Status: proposta revisada, não DDL executável. PostgreSQL 17 próprio, ADR-001, DATABASE, BACKEND-LAYERS, API v0.1, ATTENDANCE/CHANNELS/EVENTS. Flyway desativado, reserva de versões exclusiva do orquestrador. Nenhuma migration criada ou aplicada. Complementa IDENTITY.md e PERMISSIONS.md.

## 1. Entidades e constraints candidatas
| Tabela | Campos principais | Constraints e índices |
|---|---|---|
| users | id UUID, name,email,email_normalized,password_hash nullable,status,authz_version,version,created_at,updated_at,disabled_at | PK, UNIQUE email_normalized, versões >=0; PENDING_ACTIVATION/ACTIVE/DISABLED; ACTIVE exige hash Argon2id e perfil único; PENDING_ACTIVATION sem hash utilizável; DISABLED sem sessão válida |
| roles | id UUID,code,name,active,version,created_at,updated_at | UNIQUE code; catálogo, não excluir vínculos históricos |
| permissions | id UUID,code,description | UNIQUE code; catálogo aprovado |
| user_roles | id UUID,user_id,role_id,granted_at,revoked_at,granted_by,revoked_by | FKs, UNIQUE parcial em user_id WHERE revoked_at IS NULL (um perfil ativo, não apenas par); índice role_id; histórico |
| role_permissions | id UUID,role_id,permission_id,granted_at,revoked_at | FKs, UNIQUE parcial par ativo, índices ambos; mudança invalida autorização afetada |
| seller_profiles | id UUID,user_id,type,active,routing_status,professional_phone,version,created_at,updated_at | UNIQUE user_id FK users; INTERNAL/EXTERNAL; PARTICIPATING/PAUSED/NOT_APPLICABLE; índice elegibilidade |
| teams | id UUID,name,active,version,created_at,updated_at | PK; unicidade de nome normalizado pendente |
| team_members | id UUID,team_id,user_id,joined_at,left_at,joined_by | FKs; UNIQUE parcial par ativo, índices equipe/usuário; histórico |
| sessions | id UUID,user_id,token_hash bytea,authz_version,created_at,last_seen_at,idle_expires_at,absolute_expires_at,revoked_at,revoke_reason,token_version | FK, UNIQUE token_hash, 32 bytes; idle <= absolute; índices user/revoked e expiração; rotação CAS |
| audit_events | id UUID,actor_user_id nullable,actor_type,action,target_type,target_id nullable,outcome,reason_code,correlation_id,created_at,metadata JSONB mínimo | PK, índices ator/data, alvo/data, correlation_id, outcome; append-only; SUCCESS/DENIED/FAILURE separados por resultado e transação |
| identity_bootstrap | singleton_key,completed_at,master_user_id,correlation_id | chave singleton, FK user; marcador durável de execução única, sem credencial |

Instantes timestamptz/UTC. Nullable e limites finais após revisão; PKs técnicas preservam histórico. User 0..1 SellerProfile, 0..1 UserRole ativo (exatamente 1 para ACTIVE), histórico 1:N; Role N:M Permission, User N:M Team, User 1:N Session. Status ACTIVE e vínculo/papel ativo são invariante entre tabelas, não CHECK isolado; validar transacionalmente e testar concorrência. DISABLED revoga sessões e invalida hash anterior no reprovisionamento. Sem CASCADE DELETE destrutivo. Não fundir por nome/email; unicidade mantém e-mail desativado até revisão. Não criar usuário/credencial por seed.
Conversation.assigneeId, Channel.ownerUserId, Message.actorId HUMAN -> User.id; teamId -> Team.id. Cliente/identidade canal separados. FK de outros domínios nos seus escopos. Ator humano derivado servidor; alvo polimórfico validado no domínio, sem FK genérica fictícia. Não ampliar capacidade por múltiplas equipes.
## 2. Transações e invariantes
Version otimista de recurso distinta de authz_version. Alterações por POST/PATCH/PUT exigem Idempotency-Key; atualização expectedVersion. Recibo candidato compartilhado com EVENTS: unique(principal_id,method,canonical_route,key), request_hash, estado, status/body sanitizados, expires_at (24h candidato). Não criar tabela duplicada sem coordenação. Validar corpo e reautorizar antes de replay; mesmo hash e recibo concluído retorna resultado original sem revalidar versão atual, desde que visibilidade atual permita; hash diferente ou em andamento 409; nova chave e versão antiga 409. Reserva, CAS/lock da versão, mutação, versão incrementada, auditoria SUCCESS/outbox e recibo na mesma transação. Rollback total em erro; sem recibo sucesso para negativa. Senha/token/cookie nunca em recibo ou hash de request com senha; auth usa rotação/revogação atômica, conforme IDENTITY.
Auditoria DENIED/FAILURE em transação separada após rollback ou quando negada antes da transação de negócio; nunca dentro da transação que falhou. Ex.: serviço externo ao limite transacional persiste via nova transação, não chamada interna ignorando proxy; correlação sem segredo, dedupe quando necessário, não inventar ator ou revelar alvo fora do escopo. Falha de auditoria sensível nega operação e sinaliza monitoramento; retenção/LGPD, grants e estratégia de indisponibilidade a decidir. Sucesso só confirmado se alteração e evento comitaram juntos.
Troca de perfil revoga vínculo anterior antes de criar novo, em transação única com lock user; não remover último Master, nem deixar ACTIVE sem perfil válido. Alteração de papel/catálogo/equipe/status/senha incrementa authz_version e revoga/invalida sessões afetadas na mesma transação; mudanças de equipe/canal rechecadas no domínio. Sessão: token CSPRNG 256 bits, hash SHA256 (senha Argon2id), idle 30 minutos e absoluto 12 horas desde criação; agora >= prazo nega. last_seen monotônico em atividade autenticada válida, não polling/renew automático; não estender absoluto. Rotação CAS token_version, um vencedor, anterior inválido; revogação imutável. Limpeza posterior não é mecanismo de revogação. WS fecha após perda de autorização; cookie HttpOnly Secure HTTPS e CSRF via BFF mesma origem, detalhes A104/A108.
Bootstrap e proteção último Master: serializar pelo mesmo lock de registro singleton ou lock transacional acordado, recontar ACTIVE MASTER válido e conferir marcador completed_at. Comando local autorizado após schema e catálogo revisados, conta PENDING_ACTIVATION, senha por entrada protegida, Argon2id, atribuição única e ativação; marcador e SUCCESS no mesmo commit. Falha rollback, DENIED/FAILURE independente. Reexecução com marcador concluído nega ainda que não haja Master ativo; recuperação separada autorizada. Após bootstrap, mudanças de status, vínculo, papel/catálogo devem preservar um Master ativo com capacidade administrativa. Sem endpoint/seed/senha fixa. Validação concorrente exige Testcontainers, não nesta tarefa.

## 3. Grupos de migrations — somente planejamento
| Grupo | Conteúdo | Dependência |
|---|---|---|
| M-ID-01 | users, roles, permissions, estados/checks | revisar catálogo/provisionamento |
| M-ID-02 | user_roles, role_permissions, índice parcial por user_id | M-ID-01, revisar invariantes |
| M-ID-03 | teams, team_members, seller_profiles | M-ID-01/02, alinhar A200 |
| M-ID-04 | sessions, índices, revogação/expiração | M-ID-01, ADR sessão |
| M-ID-05 | audit_events, identity_bootstrap, privilégios mínimos | M-ID-01/02; alinhar auditoria/recibo EVENTS |
| M-ID-06 | seed catálogo aprovado, sem usuários/senhas | M-ID-01/02/05; idempotência catálogo |

Números acima não são versões Flyway. Orquestrador reserva DDL, grants e conta migration separada da app. Ensaio futuro PostgreSQL 17 Testcontainers isolado, verificar URL/host, schema limpo, FK/unique/check, versão concorrente e idempotência, rollback/auditoria, bootstrap, expiração e backup/restauração descartáveis. Sem clean/drop/truncate/migration no principal. DataSource excluído/Flyway desativado até aprovação; ddl-auto validate após schema. App sem DDL; segredo fora do Git.
## 4. Proveniência e validação

Worktree cbma/crm-atlantic-frontend/a102-128c1b2a, base f925de403201033f20c87912d9d982eef8e9c905; main consultada 6ab7af07f9f27f1bd61c435efb87c0bc7fe04b18. CodeBridge contrato 1, A100 delivered/A102 active no heartbeat/resume; eventos 166/168/169/171/172/173 consultados. Contratos abaixo ausentes da base isolada A102, lidos no checkout oficial (sem merge); hashes de arquivos de trabalho conferidos em 26/11/2026 e coincidem com leitura anterior, exceto DATABASE não comparado anteriormente. RAG local READY 372 arquivos, oficial REQUIRES_SOURCE_APPROVAL; busca lexical por identidade e ATTENDANCE retornou 0, não usada como evidência. Referências internas mantidas locais.

| Fonte | SHA256 |
|---|---|
| ADR-001-project-baseline.md | b9b5075c61c1ab6389d64cf5f0d7cec7e5d2927042e70b8c07600f97bc7c8d8a |
| API-CONTRACT.md | b55f36c1d51d6c67ad10555bd353dfac90d6277bec63c615d3cf05611f4e773f |
| ATTENDANCE.md | b93f4d3895ad2df10a79b4acc19120b63ba84c12f217d9c292d8e44b2cbb3616 |
| CHANNELS.md | 36f2fcaf5683ddd339beafef15d1ef701fcfae155340787a73f3ebf91ae2c74a |
| EVENTS.md | c0cb6a05fd0ba88cd34a880924bf6fa774f74f2d2315152e4fcdae7271139d46 |
| Mapeamento-CRM-Atlantic-Drones-v0.3.md | 27b725b5bb3237fd645d6112543416728d3475ce0fe9307f89dbeeb9e7c13dd0 |
| DATABASE.md | 5079f29e36986fe37619549d8bef5e6481267f8724b5df230da7ad47529c42ad |

Pendências: catálogo de perfis/capacidades, regras comerciais não confirmadas, vendedor sem conta, equipes/filiais, carteira, fila, canal pessoal, inativos, critérios de elegibilidade, aprovação de login por e-mail, fluxo de ativação ordinária e reset/MFA, parâmetros Argon2id, rate limit/limite sessões, política de reuso de token, detalhes BFF/WS, retenção auditoria/LGPD, mecanismo lock definitivo, recibo compartilhado e reserva de migrations. Negar por padrão. P01-P30 em PERMISSIONS são cenários futuros, não testes funcionais executados. A103 conflito Windows IDENTITY.md vs identity.md; não iniciar mesmo que atribuída. Sem migrations, DB, alterações globais, push, merge ou deploy.
