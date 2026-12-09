# Integracao comercial - decisoes aprovadas 2026-11-30
Branch dev/crm-single-chat-20261130; base 122620a435d1ba65be456c17461cedf83d69ce50.
Fonte: aprovacao comercial explicita do proprietario neste ciclo. Esta decisao substitui propostas conflitantes; nao concede automaticamente linhas role_permissions, nao habilita scheduler ou operacao. G=global autorizado; E=equipe; P=proprio recurso/carteira; A=destinatario autorizado; N=negado.
| Funcionalidade | MASTER | SUPERVISOR | SELLER_INTERNAL | SELLER_EXTERNAL |
|---|---|---|---|---|
| Gerenciar usuarios | G | N | N | N |
| Gerenciar equipes | G | N | N | N |
| Consultar clientes | G | E | P | P |
| Consultar funil | G | E | P | P |
| Movimentar oportunidades | G | E | P | P |
| Atribuir oportunidades | G | E | N | N |
| Consultar avisos | A | A | A | A |
| Publicar avisos | G | N | N | N |
| Historico avisos | G | N | N | N |
| Gerenciar tarefas | G | E | P | P |
| Importar CSV | G | E | N | N |
| Gerenciar visitas | G | E | P | P |
| Pos-venda | G | E | P | P |
| Consultar campanhas | G | E | A | A |
| Gerenciar campanhas | G | E | N | N |
| Indicadores comerciais | G | E | N | N |
| Distribuicao manual | G | E | N | N |
| Rodizio automatico | N | N | P | N |
| Alertas escalonamento | G | E | N | N |
| Configurar feriados | G | N | N | N |
| Ultima compra | G | E | P | P |
## Regras aprovadas
Master pode criar clientes para terceiros, equipe e responsavel obrigatorios; dedupe por carteira. Ambos os tipos de vendedor visitam e acompanham pos-venda da carteira. Master/supervisor gerenciam campanhas e importam CSV. Destinatario de campanha nao equivale a carteira: relacao precisa ser definida e persistida antes de liberar. Somente interno elegivel participa do rodizio; pausado/desativado fora; ultimo expirado excluido da proxima selecao; sem alternativa aguardar sem tentativa ficticia. Seg-sex 08-18 America/Sao_Paulo, 5 min uteis, feriados alterados recalculam saldo com tempo ja consumido preservado, 3 expiracoes efetivas, alerta Master/supervisor da equipe. Primeira resposta humana aceita no episodio encerra prazo. Funil 4 etapas aprovadas, WON/LOST terminais preservam etapa; codigos, transicoes permitidas e motivos ainda nao definidos.
## Implementacao e limites
CommercialPermissions e CommercialAccess implementam teto por perfil + permissao persistida + sessao atual + escopo; nao seed/grant. JdbcAuthRepository preserva filtro anterior de identidade/sessao e inclui capacidades comerciais efetivas; frontend reconhece nomes novos sem inferir papel. CommercialConfig e allowlist opt-in crm.api.enabled + crm.commercial.enabled; crm.customer.enabled adicional para leitura clientes. Sem flags por padrao, sem migrations. Rotas GET /api/v1/customers/{id}/last-purchase, GET/POST /api/v1/notices, GET /api/v1/notices/history. GET clientes existente composto somente leitura; cadastro terceiro/dedup nao implementado, demais mutacoes bloqueadas. Notice publish exige notice.publish e notice.publish.global ou notice.publish.team, equipes ativas; history Master + notice.history.read; consulta notice.read + audiencia. Cursor assinado ligado a ator, versao authz, perfil, equipes, tipo consulta e limite. Chave UUID obrigatoria por ator; replay reautoriza, conflito 409; audit atomico. Limites de proposta anterior (120/4000/10/100), historico global inclui vigentes/futuros/expirados. Validacao de input antes do service ainda nao possui auditoria comercial completa. Bling FAKE default sem mapeamentos, UNMAPPED em vez de inventar compra. Visibilidade validada na mesma transacao; sem chamadas externas.
BFF loopback exclusivamente, CRM_BFF_BACKEND e CRM_BFF_BROWSER_ORIGIN configurados explicitamente; sem configuracao falha 503. Allowlist de auth, leitura clientes/ultima compra, avisos e equipes. Nao encaminha identidade do browser, cookies externos ou redirects. Preserva CSRF/Origin/Idempotency-Key; servidor reautoriza. Menu e paginas protegidos por /me. Publicacao por equipe na UI exige tambem identity.team.read para selecionar equipes existentes. Sem armazenamento de credenciais ou fixtures reais. Nenhum deploy.
RoutingAttemptClock: fixture table routing_attempt_clocks, checkpoint UTC, saldo em micros e snapshot feriados. Recalculo usa calendario anterior ate instante efetivo, aplica saldo restante ao novo, nao revive prazo esgotado. Atualiza deadline e next_check atomicamente; worker recusa calendario divergente ate recalculo. Porta administrativa para alterar calendario e recalcular todas tentativas afetadas no mesmo limite ainda nao composta; scheduler desativado. Identidade tecnica e grant routing.participate ainda precisam ser ligados ao dominio existente, que verifica elegibilidade interna e conversation.claim. Concorrencia especifica resposta vs expiracao nao adicionada neste ciclo.
## Impedimentos restantes
A320: catalogo de codigos, transicoes/motivos e composicao; manter preview sem mutacao. A323: integrar TaskPolicy/receipts/A108/DDL e UI. A312: dedupe por carteira ainda difere do ledger por principal/equipe, exigir reconciliacao e contrato para destino da importacao; nao expor. A326: definir campos, estado, conflitos e reagendamento; sem contrato dedicado. A328: falta SaleReference, venda confirmada e politica tracking. A332: destinatarios, catalogo/status e metricas precisam contrato. I-MVP-01 V3-V9, A209, A313 restricoes anteriores preservadas. Nenhuma operacao anteriormente rejeitada repetida. Nao considerar homologacao.

