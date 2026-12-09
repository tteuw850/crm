# Decisões ainda não aprovadas — A120/A321
Base: docs/contracts/proposal.md, proposal-documents-candidate-20261204.md, attachment.md, message.md e matriz original. A210 FAKE e limites de acesso de mensagens já autorizados, não reabrir; recomendações abaixo não são políticas efetivas.

| Regra pendente | Comportamento atual | Alternativas | Recomendação | Impacto |
|---|---|---|---|---|
| Escopo/capacidades de propostas por perfil | GLOBAL MASTER, TEAM supervisor, OWN vendedores candidatos; requer grants persistidos + policy | aprovar matriz de operações por perfil; restringir operação | menor privilégio, autorizar explicitamente proposal.read/create/assign/revise/state.change/accept/history.read/document.read/send.fake | A120/A321 liberação |
| Origem dos preços | descrição/valor unitário manual, policy priceApproved obrigatória | manual, catálogo ou híbrido | manual auditado inicialmente, se aprovado | A120/A321 |
| Descontos | absoluto <= subtotal; sem limite comercial padrão | absoluto com teto, percentual, aprovação superior | manter absoluto com teto explícito por perfil | A120/A321 |
| Arredondamento | BigDecimal exato; fração de centavo rejeitada | manter rejeição, HALF_UP, HALF_EVEN | manter exato até regra única aprovada | A120 |
| Validade/prazo/fuso | data ISO opcional; policy valida usando Instant | obrigatória, opcional, prazo padrão configurável | prazo explícito versionado, fuso do negócio definido | A120/A321 |
| Expiração | sem transição automática | bloquear aceite, marcar expirada por processo aprovado | bloquear aceite após validade sem novo estado automático | A120 |
| Condições de pagamento | não há parcelas/condições estruturadas | excluir inicialmente, à vista, parcelamento | estrutura versionada se necessária | A120/A321 |
| Tributos e frete | não incluídos no cálculo | excluir do documento, componentes separados sob regra aprovada | excluir até política aprovada; não inventar valor | A120/A321 |
| Cliente/oportunidade obrigatórios | vínculos opcionais pela policy; sem inferência | cliente obrigatório, ambos obrigatórios, vínculo opcional | cliente explícito para envio; decidir oportunidade | A120/A321 |
| Alteração de vínculos/responsável | imutáveis, sem transferência/desvinculação | manter, nova proposta, operação versionada | manter imutabilidade até regras de transferência | A120/A321 |
| Transições de estado | estados conhecidos; grafo não aprovado; terminais; aceite separado | matriz por operação/perfil | aprovar matriz explícita preservando terminais | A120/A321 |
| Marcador de enviada | WAITING manual registra sentRevision; FAKE não altera proposta | manter separado ou vincular aceite FAKE a transição autorizada | separar simulação e estado comercial | A120/A321 |
| Aceite | manual, ator autenticado, revisão enviada e policy; sem assinatura | manual auditado, confirmação cliente, assinatura futura | manual auditado sem afirmar assinatura | A120/A321 |
| Numeração comercial | UUID técnico + revisão | sequencial global/anual/por equipe | sequência global independente do UUID se requerida | A321/PDF |
| Identidade e campos do PDF | layout laboratório; título, itens, validade, desconto, total e revisão | aprovar layout mínimo ou logotipo/dados comerciais e condições | aprovar conteúdo explícito sem dados fiscais inventados | A120/A321 |
| Indicadores M14 (se incluídos) | não calculados; período/denominador não definidos | incluir com métricas e escopo ou excluir do módulo inicial | excluir do primeiro ciclo até definição | A321, se exigidos |
| Destino do FAKE | binding exige aprovação explícita; teste vincula customerId=contactId e mesma equipe/assignee | seleção explícita de conversa/canal; resolução aprovada por vínculo | seleção explícita e validação de cliente/carteira, sem ampliar permissões de mensagens | A120/A321 |
| Anexo PDF A206 | READY, MIME, tamanho, SHA e policy; inspector/scanner/storage/receipt do upload são fixture | aprovar PDF interno e regras de inspeção/armazenamento/retenção ou manter desativado | somente PDF interno imutável, sem upload externo automático, scanner/storage privados aprovados | A120/A321 |
| Revisão que mudou antes do envio | candidato bloqueia versão obsoleta | bloquear, permitir histórico mediante aprovação explícita | bloquear obsoleta; sem substituir silenciosamente | A120 |
| Reenvio intencional | mesma chave/anexo não duplica; UNKNOWN não reenvia; novo anexo e nova chave podem representar outro comando | permitir reenvio explícito ou dedupe comercial por revisão/destino | reenvio explícito autorizado, com chave nova só quando intencional, manter reconciliação UNKNOWN | A120/A321 |
| Texto de acompanhamento | DOCUMENT sem texto; nenhuma mensagem automática | somente PDF ou texto explícito aprovado | somente documento no primeiro ciclo | A120/A321 |

Dependências técnicas independentes das decisões comerciais: publicar contrato da rota/BFF de composição A119/A206/A210, persistência definitiva/DDL aprovado, integração visual do destino (a simulação atual é isolada), autorização explícita dos grants de proposta e política comercial para main. Migrations bloqueadas/gate/autoridade operacional permanecem fora do escopo. Após aprovação e antes da promoção: backup atualizado da main, restauração independente, troca controlada de artefatos e validação autenticada. Não aplicar políticas sintéticas como reais.
