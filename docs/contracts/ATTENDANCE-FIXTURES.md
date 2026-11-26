# ATTENDANCE-FIXTURES — A201 / v1

Status: fixtures sintéticas candidatas para revisão; não são testes funcionais executados nem payloads de provedores. Base A200 v0.1 revisada/integrada (eventos 151/154/156). Escopo exato: este documento e ../qa/ATTENDANCE-FIXTURES.json. Worktree cbma/crm-atlantic-frontend/a201-26f9ae9a, base 9faa48d9f17e378e7ea2e58bad381dbb8eee80d0; main consultada a620807e1348413bd3266978cb236fda4f9b754c. Diff dos quatro documentos A200 entre os dois commits vazio. Contrato CodeBridge v1; RAG local READY 354, oficial pendente de aprovação; leitura direta do Git. SHA256 dos arquivos no checkout CRLF:
- ATTENDANCE.md B93F4D3895AD2DF10A79B4ACC19120B63BA84C12F217D9C292D8E44B2CBB3616
- CHANNELS.md 36F2FCAF5683DDD339BEAFEF15D1EF701FCFAE155340787A73F3EBF91AE2C74A
- EVENTS.md C0CB6A05FD0BA88CD34A880924BF6FA774F74F2D2315152E4FCDAE7271139D46
- ../qa/ATTENDANCE-TESTS.md 3F1357CA029076ED868F435EF3414AAB98FBDFBE9BCEF4F1766787BCA3712628

## Como consumir futuramente
Carregar JSON UTF-8; rejeitar versão desconhecida. fixtureVersion é formato do teste, não API/schemaVersion de evento. Seed contém catálogo de IDs reservados para teste (UUIDs fixos), aliases ref, equipes, atores, canais FAKE, identidades sem telefone e conversas de referência. Nenhum telefone, cliente, credencial ou payload real. Conversas do catálogo não implicam persistência: cada caso recria somente initial (exists=false não cria), demais atributos ausentes são vazio/zero/null conforme tipo, exceto campos explicitamente sem asserção. Todos os casos iniciam isolados; repetir IDs entre casos é intencional. IDs não presentes no catálogo, como attachmentId/eventId, são UUIDs literais da fixture. Resolver campos Ref/Refs no catálogo; externalIdentityRef é identificador opaco. readerOffsets usa aliases como chaves. Campos initial são atalhos de montagem do harness, não DTO.
Clock fixa UTC em 2026-01-15T12:00:00Z, at e *Offset em segundos desde epoch; null = ausente, 0 = epoch. Executar steps em ordem de array, inclusive empate de at. parallelCopies repete o mesmo evento em barreira; parallelClaim/parallelDispatch disputam o mesmo recurso; assertar multiset e vencedor permitido, não ordem de threads. expect.after aponta para step concluído; asserções são projeções parciais cumulativas, campos omitidos não são verificados. replaysResponseFrom aponta para resposta anterior do mesmo caso. Comparar contadores de efeito, não número de entregas. Operações são comandos simbólicos do harness; nenhuma chamada HTTP/WebSocket real. Quando a chave de mutação não estiver explícita, derivar fixture-<id>-<step>; exceção: reentregas/replay usam chave/ID explícito. Comandos sem commandId explícito recebem ID estável por caso/step. Inbound sem sourceEventId usa providerMessageId e canal. restoreOutbound simula estado persistido que chega depois do recibo, sem disparar mensagem. recordNonHuman monta saída IA; dispatch/reconcileCommand representam adapter fake e worker; overrides são locais ao caso. Não gerar timestamps com relógio real, aleatoriedade ou sleep. Não conectar ao banco principal. Testes futuros podem usar banco isolado autorizado.

## Índice e rastreabilidade (QA A200)
| Caso | QA | Objetivo |
|---|---|---|
| F01 | T01 | canais fake e identidade Instagram sem telefone |
| F02 | T11 | 20 entregas concorrentes, 1 efeito |
| F03 | T12 | texto igual IDs distintos; colisão em quarentena |
| F04 | T13 | READ antes da mensagem/SENT tardio sem regressão |
| F05 | T16 | timeout depois do aceite; UNKNOWN, reconciliar sem duplicar |
| F06 | T02, T10 | 401/404, isolamento, corpo role inválido e anexo |
| F07 | T03 | dois claims mesma versão; apenas um sucesso |
| F08 | T06, T07, T08 | espera, IA e confirmação humana tardia |
| F09 | T20 | três ofertas, limite e escalonamento único |
| F10 | T22 | ausência de elegíveis não conta tentativa |
| F11 | T22 | abandono IA em 600s e preferência anterior |
| F12 | T23 | fechamento desligado, proposta aberta, override isolado |
| F13 | T04, T05 | transferência, encerramento, duplicata e novo episódio |
| F14 | T14, T15 | rollback e replay, conflito de chave |
| F15 | T19 | marcador monotônico, leitura independente |
| F16 | T21 | aceite persistido antes do timer, rechecagem |
| F17 | T18 | duplicata realtime, gap/resync, revogação |
| F18 | T17 | concorrência no dispatch, retries limitados e DLQ |
| F19 | T20, T22 | complementar: limites estritos >1h e >24h |

## Decisões não aprovadas para produção
Timeout de oferta 120s e ordem de elegíveis do array são exclusivos da fixture. Abandono IA 600s, autoencerramento OFF, parâmetros observados 2h/24h/25 e alertas são candidatos A200, não prova AS-IS. F12 ativa fechamento somente por override de teste, sem enviar aviso; F18 jitter zero e atrasos explícitos; F19 usa tempo corrido. Papéis/escopo, ordem de validação, reabertura, escolha de elegíveis, SLA/expediente e armazenamento dependem de revisão futura. manager-a é perfil de teste com leitura escopada. F16 cobre a ordem aceite-primeiro, não toda corrida; F18 não simula expiração de lease; F14 não testa escopo de chave em recurso diferente; F08 não exercita nota/falha; F13 não simula recibo após CLOSED. F19 tem referências relacionadas, não equivale a T20/T22. T09, T24-T26 não são cobertos (fora do núcleo A201 ou dependentes de implementação). T01-T23 referenciados parcialmente, não alegar cobertura funcional completa. Sem endpoint, schema, migration, rede ou alteração de outros arquivos.

## Validação desta entrega
Validação estática: parse JSON, IDs únicos, referências de seed, QA e steps, ordem/limites temporais, catálogo sintético, índice cruzado, diff Git. Evidências e contagens efetivas no deliver. Casos funcionais executados: 0; aguardam implementação e revisão. A203 depende da A108.

Resultado observado: 19 casos, 74 passos, 62 checkpoints de expectativa, 22 IDs QA referenciados, 15 entidades de seed. Python 3 (json.loads com rejeição de chaves duplicadas, uuid, datetime e regex): validação estrutural e cruzamento de refs/QA/índice/tempos PASS; segunda validação de tarefas contra BACKLOG e relações seed/inbound PASS. Não houve execução de steps nem asserções de comportamento do CRM.
