# Matriz consolidada de permissões comerciais — candidata v0.3
Base 122620a435d1ba65be456c17461cedf83d69ce50; PERMISSIONS.md v0.2, IDENTITY.md, ATTENDANCE.md, opportunity.md, task.md, importcsv.md, lead.md, aftersales.md, campaign.md, notices-api-proposal.md, routing-lifecycle-candidate.md e decisões do proprietário em APPROVED-MVP-ROUTING.md. Não altera catálogo, seeds, grants ou segurança. O catálogo existente é reconhecimento técnico, não concessão comercial.
Legenda: G global explicitamente delimitado; E equipe autorizada; P próprio/recurso atribuído; F fila sem conteúdo; U usuário ativo autorizado; C pendente; — negar. Todos os escopos nesta matriz são propostas de concessão, salvo a regra comercial expressamente indicada; até homologação negar por padrão. Criação e atribuição respeitam equipe única do ator/destino e requisitos de cada contrato. GLOBAL nunca concede canal pessoal.
## Catálogo existente
A tabela original de PERMISSIONS.md v0.2 está reproduzida ao final, sem mudança dos escopos candidatos. Capacidade já reconhecida não significa acesso operacional. external.real.enable e broadcast.send permanecem negadas.
## Regras comerciais aprovadas (não são grants)
- Clientes: Master consulta global no escopo aprovado e pode cadastrar para si/terceiro com equipe e responsável obrigatórios; deduplicação por carteira. Edição, exclusão, transferência, favoritos, histórico e inativos não aprovados.
- Funil: Qualificação, Levantamento da necessidade, Proposta enviada, Negociação; WON/LOST são resultados finais, preservam última etapa. Códigos, transições, motivos, requisitos e concessões ainda pendentes.
- Avisos: Master publica global/equipe, título/conteúdo/vigência; vencidos não vigentes, histórico preservado. Acesso de leitura e histórico exige aprovação.
- Atendimento: expediente seg-sex 08-18 São Paulo, feriados configuráveis Master, cinco minutos úteis, carteira elegível prioritária, rodízio, pausados excluídos de novas ofertas automáticas, três expirações efetivas, alerta Master e supervisor correspondente. Canal pessoal sem ampliação implícita. Nenhum scheduler real.
- Bling: simulado, última compra (não interação), FAKE; integração real não aprovada.
## Novas capacidades propostas e escopos recomendados
| Capacidade (cada nome é independente) | MASTER | SUPERVISOR | SELLER_INTERNAL | SELLER_EXTERNAL | Fonte/estado |
|---|---|---|---|---|---|
| opportunity.read | G | E | P | P | A118 candidata |
| opportunity.create, opportunity.update | G/E | E | P | P | A118 candidata; criação em equipe única |
| opportunity.assign | E | E | — | — | A118 candidata |
| opportunity.link, opportunity.stage.change, opportunity.outcome.change | G/E | E | P | P | A118 candidata; políticas de transição/vínculos ainda pendentes |
| opportunity.history.read | G | E | P | P | A118 candidata |
| notice.read | U | U | U | U | nova proposta A324; global ou equipe correspondente |
| notice.publish, notice.publish.global, notice.publish.team | G/E | — | — | — | nova proposta; regra comercial Master aprovada |
| notice.history.read | G | — | — | — | nova proposta; endpoint pendente |
| task.read, task.history.read | G | E | P | P | A322 candidata |
| task.create, task.update, task.complete, task.cancel | G/E | E | P | P | A322 candidata |
| task.assign | E | E | P | P | A322 candidata; vendedores apenas autoatribuição se aprovada |
| task.customer.link | G/E | E | P | P | A322 candidata; customer.read e vínculo obrigatório |
| importcsv.preview, importcsv.commit | E | E | — | — | A114 candidata; exigir lead.create e lead.queue.read |
| lead.read | G | E | P | P | A113 candidata |
| lead.create, lead.queue.read | E/F | E/F | F | C | A113 candidata, sem PII na fila |
| lead.assign | E | E | — | — | A113 candidata |
| lead.claim | C | F | F | C | A113 candidata, elegibilidade explícita |
| lead.update, lead.classify, lead.state.change, lead.customer.link | G/E | E | P | C | A113 candidata; confirmar códigos exatos no contrato/código antes de catálogo |
| visit.read | G | E | P | C | proposta nova; A326 sem contrato |
| visit.create, visit.update, visit.cancel | E | E | P | C | proposta nova, não implementada |
| visit.assign | E | E | — | — | proposta nova, não implementada |
| aftersales.read, aftersales.history.read | G | E | P | C | A121 candidata; sale.read/customer.read separados |
| aftersales.create, aftersales.update, aftersales.state.change, aftersales.tracking.update | G/E | E | P | C | A121 candidata; venda confirmada e política |
| aftersales.assign | E | E | — | — | A121 candidata |
| sale.read | G | E | P | C | dependência candidata A121; domínio de venda não confirmado |
| campaign.read | G | E | P | C | A123 candidata |
| campaign.create, campaign.update, campaign.assign | E | E | — | — | A123 candidata |
| campaign.lead.link, campaign.lead.read | G/E | E | P | C | A123 candidata; lead.read e vínculo próprio |
| campaign.conversion.read | G | E | — | — | A123 candidata; lead.read/opportunity.read e política de métrica |
| alert.read | G | E | — | — | nova proposta A215-A217; alerta comercial aprovado |
| routing.calendar.manage | G | — | — | — | nova proposta granular; settings.global.manage existente não implica grant |
| routing.worker.execute | — | — | — | — | proposta para principal técnico dedicado, não humano; scheduler OFF |
| customer.purchase.read | G | E | P | C | nova proposta A220; customer.read separado, FAKE |
Os códigos de oportunidade/task/CSV/aftersales/campaign derivam de contratos candidatos, não do catálogo existente. Para lead verificar o enum/policy real antes de publicar (não aprovar automaticamente variantes de nomes). A326 só há entrada de navegação, sem contrato de ciclo, campos, escopos ou vínculo. Não criar grant nem API até aprovação. Propostas de vendedor externo conservadoras; nenhuma concessão implícita.
## Distribuição: reconciliação com capacidades existentes
conversation.read, conversation.claim, conversation.assign, conversation.transfer, alert.resolve e channel.personal.access estão no catálogo existente; preservam C/E*/P/F* da matriz original. Política candidata: Master e supervisor explicitamente autorizados podem atribuir dentro do escopo; vendedor interno elegível pode assumir a própria oferta; externo, manual de pausados, acesso pessoal e reatribuição continuam pendentes. alert.read novo é separado de alert.resolve. Worker requer autoridade técnica explícita, sem usar credenciais de usuário humano. O adapter atual exige conversation.assign e policy; não trocar automaticamente por routing.worker.execute antes de revisão.
## Regras transversais
Deny-by-default. Sessão ACTIVE e authzVersion atuais, um perfil ativo, capacidade persistida e política explícita, equipe/carteira/recurso, canal e estado. Reautorizar antes de replay. Listagem/filtros/paginação e contagens escopadas no SQL. Mutações CSRF/Origin, idempotência, CAS e audit atômico, erros sanitizados. Não inferir grant pelo menu ou role. Frontend comercial isolado não importa catálogo e não acessa API; nenhum grant habilitado. Próximo passo: aprovação nominal da matriz, resolver capacidades reais, A108 allowlist, schema e composição; somente então integração.

## Anexo: matriz existente v0.2 (inalterada)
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
| channel.read | C | E* | C | C |
| channel.manage | C | C | — | — |
| channel.personal.access | C | C | C | C |
| realtime.subscribe | C | E* | P* | P* |
| alert.resolve | C | E* | — | — |
| session.self.read | P | P | P | P |
| session.self.revoke | P | P | P | P |
| session.other.revoke | G | — | — | — |
| audit.read | C | — | — | — |

## Commercial approval 2026-11-30
Owner-approved commercial matrix and rules: see docs/contracts/commercial-approved-20261130.md. Earlier conflicting candidate scopes are superseded; no automatic grants or production activation.
