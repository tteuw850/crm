# A302 — Inventário de reaproveitamento do frontend
26/11/2026 | agente-3 | contrato 1; API baseline v0.1 | proposta para revisão

## Proveniência e escopo
- Worktree cbma/crm-atlantic-frontend/a302-16f8967c, base acce1f5c3ce7fbce13cdc6d534956673344af042. Main observada a620807e1348413bd3266978cb236fda4f9b754c. Eventos 152, 154 e 157: A300 integrada, A302 ativa; A303 bloqueada para edição até revisão e regularização de escopos.
- Origem DeskComm D:/CRM-Atlantic-Drones, HEAD d9b1cbe6caeff751e8e6fb3c3a3f5be17a9bf9b2, igual ao upstreamCommit do inventário. git diff HEAD -- app components sem alterações rastreadas antes da leitura; arquivos não rastreados preexistentes fora desses diretórios não foram tocados.
- docs/frontend-inventory.json (checkout oficial): SHA256 3A4D6CA2BF5BC3308A6339261B7EF2BF10D52FDBEC0882E4EAF4F9A040873CC9; 825 caminhos (136 independent-source, 160 requires-adaptation, 323 client-page-reference, 206 not-copied-mixed-or-server-page). Os 273 activeFiles do cabeçalho abrangem também dependências e não são contagem de componentes independentes.
- Leitura direta AGENT-3, ADR-001 D01-D14, API-CONTRACT, FRONTEND-ARCHITECTURE e referências de arquitetura e mapeamento v0.3. RAG oficial aguarda aprovação de fontes; nenhum trecho RAG utilizado como prova.
- Único artefato A302: este documento. Nenhum componente, configuração, dependência, rota, banco, serviço, checkout original ou main alterado. Licença MIT preservada (LICENSE rastreada).

## Critérios de decisão (não significam homologação)
- REUTILIZAR: base visual ou primitiva independente, candidata a manter código e aparência; testar dependências transitivas, tema, acessibilidade e regressão antes de promover.
- ADAPTAR: manter UX/composição e substituir contratos, hooks, estado, fontes de dados, autenticação, ações de servidor e integrações. independent-source significa apenas que o extrator copiou o arquivo, não que funciona na Atlantic.
- RECRIAR: construir fronteira de rota/servidor ou autenticação com Spring Boot e contrato aprovado; reaproveitar elementos visuais e textos não específicos quando possível.
- DESCONTINUAR: não portar implementação SaaS/plataforma incompatível (cobrança da plataforma, signup, tenants); preservar referência e funcionalidade Atlantic equivalente quando aplicável. Proposta sujeita a aprovação, sem exclusões. D14 exige cobertura dos módulos Atlantic antes de simplificar; disparos, IA e integrações não são descartados.
- Classificação por caminho/status e leitura estática de todos os arquivos fonte; marcadores lexicais de dependências são sinais, não análise transitiva. Revisão individual profunda só nos exemplos destacados. Ausência de marcador não comprova independência.

## Identidade visual e A303 — invariantes para revisão
- Preservar globals.css com paleta Sage, neutros greige, densidade aerada, superfícies claras/escuras independentes, spacing de base 4, tipografia, ícones Phosphor centralizados e estados semânticos. Não substituir por outro design system nem redesenhar a marca sem aprovação.
- Manter Button/Card/Dialog/Sheet/Badge/Tooltip/Table/Skeleton e demais primitivas, foco visível e alvos móveis de 44px. Button utiliza cva, Radix Slot e tokens semânticos. ThemeProvider de lib/theme.tsx usa data-theme, preferência do sistema e useSyncExternalStore para hidratação; integrar provider e toggle somente em tarefa autorizada.
- Sidebar e NavHub só existem na origem; Sidebar usa AuthProvider, registry, ação de servidor e contadores. Preservar agrupamento, recolhimento, densidade e navegação responsiva, trocar fontes de identidade e permissões. TopBar, UserMenu, CommandPalette e MobileSidebar são referências, não rotas autorizadas. Rotas pendentes explicitamente indisponíveis; sem links fictícios ou login inventado.
- Main a620807: frontend/app/page.tsx consulta GET http://127.0.0.1:8081/actuator/health, cache no-store, timeout 3000ms, exige HTTP OK e JSON status UP; erro, timeout ou outro status = down. Renderiza role=status, texto e data-backend-status up/down. A302 tem base anterior; A303 deve partir da integração revisada, sem regressão nem simulação. Não confundir saúde Spring com persistência, módulos ou ConnectionHealthDot (poll de sessões dos canais).
- Testes de aceitação propostos (não executados): UP real, DOWN/timeout/JSON inválido com serviço de teste isolado, atualização sem cache, tema claro/escuro/sistema sem mismatch, navegação responsiva por teclado, contraste, loading/empty/error, rotas não prontas inacessíveis. Não desligar o supervisor ativo para testar.

## Evidências de código e riscos de adaptação
- InboxLayout (reference/components/inbox) importa AuthProvider, useConversationsRealtime, useParticipacoesRealtime, actions/shell e diversos hooks de negócio. Manter 3 colunas, lista, thread, composer, ficha, atalhos e estado móvel; trocar permissões, eventos, mutações, filtros, paginação e upload pelo contrato Atlantic.
- ImageMedia usa mediaSrc(messageId), rota de mídia e fallback MediaUnavailable; manter miniatura/lightbox/loading, adaptar autorização e URL. useSendMessage usa React Query, idempotencyKey e cache otimista em POST /api/v1/messages; preservar prevenção de duplicidade e erro, não adotar DTO legado automaticamente. EmojiButton depende de emoji-mart com peer React incompatível apontado em A300.
- KanbanBoard usa @hello-pangea/dnd (não declarado no package atual), useBoard/useMoveCard, reordenação, diálogo e dossiê. Preservar visual/drag somente com contrato e dependências aprovadas. Não equivale a M15 oportunidades detectadas em conversas.
- useImportContacts envia multipart via fetch same-origin e espera envelope legado. lib/api/client.ts, types.ts, errors.ts e ApiErrorToast precisam adaptar cookies/CSRF/CORS, base URL, Problem Details, timeout, idempotência e política de retry conforme ADR de identidade. Não usar o envelope DeskComm como contrato Spring.
- MarcaDoProduto tem SVG inline e cores de tema; manter referência visual sem impor logotipo/nome DeskComm à Atlantic. Tokens, theme-toggle, i18n, icons e EmptyState são base útil; integrar providers e conferir traduções, não assumir que toda dependência já funciona.
- Cinco requires-adaptation sem cópia: components/admin/AdminSidebar.tsx, components/cobranca/PainelDaAssinatura.tsx, components/recursos-opcionais/LinhaDoRecurso.tsx, components/shell/NavHub.tsx, components/shell/Sidebar.tsx. Origem disponível; não são arquivos perdidos. Dois server/mistos aparecem no ativo como bootstrap próprio (app/layout.tsx e app/page.tsx).

## Dependências auxiliares fora das 825 entradas
- Reutilizar como candidatos: lib/utils.ts, lib/ui/icons.ts, lib/clipboard.ts, lib/theme.tsx, lib/branding/{contraste,rampa}.ts e funções de formatação sem chamadas de rede. Adaptar i18n/providers, money (BigDecimal/precisão do contrato), tempo/fusos (UTC na API, America/Sao_Paulo na UI), lib/types, schemas e hooks.
- Adaptar todos os hooks de domínio (contacts, inbox, channels, kanban, admin, AI) e lib/api; recriar auth, guarda de rota, realtime, storage e integrações no backend próprio. Sem Supabase operacional, sem credenciais de provedor no cliente e sem chamadas reais nesta tarefa.
- reference está excluída do tsconfig e não integra o build. Promover arquivos por dependência fechada e contrato aprovado, não copiar pastas inteiras. Nenhuma instalação ou atualização de package.json nesta tarefa.

## Cobertura funcional Atlantic (mapeamento v0.3; propostas, não contratos)
| Módulo | Base DeskComm | Caminho proposto |
| --- | --- | --- |
| M01 Painel | app/app/metrics, analise, admin/dashboard, cards/recharts | Adaptar gráficos e filtros; recriar métricas, escopo e drill-down com definições aprovadas. |
| M02 Fila de leads | app/app/leads, kanban, InboxFilters, contadores | Adaptar listagem e ações; recriar rodízio/prioridade e histórico, não inferir SLA. |
| M03 Clientes | contacts, people, companies, ImportContactsDialog | Adaptar busca, favoritos, ficha, importação; contratos para equipamento e deduplicação. |
| M04 Atendimento | inbox, media, composer, templates | Adaptar três colunas e fluxos; contrato de canal, atribuição, mensagens e recibos. |
| M05 Tarefas | tasks, agenda, TarefasNoCard | Adaptar listas, filtros, status; validar prazo, vínculo e responsável. |
| M06 Avisos | shell/FaixasDeCima e banners | Recriar gestão e vigência de avisos, aproveitar apresentação. |
| M07 Visitas | agenda, filtro, endereço, atividades | Adaptar calendário; recriar visita externa, relatório e status. |
| M08 Pós-venda | contatos/UltimasCompras, propostas, tarefas | Recriar caso de pós-venda e vínculo com venda; não presumir entrega/rastreio. |
| M09 Inativos | contacts/UltimasCompras, reativação kanban | Recriar faixas desde última compra; Bling e ajustes dependem de aprovação. |
| M10 Campanhas | campaigns, EstadoDaCampanha | Adaptar cadastro, indicadores, origem e conversão; sem disparos reais. |
| M11 Disparos | campaigns, templates | Inventariar e adaptar posteriormente; envio desabilitado até aprovação. |
| M12 Templates Meta | connections/TemplatesClient, PreviaDoModelo | Adaptar visual e estados, sincronização e aprovação real no backend. |
| M13 Análise | analise, metrics, UsageChart | Adaptar apresentação; recriar fórmulas e denominadores de resposta humana. |
| M14 Propostas | proposals, PropostasDoNegocio, RevisaoDoDocumento | Adaptar lista, itens e dossiê; contrato de versão, preço, aceite e PDF. |
| M15 Oportunidades | kanban, radar, prospecting, conversa | Recriar detecção e revisão de oportunidades da Atlantic; não equiparar ao Kanban. |
| M16 Relatórios | metrics, audit, table, filtros | Adaptar estrutura; recriar consultas/exportações por módulo e perfil Master. |
| M17 Alertas | AlertsBell, ContadorDeCasos, incidentes | Adaptar cartões, gravidade e estados; recriar eventos operacionais e resolução auditada. |
| M18 Roteamento | SeletorDeAtendente, ReassignDialog, ContadorDaFila | Adaptar UI; backend controla atribuição, tentativas, disponibilidade e concorrência. |
| M19 Vendedores | team, users, agenda/FiltroDePessoas | Adaptar tabelas e filtros; recriar identidade, equipes, rodízio e papéis autorizados. |
| M20 Configurações | settings, modulos, branding | Adaptar formulários, recriar parâmetros reais; não copiar gestão SaaS. |
| M21 Atalhos | templates, composer, settings | Adaptar busca e editor; contrato de slug, variáveis e permissão. |
| M22 Teste IA | ai, AgentEditor, GuardrailsEditor | Adaptar visual, recriar ambiente de teste isolado, sem chamadas reais. |
| M23 Login | public/login, auth | Recriar sessão e proteção Spring, reaproveitar campos e visual; MFA depende de ADR. |

## Catálogo por arquivo
Cada linha representa exatamente uma entrada do inventário de origem. Presença A = caminho ativo, R = referência excluída do build, O = somente origem. Se A com status server/misto, arquivo ativo é substituto Atlantic, não cópia presumida. SHA256 é do arquivo DeskComm original lido diretamente; sinais S = Supabase, H = hooks de negócio/auth, V = server action/server-only, N = rede/API, D = dependência DnD, T = realtime/storage, P = provedor externo. Marcadores por busca lexical conservadora, inclusive comentários; não representam teste de integração. Sem marcador = nenhuma ocorrência nos padrões utilizados.


### ADAPTAR (561)
| Caminho original | Status do inventario | Presenca | Bytes | Sinais | SHA256 origem |
| --- | --- | --- | --- | --- | --- |
| app/(public)/error.tsx | client-page-reference | R | difere |  | 97AB1C4E3221C0F60BB6519E83F07BD0F10443302E2E685A9A3332D48A2D5887 |
| app/admin/(protected)/audit/[entryId]/_client.tsx | client-page-reference | R | difere | H | D246D219EC78DDB20E3E8E101B54C88160A5CAED10FE01D66A0E4A1483F18083 |
| app/admin/(protected)/audit/_client.tsx | client-page-reference | R | difere | H | 9DF51FE983A41078211BCC86D68B562AF55E8BAB37543A5C238DD4BA0F14CC8D |
| app/admin/(protected)/cadastro/_form.tsx | client-page-reference | R | difere | V | D4274AAD2DB7D7CF878BD4B2BE397F8F0565FFF7088690EDDC54A15A161D265D |
| app/admin/(protected)/cadastro/_pedidos.tsx | client-page-reference | R | difere | V | ED9A478AB96F7BEB0EC0E270F8CA58B4746A7B7FF6501107D8122E56409B34C4 |
| app/admin/(protected)/configuracao/_form.tsx | client-page-reference | R | difere |  | 625483C347AA3CDA054569DFAAC561EA3E1CCF952B767CE9A3276D3AE7D990F4 |
| app/admin/(protected)/dashboard/_client.tsx | client-page-reference | R | difere | H,T | 9000C266081C6EDBA2B8973BB555B749C6210FEFE286060138547630EBFD7B6C |
| app/admin/(protected)/destinos-internos/_form.tsx | client-page-reference | R | difere | V | 557FA01209B012E6C06101A4466E12CE5F2DB7462138D33058EA7C207FBCBA9D |
| app/admin/(protected)/email/_form.tsx | client-page-reference | R | difere | V,P | 2CAAC82534D69B452510229E9BFCA477172B79BDEE63D2D1144AA7AC5963F0D3 |
| app/admin/(protected)/google/_form.tsx | client-page-reference | R | difere | V,N | 2DC332B660A6394E119D97C9414109FB8041AC1B1A54B9B0CC83653F1EFBD4EE |
| app/admin/(protected)/inbox/_components/AdminSidePanel.tsx | client-page-reference | R | difere | H | 5C3B8823C3A4BE65A1C994D633ED2A0F07EFE56DDAB65F1E225D794292A655E5 |
| app/admin/(protected)/inbox/_components/AdminThread.tsx | client-page-reference | R | difere | H | 114C6678196222D50012F13AC30DC615957E82F429CFAA1BF89A41B963E13816 |
| app/admin/(protected)/inbox/_components/InboxList.tsx | client-page-reference | R | difere | H,T | 7C58168F00B2D0134E160112CBA8E042B16589D462CD11CD7A6297056011C86A |
| app/admin/(protected)/incidents/[id]/_client.tsx | client-page-reference | R | difere | H | B9C999A65C1937F8C54A6DC557958272FE6823BF07D367C81C7BCED0D349AAFB |
| app/admin/(protected)/incidents/_client.tsx | client-page-reference | R | difere | H | 528AA9FBD64EB10CF4EABBEA9EE7247E4BCE03163DF46A0E4ABAF98358FD89B7 |
| app/admin/(protected)/lgpd/_client.tsx | client-page-reference | R | difere | H | 7D5EC76128B30B45F1010FD02DC456E33D151D9A7CD1DAAB245C210D46220947 |
| app/admin/(protected)/lgpd/requests/[id]/_client.tsx | client-page-reference | R | difere | H | DF07C973BB95D35665403DF7339047BD5D656CCBD5FA31741F8557F82932208A |
| app/admin/(protected)/marca/_css-personalizado.tsx | client-page-reference | R | difere | V | 4B06D32169CC327D9A2752294E2BEF515B8527B8206ED57D447816778A0F1402 |
| app/admin/(protected)/marca/_estado.tsx | client-page-reference | R | difere |  | 2378E65687B0DC9690E50CFE62CE3A5A2767A5C8C4B8B9E96EAF278F76330ABC |
| app/admin/(protected)/meta/_form.tsx | client-page-reference | R | difere | V | 33619091A80695A272A23A9A35727649B33437E37422E64CE4F8CA99D77C28B8 |
| app/admin/(protected)/sistema/_form.tsx | client-page-reference | R | difere | V | 67AE5DA275130E710135843FC69B7140508DE0F861252D1CF11F73F10131BC60 |
| app/admin/(protected)/usage/_client.tsx | client-page-reference | R | difere | H | 51A01E7A37DD6F2B0B862C4543EF853C18761507D68213E68F746994487673F3 |
| app/admin/(protected)/users/[id]/_client.tsx | client-page-reference | R | difere | H | 245FDFCE892EFB4C9DDB184BE34413B664678CC130DD2152FFCC17CECAC2F02D |
| app/admin/(protected)/users/_client.tsx | client-page-reference | R | difere | H | 7779B652D4EDD4AFB9CBC64445EECF272768CF92E8385E463CA33EEEFCE98B77 |
| app/app/_components/AppShell.tsx | client-page-reference | R | difere |  | E73F150C2124FD7F4C2FF2F0682327AA00D412B352247536ADE2B95C8C8FCFC0 |
| app/app/activities/_components/ActivityReportClient.tsx | client-page-reference | R | difere |  | 494DC63CBF1D4E0A9632CF9283E5C9F40D5145FE2437A799CF2F16F8FCC5E9A1 |
| app/app/activities/_components/Relatorios.tsx | client-page-reference | R | difere |  | FD1EFBBBA622765CFAEA6E9BE5F2E50AF95802A5610A65F6224415A9B7BBCDA7 |
| app/app/activities/_components/TagReportClient.tsx | client-page-reference | R | difere |  | 51E28F09F4C559A47AB40C44D48D49C91A4D276F6EF7C96965BCE30ABFB1BBCE |
| app/app/ads/meta/_components/MetaAdsClient.tsx | client-page-reference | R | difere | N | D0B465684AF23FEBA9219726C36826118C0007F5280170347B75AD5C1DFF0A94 |
| app/app/ads/meta/_components/TabelaDeCampanhas.tsx | client-page-reference | R | difere |  | A51100D37E556ED742F3B922826446D9020EE447371139D4EBBCC0F3E8DB2972 |
| app/app/agenda/_client.tsx | client-page-reference | R | difere | N | 08ECB4FA83A12D35AB8724420573299BF9EE43F26388AFC7E20E155032C84A7F |
| app/app/agenda/_components/AvisoDaConexaoGoogle.tsx | client-page-reference | R | difere |  | D490A707F2E0850967E0265C5E20ABAD4D32FC0DFBD21776C3209F91D2EE7BB5 |
| app/app/agenda/_components/CartaoDaConexaoGoogle.tsx | client-page-reference | R | difere | N | A8BD84B84F3B360F26FA2500C9E625F0D04E6D914E0CE3932744063591E52C4C |
| app/app/agenda/avisos/_components/AvisoDeAgendamento.tsx | client-page-reference | R | difere | H | 94659C75B6E0C09CFB3C9A033A75571EBB8E4EA11F32B17AB06C64B88DECC8FB |
| app/app/agenda/error.tsx | client-page-reference | R | difere |  | A9C1265186636F6A038E392C8F77E0254E135CFAC4D206D553A957A2492FC076 |
| app/app/ai/agents/[id]/_client.tsx | client-page-reference | R | difere | H | 26A0069876CFB2A30F65EB1DD6A19B0C46306B86EAAAA3774612D467E39362DD |
| app/app/ai/agents/[id]/_components/AgentForm.tsx | client-page-reference | R | difere | H,N | E43519F672224277A3C0369BCD12146BCCCABAC7B8E331D22CA20B7F933955E7 |
| app/app/ai/agents/[id]/_components/AgentOperation.tsx | client-page-reference | R | difere | H,N | F9B94B225B9DC01AEED3A1A7F8475C471C1497F3F9C987615428709D2A5C2E1B |
| app/app/ai/agents/[id]/_components/AgentTabs.tsx | client-page-reference | R | difere | H | 26F19C8432E5A88D69356D4CB0AF74C9123E53FD1A935F16D3D293E965A29D21 |
| app/app/ai/agents/[id]/_components/AjustesDeEstilo.tsx | client-page-reference | R | difere | H | 5B673CED319EE05775F41EC4395228BB2D4BEE0875FF1F616D5C60717A54B909 |
| app/app/ai/agents/[id]/_components/BasesDoAgente.tsx | client-page-reference | R | difere |  | 5621A8A560A4558B5AC7A46A97B8D3192D3BCEEB2449528B602EE4AE7A65561A |
| app/app/ai/agents/[id]/_components/ComandosDoCelular.tsx | client-page-reference | R | difere | N | 6915D1CBC7AB3671AC0051B11C15245A83FAA518DB57169B3E62242A700D1694 |
| app/app/ai/agents/[id]/_components/CredentialPicker.tsx | client-page-reference | R | difere | H | 2FFBE9FA12F737235C3E1BDFE5212A9A4C5E555260EBD38929C9B62533E9D78D |
| app/app/ai/agents/[id]/_components/FollowupFlowPicker.tsx | client-page-reference | R | difere | N | 3CE7717BCB462B684308BE3688E8C19BE7200D8003913EDAD624D29BCF44C8B8 |
| app/app/ai/agents/[id]/_components/FollowupWindowEditor.tsx | client-page-reference | R | difere |  | 94A25AB29928620A3DA027C264888CAC644013CFA0281301CB776326775AA68F |
| app/app/ai/agents/[id]/_components/FunisDoAgente.tsx | client-page-reference | R | difere |  | 6D888FC0EA8D99A1F492457DF272895D7CDA1B6A55E9D689E3C8BDDA455245FF |
| app/app/ai/agents/[id]/_components/HandoffKeywordsInput.tsx | client-page-reference | R | difere |  | 3DC48B8261985DFFCFFA187521860F9BF7628A132C28AEF07D2E8B5286AF6391 |
| app/app/ai/agents/[id]/_components/LegacyRecovery.tsx | client-page-reference | R | difere | H,N | 2856A9D03D99B0964048F94DBF99186978548111A041F65730DABCD5BB4F6891 |
| app/app/ai/agents/[id]/_components/LimiarDeSentimento.tsx | client-page-reference | R | difere | N | EB724178B204299FB4227157D956410673A93CBC79B5D4C0340791FFD05F90C0 |
| app/app/ai/agents/[id]/_components/ModelPicker.tsx | client-page-reference | R | difere | N | F3EA6957CA63260B93663B4D198AEB52ED421EBD5C7DB29EFDE5AFBE1B7DAEE0 |
| app/app/ai/agents/[id]/_components/PainelDeSeguranca.tsx | client-page-reference | R | difere | H | 46B4E6E3EBE7D7BE8080BB7F94B81D43C0039CE1B2860B97FAE99F30427A796D |
| app/app/ai/agents/[id]/_components/PainelDoOperador.tsx | client-page-reference | R | difere | H | 499E5F416E4B67C5F37F8FBD1E67CFD7713D97DE3DE88E864E0079B8F81710BC |
| app/app/ai/agents/[id]/_components/ProposalsPanel.tsx | client-page-reference | R | difere | H | A855BA5B862746530C0E1F4A3D7B1B5906833CA2E6AF425660BBFF3558C0FEFF |
| app/app/ai/agents/[id]/_components/PublishConfirmDialog.tsx | client-page-reference | R | difere | H | 5DDD703D9A214C475D74616E3D3133E4BED5337893C8BF9143F9B7D4E040DC8C |
| app/app/ai/agents/[id]/_components/RunDetailDrawer.tsx | client-page-reference | R | difere | H | A0C8A37A456C238A160ED11A97FDC38FC25C2967291ED624D4421C7724DD1FDD |
| app/app/ai/agents/[id]/_components/RunsTable.tsx | client-page-reference | R | difere | H,N | A629A7A79D55E3584C6B2A6C8AA31BA45A509E084FA2ACAA7EA0946E701E37B4 |
| app/app/ai/agents/[id]/_components/RunTrace.tsx | client-page-reference | R | difere |  | 8FF62E6ED420782C1BD247D7711856D8A4D3FBFD8CA9F07799C9CC581033AF72 |
| app/app/ai/agents/[id]/_components/ServidorExternoNoAtendimento.tsx | client-page-reference | R | difere | N | 6B99686F5C90E31852FA867B0F15F29C1E3778D2206EE8280B40A8DF757144BF |
| app/app/ai/agents/[id]/_components/TestPanel.tsx | client-page-reference | R | difere | H,N | 17BDBB4A63FE4E9001A39A99F643FABB75122A8946DA1F8EBDDE9387D077037A |
| app/app/ai/agents/[id]/_components/ToolPicker.tsx | client-page-reference | R | difere | N | AC9F870626D4D2F2D7C3CC36DBA87D415957C86BCA2B9E4F4E75F871FA1D7874 |
| app/app/ai/agents/[id]/_components/TriggerEditor.tsx | client-page-reference | R | difere |  | 47BD14ADFF37EEC083C8CF06C866EE9884A97BF1A1FD6108291595B00FFA44E7 |
| app/app/ai/agents/[id]/_components/UsoDasCapacidades.tsx | client-page-reference | R | difere | N | ACC3E164A819AE0F9C192CD13B9361D365DD5CC3FCB4BA7D25F8E037554E3E33 |
| app/app/ai/agents/[id]/_components/VersionDiff.tsx | client-page-reference | R | difere | H | 5BD22D508B3F86165B26F4C0183911C0682EC245DEABFBE8A0445957722D9095 |
| app/app/ai/agents/[id]/_components/VersionHistory.tsx | client-page-reference | R | difere | H | C019CF307D3320E94242AF47A84474D640519A67D95F7DB842E3238F2712B22A |
| app/app/ai/agents/_components/AgentCard.tsx | client-page-reference | R | difere | H | BDFE24D2F17FA46560440E7726772114E14672C72791053EEF7527E78EFE3030 |
| app/app/ai/agents/_components/AgentRowMenu.tsx | client-page-reference | R | difere | H | 4504AB79BE192DBA7109AB9BC72B2AADEC3B72F0DEC21D1AE651D2D671F2A75E |
| app/app/ai/agents/_components/AgentsList.tsx | client-page-reference | R | difere | H | 0E36745457AE14536FED263BB915B9EAF9ABD2591F82706D2EE1E9DCB34D8834 |
| app/app/ai/agents/_components/AgentsListFilters.tsx | client-page-reference | R | difere |  | A1FC3633E8281CED26423D2520EA1D13AB819E0C3787E339F43E18C3CC409058 |
| app/app/ai/agents/_components/AgentStatusBadge.tsx | client-page-reference | R | difere | H | 9264AC3D2A27966B4032FA0B4561F6201D8CB830A9952C330415C03693260BA5 |
| app/app/ai/agents/_components/RenameAgentDialog.tsx | client-page-reference | R | difere | H | FB333C9CCD16A4CD800FDCB837B33DBF783A9CB4DE42787F64AF032E74BD0D41 |
| app/app/ai/cases/_components/CaseChatPanel.tsx | client-page-reference | R | difere | H | 0C8F7D0206090101A128D4B4DFBFFE4AC34DDC723134B282864368555FA612E4 |
| app/app/ai/cases/_components/CaseDetail.tsx | client-page-reference | R | difere | H | 967DF8E43AFCA4FB327F8645945F6E66F613473D61255A3FF8540C18B35509F3 |
| app/app/ai/cases/_components/CaseList.tsx | client-page-reference | R | difere | H | 3D056D5B434562FEE4FBEE5E6F913CA794F6C880E4C033BBB828895780A4E42E |
| app/app/ai/cases/_components/CaseReplyPanel.tsx | client-page-reference | R | difere | H | 66AD7DFBBA47477DF0236DB383DA4CBF7D69E1BD45D10CAEFA73DDB1D74EE540 |
| app/app/ai/cases/avisos/_components/AlertasDoAviso.tsx | client-page-reference | R | difere |  | 07EC877D158A475D999B80776EAE88E289E0DABF3F84DE94ACA047B92B9E8EE9 |
| app/app/ai/cases/avisos/_components/AvisoNoWhatsApp.tsx | client-page-reference | R | difere | H | 94F2AB7B53C7E7ACA3AE6E9307EF6901FCB6124D5EDC350DFC388CC2EA25723E |
| app/app/ai/cases/avisos/_components/EntregasDoAviso.tsx | client-page-reference | R | difere |  | A7162BB90AFF6A039931A0954032FEFAB3E1D948D160A36A259405BC4C9282CD |
| app/app/ai/credentials/_components/AddCredentialDialog.tsx | client-page-reference | R | difere | H,N | E3107194616779B53AE59999345BA1C27EAAB0BD864D445B20EC77636F6618A7 |
| app/app/ai/credentials/_components/CredentialCard.tsx | client-page-reference | R | difere | H,N | FA9943D0BF51D5256AED9238A0CBAC505CA0B96A2295778CBF8589B2C78BDD51 |
| app/app/ai/credentials/_components/CredentialsList.tsx | client-page-reference | R | difere | H | 555BC21465CEA51D86721A3FEC306E07517A57B21EAED5C133CBDB236ACCE828 |
| app/app/ai/credentials/_components/PainelDeLoginCodex.tsx | client-page-reference | R | difere | V | 8F27A971D4923817552E3BD379132C2644ED2188FBD51A0ABE2FC2670335D040 |
| app/app/ai/credentials/_components/RotateCredentialDialog.tsx | client-page-reference | R | difere | H,N | 016395A57C500E21B1E1114FFAA10221FAA0D9B438D0AEAC903608F9E321F38E |
| app/app/ai/evolution/_client.tsx | client-page-reference | R | difere | H | E549DADA30070DD4EB1ED79CF3C5F16E05BE97E9DF44D3E9B873F8AEA07F7E17 |
| app/app/ai/followups/[id]/_components/EdgeConfigPanel.tsx | client-page-reference | R | difere |  | E4560CFA4713BF16F0AA11D40B37A71888428A0CB0383983E08AFC686BF5CC06 |
| app/app/ai/followups/[id]/_components/EtapasDoFluxo.tsx | client-page-reference | R | difere |  | 360D792FA98C71C4BBA4D17F6863F01D0EC624C6BD0AB09197B5C361BD351D7F |
| app/app/ai/followups/[id]/_components/FlowBuilder.tsx | client-page-reference | R | difere |  | BFFC9BF76BDD0610A4F19CD4D3A703172A0AE3F9784F3AE45EA07E1A63ABFB44 |
| app/app/ai/followups/[id]/_components/FlowCanvas.tsx | client-page-reference | R | difere |  | 6DD4CDCACDDD3D3A46FEA1A4397B12C56EEBE7E6EB6D77C3AE4D51032E5B2496 |
| app/app/ai/followups/[id]/_components/forms/ActionForm.tsx | client-page-reference | R | difere | H | 28F61DC076D3767AE59614725B3302FD90417B71F22A6E46C07E853DA5B472F2 |
| app/app/ai/followups/[id]/_components/forms/ClassifyForm.tsx | client-page-reference | R | difere |  | 18F232312F30E691CA401675E42EF5E74499AD594C8D681F51C8EF789855F965 |
| app/app/ai/followups/[id]/_components/forms/CollectForm.tsx | client-page-reference | R | difere |  | 57B9F8DCF59601C2F04929922FA37599541D637E6E97A30121A95DCD6971ED25 |
| app/app/ai/followups/[id]/_components/forms/ConditionForm.tsx | client-page-reference | R | difere |  | 62889C08459120179F68E83EAD68CE34CA3F98FD1416C5BC75C1728AA7F7A5C6 |
| app/app/ai/followups/[id]/_components/forms/EditLeadTagForm.tsx | client-page-reference | R | difere |  | C077C0801A106622CF1BD5F7A46C9A155EE99028F5FDEF10CD50555B0BE5CC49 |
| app/app/ai/followups/[id]/_components/forms/EndForm.tsx | client-page-reference | R | difere |  | 1CCA70C14348B02C6B255684A2079CE440CD85BEE329E86409EC704EF5411CAE |
| app/app/ai/followups/[id]/_components/forms/InternalTaskForm.tsx | client-page-reference | R | difere | H | 0C45840DE9F7F68C61CCEF1C4295ADB7EE18C883EF71A933E4B97863332DF3C6 |
| app/app/ai/followups/[id]/_components/forms/MatchReplyForm.tsx | client-page-reference | R | difere |  | 872E53F55A1D73053E0D9AD81FE0C010BBA571F01709DC5923062396B5B42E25 |
| app/app/ai/followups/[id]/_components/forms/MoveLeadForm.tsx | client-page-reference | R | difere |  | F36B673C2FFEED91D548889D291C7A5E78C24BC50FE49B5238CE93BD773A9350 |
| app/app/ai/followups/[id]/_components/forms/RepeatForm.tsx | client-page-reference | R | difere |  | CA5E4A82B5F3C618E55C9BBDDF71243092A93E8B50157D5D08600766D69D7838 |
| app/app/ai/followups/[id]/_components/forms/SkillForm.tsx | client-page-reference | R | difere | H | 12594293F016572A94BAA0E273ED764D812165E04FAD8F16DC98658B56ABB082 |
| app/app/ai/followups/[id]/_components/forms/WaitForm.tsx | client-page-reference | R | difere |  | 24C7E80425C508E35357B372CC49C2EF52CD0B07E0A138DD73A85431BA237F41 |
| app/app/ai/followups/[id]/_components/NodeConfigPanel.tsx | client-page-reference | R | difere |  | 090F2F8711952530C3AF4CA1DA047D9B2D677A0491A29665584E416114BBFF98 |
| app/app/ai/followups/[id]/_components/NodePalette.tsx | client-page-reference | R | difere |  | C119F7D30A4F86EC5EC89590BD5EAE10345550A19739F0856B698B9004D986E1 |
| app/app/ai/followups/[id]/_components/nodes/ActionNode.tsx | client-page-reference | R | difere |  | 34EAE17B68EA69DD819DEFAD8B071903D100BF926E29CC4158F2457911B6799A |
| app/app/ai/followups/[id]/_components/nodes/ClassifyNode.tsx | client-page-reference | R | difere |  | C33EF2BF76C89AD315576244A34E8C1E8E51CBE8ACE579D6934C74994B36675D |
| app/app/ai/followups/[id]/_components/nodes/CollectNode.tsx | client-page-reference | R | difere |  | 367AF66F4D34B104E7FCD7A2F99412B1D460F3DDC28BA2087787FA713D7C7760 |
| app/app/ai/followups/[id]/_components/nodes/ConditionNode.tsx | client-page-reference | R | difere |  | 943D8CD7B0A5CE78E73417736A6E51B17AAC7A779680685553CCF997A22D5C41 |
| app/app/ai/followups/[id]/_components/nodes/EditLeadTagNode.tsx | client-page-reference | R | difere |  | 15F6B55666934264814558085B3A20872DD89F8ED8B0E2AA6AD53CF1638EAD26 |
| app/app/ai/followups/[id]/_components/nodes/EndNode.tsx | client-page-reference | R | difere |  | DDF5739C488DB79022D24070FDE737C4786383B45B40B543C1086E278C72BDD7 |
| app/app/ai/followups/[id]/_components/nodes/InternalTaskNode.tsx | client-page-reference | R | difere |  | 2B32F4CE9B1094A9A3BDC2D0271F0DBAB1C053A80287E72ADCC9E3BBBE668C74 |
| app/app/ai/followups/[id]/_components/nodes/MatchReplyNode.tsx | client-page-reference | R | difere |  | 1DAB39E1E21F956A990934A5579BDD8C86179F88AE8842857A76A6BBADADBB02 |
| app/app/ai/followups/[id]/_components/nodes/MoveLeadNode.tsx | client-page-reference | R | difere |  | 5226C8817372F53225E93564E4D727FCC5801F4E8792E3377909B975CD7BD45A |
| app/app/ai/followups/[id]/_components/nodes/NodeCard.tsx | client-page-reference | R | difere |  | 5564111AAF87B66005264BF2FDD92B6FDCC58CD00A8D7706D7D8202E42C3356B |
| app/app/ai/followups/[id]/_components/nodes/RepeatNode.tsx | client-page-reference | R | difere |  | EA03603992B830249D6CD57F456EF5DD4F75E0A0DC1FD169BC5863DB506868A4 |
| app/app/ai/followups/[id]/_components/nodes/SkillNode.tsx | client-page-reference | R | difere |  | C2540C35A242138DAE597969C72A82BDDA71A69027C3E8768E840DE122CA707D |
| app/app/ai/followups/[id]/_components/nodes/TriggerNode.tsx | client-page-reference | R | difere |  | 356A134427AE3BDC536F894A54FDFBC651609429B3643C3637A8DBAE7DD332C5 |
| app/app/ai/followups/[id]/_components/nodes/WaitNode.tsx | client-page-reference | R | difere |  | 45EA505F4986326C722DC1EF3873393C040F6C5F7C3C20E7BA8191E52C198DB7 |
| app/app/ai/followups/[id]/_components/PublishBar.tsx | client-page-reference | R | difere |  | 3AAA7E01BB6C8FEE879DBB4BCD8687F03F52F95811668ECB24E18D3152924431 |
| app/app/ai/followups/[id]/_components/TriggerConfigControl.tsx | client-page-reference | R | difere | N | D525F8EE262A480625C70BBAB4EDD44CB3ABE03D26230395BA2E8ED952B663DE |
| app/app/ai/followups/_components/DeleteFollowupFlowButton.tsx | client-page-reference | R | difere |  | DB7916150751611A2EE90B25DDF09736450B87BED31402174AF78392C8B3BFFF |
| app/app/ai/followups/_components/DuplicateFollowupFlowButton.tsx | client-page-reference | R | difere |  | 813DBC780CC46B5576C99EED0A8C433899A56BD67F39B6938470CA13D2BD1DBD |
| app/app/ai/followups/_components/ExportFollowupFlowButton.tsx | client-page-reference | R | difere |  | 3F35FB9819FF316043B1BAE1E81ADA9337ADEC647987C787363A8F0E870C72D3 |
| app/app/ai/followups/_components/FlowsList.tsx | client-page-reference | R | difere |  | 427EA8255DB6974D381B2528A9213EF1A9EB3F71179BED4ED5DCD86E32D1F6D2 |
| app/app/ai/followups/_components/ImportFlowDialog.tsx | client-page-reference | R | difere |  | F7C590A057C4093FBAB5F98E323F363F6401C1E6068681341344AA7DDA07F9B2 |
| app/app/ai/followups/_components/ModelosDialog.tsx | client-page-reference | R | difere |  | A07B756F7F52321834901515BD23ED362A4AA4A44A336D8277A22A907409972D |
| app/app/ai/followups/_components/NewFlowDialog.tsx | client-page-reference | R | difere |  | 8A36D00CD9010E668A8EF2A105D3D3E16882A24B300ED3C7E52189B47FD3814A |
| app/app/ai/followups/_components/QueueTab.tsx | client-page-reference | R | difere | H | 59E22A2963568BAE91FD20A9B83B4EE2C1916A3D446135278EE1D3873C01CF42 |
| app/app/ai/followups/_components/RenameFollowupFlowButton.tsx | client-page-reference | R | difere |  | 55B07986326D1A9C007F68B4E4D2B0BC66FC1D5671332BF7B12799AA2AA94403 |
| app/app/ai/followups/_components/RenameFollowupFlowDialog.tsx | client-page-reference | R | difere |  | 384923A5970EA1A0500AC22AC45F362A82FF84655724C4905FF81316F129EF5B |
| app/app/ai/followups/enrollments/[id]/_components/DossieDoFollowup.tsx | client-page-reference | R | difere |  | 52271F2897C39563175D9317750BC5CA7C3241062F16B200490155B24D896F57 |
| app/app/ai/followups/enrollments/[id]/_components/PlanoDeTempo.tsx | client-page-reference | R | difere |  | 7B9AB244A2D11D334350AFC974E7DD8E85B28D5D475391263D8135192948D007 |
| app/app/ai/inbox/_components/AgentInboxList.tsx | client-page-reference | R | difere | H,N | BE22475115E63D96EA91A1764ED239E7D76058722CEAA24D93C79B8CE141C283 |
| app/app/ai/inbox/_components/LembreteDeCasoParado.tsx | client-page-reference | R | difere | V | 1A596C8401B33417A823285240980469A5AECEBBF21E8A65E5999B9FEE5FF80A |
| app/app/ai/knowledge/sources/_client.tsx | client-page-reference | R | difere | H | FC7CD33C34636BF8E1EFF54008C83C7DC448CB0859EC00933F5DA64FAC8D807E |
| app/app/ai/memory/_client.tsx | client-page-reference | R | difere | H | B0219F97AD73275471F8B7767FF51F1CCA560A44A3EBBFDA5B0A123D8355EA64 |
| app/app/ai/proposals/_components/ProposalsList.tsx | client-page-reference | R | difere |  | 36E3879F9C7AB4B9E0CBE62044DC996417715542C19807178E227B0E10157E52 |
| app/app/ai/providers/_components/CartaoDeMapas.tsx | client-page-reference | R | difere | N | 99464A214B12BFD7F7811B4D2BE07C331BFF9E5C706D95B4FBCB5111EFB82E23 |
| app/app/ai/providers/_components/CartaoDoJev.tsx | client-page-reference | R | difere | N | BD977C7CD6894B8202B7F78F12081CB912E42AC49C1E734C3965B0989BC6F2A5 |
| app/app/ai/providers/_components/PainelDeProvedores.tsx | client-page-reference | R | difere | N | FD150AF50C395BFB9194A9A3416DBE0CCF2508E70D5BC2A64F1E4283E26F4B75 |
| app/app/ai/routers/[id]/_client.tsx | client-page-reference | R | difere | H | A87E2F400A47B5FAE85C7A293AF0EF992FF2EFA2CA4611797936415403D39F92 |
| app/app/ai/routers/_client.tsx | client-page-reference | R | difere | H | 3999BF21A940B84C4DE15DCA302385556394F6577C631B2FEABB97571591F3CA |
| app/app/ai/runs/_components/ExecucoesDeIa.tsx | client-page-reference | R | difere | N | BC0B5E612CF9EF825A0147758EAC40D46A262EE92E4063EBECA3B9AA511D5E8E |
| app/app/ai/runs/_components/RoteamentoResultados.tsx | client-page-reference | R | difere | N | CE861AD3B7436BE9C22D9CA0B047454B93E80FCA70AADE80534EA357DFDD58E4 |
| app/app/ai/skills/_client.tsx | client-page-reference | R | difere | H | 6719113BD844975B68488960C34B11863C5E22FDBFF0DAB8A0E81A0696E0A634 |
| app/app/ai/skills/_components/EditorDeSkill.tsx | client-page-reference | R | difere | H | C989655CF5BFDCEDEB5F21703BE842F71FC89676CCA8A4D9CDA3502A4BA8C312 |
| app/app/ai/usage/_client.tsx | client-page-reference | R | difere | H | FE77D9E0B7FC4607613C77460F91CFEE6FF6F343FFA57F165B54A05632CCB266 |
| app/app/audit/_client.tsx | client-page-reference | R | difere | N | E4A004574C6F4A9330020B4BBE8FA899242F75D1A5A3E66898140670BFA13141 |
| app/app/calls/_client.tsx | client-page-reference | R | difere | H | B6228D3BD1FEA2A8D5681D4FE71CCC9BBD39D2396BF6F9A70E38F141D5DBDE59 |
| app/app/campaigns/[id]/_client.tsx | client-page-reference | R | difere | H,N | D41DBF5E4BEA440CDFA81E9C6C29B2FFFED9217E76121435D9DF410A480E2D73 |
| app/app/campaigns/[id]/edit/_client.tsx | client-page-reference | R | difere | H | 3A9E30BCE5CA9E95C6B3AA4492835E3201802C1AEB6471C8B4227F46C0CB48DD |
| app/app/campaigns/_client.tsx | client-page-reference | R | difere | N | 51927CF56E78906A6B342097B832B52782B44E75F5A0DB9E2FD128BE9839CA38 |
| app/app/campaigns/_components/ModeloDaCampanha.tsx | client-page-reference | R | difere | N | 0129A1242D622B9931D55C9263C95D8FE97CB2D38DB953596C3A58A882282CA2 |
| app/app/campaigns/_components/ModeloDaCampanhaNoDetalhe.tsx | client-page-reference | R | difere |  | 7085038BEDA4344BEB3BED5EFEAD287B870FAA1253FBA78FBA1DDEC4A80E54D3 |
| app/app/campaigns/_components/VelocidadeDaCampanha.tsx | client-page-reference | R | difere |  | 2010C90E2C0FB32B7A7D7B5E1644DB1168F6CD56285E24D6C9E4ED3D47F91BA3 |
| app/app/campaigns/new/_client.tsx | client-page-reference | R | difere | H | 2A09FBA82D16BD35A6BE7A6DF5AD2326D9EA67E21C46AB0EF0D7653FB6DCCEE3 |
| app/app/campaigns/settings/_client.tsx | client-page-reference | R | difere | H | DEEAAED6E085537C3A795465BD92EEB7EAC1866F1B3C1E5B84FD12A042E5551D |
| app/app/comandas/_client.tsx | client-page-reference | R | difere | N | 715144D591DBB6A89E1EDE2000AA0489AAA365CE6902D2DE73D7584D6C46333A |
| app/app/comandas/_pendentes.tsx | client-page-reference | R | difere |  | A3EB8E7ADC83F8B09638913313878B7322846DB961537EBC01325CCBEF2C8DA1 |
| app/app/companies/[id]/_client.tsx | client-page-reference | R | difere | H,N | 07E95D144DF5A0B1813A5A38C3164EA7D37B216CA9FE80854FFAC5E64F3A3787 |
| app/app/companies/_client.tsx | client-page-reference | R | difere | N | 6B9137AC89DBA892F756DA42EB9DE85EA3DFAF6D0C34E97E27AD527E054E7B31 |
| app/app/contacts/[id]/_client.tsx | client-page-reference | R | difere | H,N | C48CE85194165E515BB1386EFD8F9E831CAAAEDEDB31625F464449AAA9D1D82D |
| app/app/contacts/_client.tsx | client-page-reference | R | difere | H,N | 22419114DB03DFF7D8026EC145B8905F5B1EB26E47B5DC0CC1F2DFD8F128812C |
| app/app/error.tsx | client-page-reference | R | difere |  | DBD66937338A22D0F77FA4F71B9E2D72481FEE0589690E4FB85B71B1327E9551 |
| app/app/honorarios/_client.tsx | client-page-reference | R | difere | N | 45546022A8A91B7458EFBF1A673E233551B5E82F6550AD7EB4A85B089CD8F81E |
| app/app/honorarios/_parcelas.tsx | client-page-reference | R | difere | H,N | 0AA9E5D1914209DF79F37E0711E1A03BBACE9EDC2BCFA11B49C07EFCADFB48D0 |
| app/app/imports/[id]/_client.tsx | client-page-reference | R | difere | N | C9A7C634505D741D2CD223B394F53AE147C8E54CA36E8FC973A2D0FDE10B68B8 |
| app/app/imports/_client.tsx | client-page-reference | R | difere | N | 22B6D7910E8F0B9825901ED90F3EDF427D76B66E75EE7D735DA462B0907EA16B |
| app/app/integracao-dados/[id]/_components/ExploradorDeDados.tsx | client-page-reference | R | difere |  | 44D8F10B342CA68D85D74A3BADEA21B819CDAEEAA569D38B682A97BBF726B452 |
| app/app/integracao-dados/[id]/_components/PainelDeFontes.tsx | client-page-reference | R | difere | N | 173D9F798D3AE6FA538BBA3CB2E6FD6952F0AF5381F742D2B043B494E5001CB8 |
| app/app/integracao-dados/[id]/_components/ReceitasProntas.tsx | client-page-reference | R | difere | N | 2EC31419EC8083E31001285101077041E59EAA242F8BC613E40F3D28B9E4988C |
| app/app/integracao-dados/_components/AvisoDoTeste.tsx | client-page-reference | R | difere |  | E02BFC4A13760A329D420CBADE3C2D27D36DF6E3E6A293160BBBB701440EA0D5 |
| app/app/integracao-dados/_components/ComoCriarAcesso.tsx | client-page-reference | R | difere |  | 48B296D0C0FC8D17FA65F394BE35CA3FD72CB56A5D3055C741DDFD679714212E |
| app/app/integracao-dados/_components/FormularioDeConexao.tsx | client-page-reference | R | difere |  | 5A0DB76F3FE1295406E02495A58FF00FD5F3005B7BAF0058A903381A129FC172 |
| app/app/integracao-dados/_components/ListaDeConexoes.tsx | client-page-reference | R | difere |  | 7CAD3E2BB9DF19222D2429EEFEC570980C94FC1C2A856C427EC1A40C2F2C7CE6 |
| app/app/integrations/nuvemshop/_components/ConnectButton.tsx | client-page-reference | R | difere | V | 570642FD73BAA806AEAA3D38CAAC8290E4CB2D3ECE1C7CCC889643569FFA97CC |
| app/app/integrations/nuvemshop/_components/StatusToast.tsx | client-page-reference | R | difere |  | 7D791EAD5CE2FB69C131B6E03FA7B93A6A293964B6E78CB4FC89D86C279A349D |
| app/app/kanban/_client.tsx | client-page-reference | R | difere | H,N | 29B03C79A64B1F26AE8AA4926255B5E3C2B12FCAB2CE85093F1DC3FD16DDAE7F |
| app/app/kanban/_components/ImportarLeads.tsx | client-page-reference | R | difere | N | BEBF9B6E934EC372A38A5BA944186119E8DC0D9662868585DF5FD1FFC2359302 |
| app/app/lgpd/requests/[id]/_client.tsx | client-page-reference | R | difere |  | 3607B1CEB8EC72296E4F239846EEB3854EF2BAD0EB94C0EF1F23B87B219ED408 |
| app/app/lgpd/requests/[id]/ApproveButton.tsx | client-page-reference | R | difere |  | 0198699D5465D34AABF0F46A1C655B577EC5EE3F01121DC406ECFE8DECA9DD50 |
| app/app/lgpd/requests/[id]/AuditTrail.tsx | client-page-reference | R | difere |  | 257808D280DC1EDF4A674F25B30EAC6121EE5AA78746A2BAF2A75A5CE3B6ED7D |
| app/app/lgpd/requests/[id]/PreviewPanel.tsx | client-page-reference | R | difere |  | AF47128B87CB3EDF5704037E39A09A0D2FC14763350B3C260901053D30CD8E8B |
| app/app/lgpd/requests/[id]/SlaTimeline.tsx | client-page-reference | R | difere |  | C8B8555C0E1F32E6EBD7BB08E540047B18DE7A2007F0A13E615F0E414A1F173C |
| app/app/lgpd/requests/RequestsTable.tsx | client-page-reference | R | difere | N | A19FF95269CF506B31CED4E5CBBF45F996B2C059ED18A564F3F15F2D78769253 |
| app/app/lgpd/requests/SlaBanner.tsx | client-page-reference | R | difere |  | F61ECADCB7A9EAA3D86185D00434C2345EEAE24DD381CC7CBECF593C583BC5A6 |
| app/app/metrics/_components/AtritoPanel.tsx | client-page-reference | R | difere |  | C8516D545442B7BBAFADAECA1AB1B9D92819D2A3D769CE850E636B9C7FAB21E9 |
| app/app/metrics/_components/CanaisPanel.tsx | client-page-reference | R | difere |  | 6F4EFFA97AC2188ADA3A510324030A0DF0A57326023E1ACE46FC610BD027518A |
| app/app/metrics/_components/MetaDoMesPanel.tsx | client-page-reference | R | difere |  | E1074C69D8F785C9E9EEC120E4CF6BFE7787743083DADC7E2FEC0BCA1E9E4730 |
| app/app/metrics/_components/MetricsClient.tsx | client-page-reference | R | difere | N | A9E57F1D9EA150DE3C610F806F08515698F75C2E3D5E66FAA9AAD8EF9D2FFF9C |
| app/app/metrics/_components/PerdasPanel.tsx | client-page-reference | R | difere |  | 424D92E431ABB21DA944819DD38B5D1DDBC5121C7F319F0E78AA62871AE3EDC0 |
| app/app/metrics/_components/PrevisaoPanel.tsx | client-page-reference | R | difere |  | B9E5722C107E78D78CCDB0C790BA533B54F281EA3DF216B3665DA8868697A82D |
| app/app/metrics/_components/SeriePanel.tsx | client-page-reference | R | difere |  | 932912CCA8BFC2D2C370EEA92AB2834B441939A9E30A029E0AE09EA40352BD75 |
| app/app/people/[id]/_client.tsx | client-page-reference | R | difere | N | 0CC6FA2BB585255DC7781375E2BF8D80F718A9B381CB83FDA71E5FAAD3DC01A4 |
| app/app/people/_client.tsx | client-page-reference | R | difere | N | D962B55E13AF723DDB8891F5C6F81544E3C0C72945AAC6C33BE25A3693B66A2A |
| app/app/pipelines/[id]/_client.tsx | client-page-reference | R | difere | H | 72266D738C752DDF449BA081AE472EF10AB8D0CEBD23CD2A37D33A5B28C54AE6 |
| app/app/products/_client.tsx | client-page-reference | R | difere | N | CC2EB84E9D092CBA7FFAB9B2B525F9CDCA5439D4208A1CFFF55206AE290BAD6F |
| app/app/products/_edicao.tsx | client-page-reference | R | difere | N | 84DA5C94BB7A098B7E184E3F266D05934C46D42AA7EFB2784A8348917AB07B4C |
| app/app/proposals/[id]/_client.tsx | client-page-reference | R | difere | N | EFF36CA7131471ACF7D9F1359E5FEAE138404AF7BB08677481C8F8BE02E0C3E0 |
| app/app/proposals/[id]/_components/AssistantPanel.tsx | client-page-reference | R | difere | N | 8CC83253CC46C21EA8567841462EF2B72E303C1C6BE720B3599D0E79D6F35AB7 |
| app/app/proposals/[id]/_components/DocumentoCanvas.tsx | client-page-reference | R | difere | N | F34BF9E627B6C7FF13057CF8C2CC3A624AF3E9E2631739EDFCCF9BFA2D771F67 |
| app/app/proposals/_client.tsx | client-page-reference | R | difere | N | FA9F3B58FDDD25C6F1F2F1940EF53917BFD0FA72AF93233D5401B3B8D3C4E178 |
| app/app/proposals/novo/_client.tsx | client-page-reference | R | difere | N | A595A87624790D994F6CA8BFA1652020664528238F4BCA203387A96591BEE8C5 |
| app/app/prospecting/_agent-preview.tsx | client-page-reference | R | difere | N | 10AE8FB54FF0AC58DC8D515E71BF97A634506802159CF0253BF1944363E84335 |
| app/app/prospecting/_agent-summary.tsx | client-page-reference | R | difere |  | B05EED1CEC5C4D1516D4DE07E68AC63711E782D1AD5DEEFC706381F008770165 |
| app/app/prospecting/_auditoria-site.tsx | client-page-reference | R | difere |  | 107BB9438C178FB3E06CAC421FE3DA68B030BED4EC96DAFB9B37097370611D9D |
| app/app/prospecting/_client.tsx | client-page-reference | R | difere | N | 9ECCA9548F4D2FB339AC82A27A6296D3049BA3FF19C9534EB45C530ACEDF73CC |
| app/app/prospecting/_create-agent.tsx | client-page-reference | R | difere | N | D2C17B0C253CC7D32295393CA169BA6F01CBF267C9FBC4B4E9DE5FF083C79622 |
| app/app/radar/_components/RiskRadarList.tsx | client-page-reference | R | difere | H | E7A8BD31E4E7B0B87B82E7F75DECFB7FF76A06FA005C6B94245DFF5F52BE8976 |
| app/app/settings/api-tokens/_components/ApiTokensClient.tsx | client-page-reference | R | difere |  | 05E5B7B2F11BD73AA457BE0EC048873697B7C3B8EC381BF6DF06B36E18B589DD |
| app/app/settings/aplicativo/_client.tsx | client-page-reference | R | difere |  | D6CEDED5671AF15B2E6083DE6B81BA03D75DFB040397D1CABC5D745B8C05618E |
| app/app/settings/atendimento/_assinatura-form.tsx | client-page-reference | R | difere | N | 2BBED1DEA561929BEDE0CB412001DDE4B65D6203D690CAD6FE353F85510E739B |
| app/app/settings/atendimento/_channels-form.tsx | client-page-reference | R | difere | N | FA583372A9A64CF30C35F51AAF9791F5742C6DE4AD5C7AB23E23F5F85FCB9E3B |
| app/app/settings/atendimento/_form.tsx | client-page-reference | R | difere | N | 114F12EB3246E18074C38879726B2EC90630F36ADC04683294A31ADBDFE90D29 |
| app/app/settings/atendimento/_telefoneDeFichaVazia.tsx | client-page-reference | R | difere | V | 89D6B9FB6661B36FDD414F439B01077C46B4216CF871C47E02316387F720E6F1 |
| app/app/settings/atualizacao/_components/UpdatePanel.tsx | client-page-reference | R | difere | N | 176314C60F25925C5D3630CC7DB9F775648EC21D30E03A0AD85D23C16DF07424 |
| app/app/settings/automacoes/_interruptor.tsx | client-page-reference | R | difere | V | 247C8C864BA0A0187AC3D8E973448591B815BE67DB084370D06F3CB5FADEE7C6 |
| app/app/settings/conversoes/_criarAcaoGoogle.tsx | client-page-reference | R | difere | V | 0085EBA688FA182FFD7C62577FEFE629B77299FFDD9A72F465BD8DE18F504B67 |
| app/app/settings/conversoes/_form.tsx | client-page-reference | R | difere | V | BDEBB1D8831C8A28D72DFCCA95906E651FFF10B05FED44923D4692524B83A102 |
| app/app/settings/conversoes/_formCapturaDeUtm.tsx | client-page-reference | R | difere | H,V,N | 1A4CA87DD9CB7052FB592432AA51773802C910EC56015E0A7BE510E13CC46990 |
| app/app/settings/conversoes/_formGoogle.tsx | client-page-reference | R | difere | V,N | B3E94271A5F9D66C038EB6C27ECAFAE76FA955785532ED25248BB45C0D580ACE |
| app/app/settings/conversoes/_identidadeDaMeta.tsx | client-page-reference | R | difere | V | 9115860AAC2A471F898B9B353B5C31D60CEAEB173956FE066835244E2D5057D4 |
| app/app/settings/conversoes/_leadSubmittedCausal.tsx | client-page-reference | R | difere | V | DCB6B995650FE58D103BBB19FEF43C63F68CB049B369E7907148E8A852DF51D5 |
| app/app/settings/conversoes/_linksRastreaveis.tsx | client-page-reference | R | difere | H,V,N | 06CAA8F4A587FBD49C90CCC08CB60BFD86F6EC41792526F1C5F9A3FAF1606BE9 |
| app/app/settings/conversoes/_regrasGoogle.tsx | client-page-reference | R | difere | V | 22492D4FFC9F6570E5EED9019C9C361FD0C73047223A6294796FEE901A12288C |
| app/app/settings/conversoes/_regrasMeta.tsx | client-page-reference | R | difere | V | F381255678640989369B23131401D789E8B08635469EF71D5425C4CB4413CE76 |
| app/app/settings/conversoes/_reprocessar.tsx | client-page-reference | R | difere | N | 3C80BD99FAF83F4C1A3FA3AF571ED2756F2EF8F00C3F80A5C8B57B4892C5E367 |
| app/app/settings/conversoes/_reprocessarClique.tsx | client-page-reference | R | difere | N | B979913E67AF57B481A92B1E522BD0D8B5B0BFABCABBEE9B52196EBAED84D50C |
| app/app/settings/conversoes/_scriptDoSite.tsx | client-page-reference | R | difere |  | F4583325C9F2C79F9353BBB23B39FB9E01217BD2F53D39DD7EF91C12458F2968 |
| app/app/settings/conversoes/_vendaPeloCanal.tsx | client-page-reference | R | difere | V | CBE7D7CB26E96B5A2F1C4C22024926C0632C3E353C1F8CEEFC0A8574652F48B1 |
| app/app/settings/marca/_form.tsx | client-page-reference | R | difere | V | A7261EAAF97E11807965FE03F87F7F0638A5BBB0952B19EDBF9FAF165DEE19D6 |
| app/app/settings/meta-ads/_form.tsx | client-page-reference | R | difere | V | 60AE3299020C556901BDC3CD27B073B4F0ED1C8C29A75D11CB3CE39A155C6813 |
| app/app/settings/metas/_form.tsx | client-page-reference | R | difere | V | D7665503BD6705692E9C41D6AF89F036FCD3C39C80A33C8DA0192758B231C5A7 |
| app/app/settings/notifications/_client.tsx | client-page-reference | R | difere |  | 7BC94562BE8E559F7208773305EA63B377DD3244087AA2D744289F0F888966E6 |
| app/app/settings/notifications/_push-neste-endereco.tsx | client-page-reference | R | difere |  | F02B1AD980261B32D8CD05DC6333182C822EC194395C5837BA3C6061EDA31777 |
| app/app/settings/notifications/_sons.tsx | client-page-reference | R | difere | H,N | 597A611C32942F9E5C858B39D798B76AB175FB98DBF8E5D4320A5BC94D342186 |
| app/app/settings/notifications/_tarefas.tsx | client-page-reference | R | difere | H,V | AB189E5D91ED5DE2DB07FC2B781C9BE8C756638BA10575B0264060CC92A340CB |
| app/app/settings/notifications/_tela-bloqueada-escolha.tsx | client-page-reference | R | difere | V | 3AE484C636E981E8E893B1B43E6AE23571E9BBB5A13E3802DEE78BAFEC06B7EF |
| app/app/settings/profile/_form.tsx | client-page-reference | R | difere | V | 8FDC2D6CBF566C52C0907001F0CE5DF9B71F287BC6E2A703C5FAA3EEE7F38921 |
| app/app/settings/security/_client.tsx | client-page-reference | R | difere | V | 52530DF5C5A4F30F5AF792B359822EFEE5BA64C7F9FE4D5A32FD51FDFC7BA874 |
| app/app/settings/servidor-mcp-externo/_components/CadastroDoServidorMcpExterno.tsx | client-page-reference | R | difere | V | E8F0F1C930735A055A0519F8C8FB288A95027CFC8CB5C32796D7370DD8DCE0A7 |
| app/app/settings/tags/_painel.tsx | client-page-reference | R | difere | N | 944B3195B2B9AA0316C7132644B51C77DF7BBE1B57E8B27DE3BC684B6EDAF921 |
| app/app/settings/tags/_tags-internas-form.tsx | client-page-reference | R | difere | V | 5865ACD928FB090612E046002AFE78E27E69AE450214FDB90C9F641EE0061D67 |
| app/app/settings/tenant/_art15.tsx | client-page-reference | R | difere | N | E48165940D94A792D91C4DBAB1DEBB0F195ED4F87A422AB81C105AE8DD24677A |
| app/app/settings/tenant/_danger-zone.tsx | client-page-reference | R | difere | V | 5977575B4BB3DC73B5105AD4B6F557F9557D806571CBBC2413560A59869815F6 |
| app/app/settings/tenant/_form.tsx | client-page-reference | R | difere | V | D155B008AC86768C271AB43571F15799FAB5B3F5DF7A83014F0BDEBF6FF948F7 |
| app/app/settings/tenant/_inbox.tsx | client-page-reference | R | difere | V | C86880117B8AFEE95A162CFBFDC0C48011D78BBFB425AE960D24798BD1D2C710 |
| app/app/settings/tenant/_interface.tsx | client-page-reference | R | difere | V | 9AFFA4DCD32433C6664B19254342B50B1F85E0A67A5D94F9343FDC77280B246F |
| app/app/settings/tenant/agenda/_client.tsx | client-page-reference | R | difere | H,N | BF6C6B7FC31521BBEB4A709E4E727C8D9A0A15E004EF3C04FDEA9E1995D7F6EF |
| app/app/settings/tenant/financeiro/_client.tsx | client-page-reference | R | difere | N | 7FFE38A596FCAF3B46C8B54516B6EF07D07E9A29E1424972E6846E3F8E705F62 |
| app/app/settings/tenant/financeiro/_comissao.tsx | client-page-reference | R | difere |  | F3FA6AA1F7214A3782E59B7583BC2BDEDC84812765136F4A148E5F6F06300621 |
| app/app/settings/tenant/financeiro/_recorrencias.tsx | client-page-reference | R | difere | H | 9A5DB58161989BFD750247375D606246EB7D089FC66DF96B52535BC0828E5BFC |
| app/app/settings/tenant/pipelines/_client.tsx | client-page-reference | R | difere | H,V,N | 5E630BACDD8538E6B613376DE96955A449D1F6FA8BEB55F8951384DD8087BD24 |
| app/app/settings/tenant/pipelines/_mapping.tsx | client-page-reference | R | difere |  | BB2EA419FC735C83D04888724F8A0713BC5675FB5386142D5A119D6CD8D530AA |
| app/app/settings/tenant/pipelines/_stages.tsx | client-page-reference | R | difere |  | FE178458CDBEEEB91A86F14F50E591BDA8A95EBF413E0EE417AA391ABC4D567B |
| app/app/settings/tenant/proposals/_client.tsx | client-page-reference | R | difere | N | B082E3E42BEE1F5E1BB5A950B5D9DC63C5FE70FCFF4DFB4D521A74C16AA9B6DE |
| app/app/settings/tenant/proposals/modelos/[slug]/_client.tsx | client-page-reference | R | difere | N | DEC2E9E6E4EAACE8C10F8D626FE8CED5A7577C98A1BC7A1E35924A0F0FF88FC4 |
| app/app/settings/tenant/proposals/modelos/_client.tsx | client-page-reference | R | difere | N | 508B1C177A732E3867BDCBD143382421CD96A2F512F5D108697D6AA1447A30D9 |
| app/app/settings/voip-trunk/_client.tsx | client-page-reference | R | difere | N | 9055429908FAC31D321423FAA888A677EE39073C0A4F49EFBD158FDD4F4F9191 |
| app/app/tasks/_components/CalendarioDeTarefas.tsx | client-page-reference | R | difere |  | 38FC5EB8D45B98B7882AB87B6032A7DE90AEA2E76FC5AFE20F0CAAE4D3860CDD |
| app/app/tasks/_components/FormularioDeTarefa.tsx | client-page-reference | R | difere | H | 29C2577085BC79B508170997CC54720AFDC4BFF3A650414FC705EE1DC9CA39AD |
| app/app/tasks/_components/ListaDeTarefas.tsx | client-page-reference | R | difere | H | DA7066BCC25401E00A583A1A012A1520132E0FFFC60CFE055DBB3C972BEBCD7B |
| app/app/tasks/_components/TarefasClient.tsx | client-page-reference | R | difere | H | 7FD49B3507392AADF9864C26A190936F00BAF0DE69D54E9239BC5827637C8B5C |
| app/app/tasks/planos/_client.tsx | client-page-reference | R | difere | H,N | 20648DE816CE322C2876A7A332A658DF65BAD3BBFD0DEDEAEA8E5B32616D676F |
| app/app/team/_components/AttendantsClient.tsx | client-page-reference | R | difere |  | F05D963000697D44DCDDC234F0806BDFCAFDF1ED8CB1E888193E6B1EFB6E6843 |
| app/app/team/_components/TeamInvitesClient.tsx | client-page-reference | R | difere |  | 3F7203840B3E645385B025336E82E17442E24986F5B260096A23331267C09C69 |
| app/app/team/_components/TeamMembersClient.tsx | client-page-reference | R | difere |  | B1E2C7DBD5C39E18CE1564987C40C406A9811209EA0EC381FC6F28A6B6A2225C |
| app/app/team/invite/_components/InviteForm.tsx | client-page-reference | R | difere |  | 5673EA148E496272665EE8B44E877BDEC3225E5321A8688CCA19E44C62C29AA2 |
| app/app/templates/_components/TemplateFormDialog.tsx | client-page-reference | R | difere | H,N | 65053D1310F5B387E9A1093FCD43951E344874C9C559CD2176828F07BF4DF936 |
| app/app/templates/_components/TemplatesClient.tsx | client-page-reference | R | difere | H,N,D | DE31CCE44D0B2BCFB11F0249EE68822464693EC02DD4D1CF4A822B606CC05B11 |
| app/app/webhooks/_components/ActionConfigForm.tsx | client-page-reference | R | difere | H,N | D25384655A7AE55A90247B9F27CAF59EA5B202B2D9E5798AA7A024396CADE258 |
| app/app/webhooks/_components/ActivityTab.tsx | client-page-reference | R | difere | N | B13FE7A877D4865C44E5A3F99CD7D8C98D53CB6BEDEC41867A17C6BCA84A294C |
| app/app/webhooks/_components/CadastrarCampo.tsx | client-page-reference | R | difere | H,V | 78F46CF925C53E75C24FF1681E5756EA998E4F927B561CFD8748F77746DEE9D4 |
| app/app/webhooks/_components/CapturaDetail.tsx | client-page-reference | R | difere |  | 159FEF45CBC55FA8DCCA68DA156B2DC81540870AC706A60031838E30E1C36FB1 |
| app/app/webhooks/_components/CapturasTab.tsx | client-page-reference | R | difere | N | 78F69B285424FF06522848827C498FB80F0BC878C5ADC345A6F192FDA27EBF46 |
| app/app/webhooks/_components/CreateSourceDialog.tsx | client-page-reference | R | difere |  | 13A5B5FCC5F5E966B68FEA9EE85540F0B2373F1D180AEE5FAF571742C5B65309 |
| app/app/webhooks/_components/EtapaDeQualquerFunil.tsx | client-page-reference | R | difere |  | 4474CA55ED0D1EA0EBA4CD47C7FD5786DCE44DCDD6938F4C8A5BDECBB2175A44 |
| app/app/webhooks/_components/RuleEditor.tsx | client-page-reference | R | difere |  | 3E1F06E1834DCD5DB64A2F5DC0D6C55E1F5BB2137B71CE80FE31989CF6E968F9 |
| app/app/webhooks/_components/RulesTab.tsx | client-page-reference | R | difere |  | 28C12ECA2FF4E24C788D7053FCD777C0D7AE5836B3CA9E2819EE022F823E3079 |
| app/app/webhooks/_components/SourcesTab.tsx | client-page-reference | R | difere |  | 7C2160E885FCF154C3266842A3B88C08DB7B27CB15F7E5F643244008437B389E |
| app/app/webhooks/_components/WebhookFormFieldsEditor.tsx | client-page-reference | R | difere |  | 15846C952763D19E1949530D4C5476D8426FE1336606621866DB2EB48E6071E2 |
| app/app/webhooks/_components/WebhooksClient.tsx | client-page-reference | R | difere |  | 564BC06A259B7A58A18C9805D259717A58E61C1FAD41A5762A9ACCF47F361095 |
| app/app/webhooks/automacoes/[id]/_components/CaixaDaAutomacao.tsx | client-page-reference | R | difere | H,N | 545D05F70F16FD8AE044C50773308B1ED36A00C05815DC070CE87FBD0078C121 |
| app/app/webhooks/automacoes/[id]/_components/CanvasDaAutomacao.tsx | client-page-reference | R | difere |  | C305FCCCD0386094E09EE4246C2659B5989230C05BF9C00E922ED328A760537B |
| app/app/webhooks/automacoes/[id]/_components/DesignerDeAutomacao.tsx | client-page-reference | R | difere |  | 9E5FFEE8E3DAEC997D09F74A47491AF33AE666F428A57F7ACCF4AFBD9609F195 |
| app/app/webhooks/automacoes/[id]/_components/PainelDaCaixa.tsx | client-page-reference | R | difere |  | 28B2761C1ABFD536D54AB775460397ED9902B579344BFE861BABFFA3920D8D08 |
| app/app/webhooks/automacoes/[id]/_components/PaletaDaAutomacao.tsx | client-page-reference | R | difere |  | F5609DC11EC5A48EB814CB2BFDC142B67445A6B676A324E7563A9BA9496FC57C |
| app/design/components/Switcher.tsx | client-page-reference | R | difere |  | 9BDC29384B502208083CFD6083FE3E825E18CD66E7A329C32EC2F8369E7E48CC |
| app/design/lib/variant-context.tsx | client-page-reference | R | difere |  | CBF0E1BEED72739D719C5184E02C2A7D715AA12935EC2BD78788C607A922D0F7 |
| app/design/page.tsx | client-page-reference | R | difere |  | 9560C7370D50127F3525D4D4BB11AAEE4A982ABAFD8A01A60CA85471C78DFE30 |
| app/design/sections/SectionComponents.tsx | client-page-reference | R | difere |  | A0F0B659F4262A218E069E2C047B73A5A2D71BBDB028ABB9801B749FA713AFCB |
| app/design/sections/SectionDensity.tsx | client-page-reference | R | difere |  | 121A22CA813556615A75BB64408AB771A628838F344A6456F47943CD78E09AB5 |
| app/design/sections/SectionIcons.tsx | client-page-reference | R | difere |  | AB61F0C773F549C685DD2E34B7F67B45CB7ED7D1BF060F74567FB252799F125B |
| app/design/sections/SectionMotion.tsx | client-page-reference | R | difere |  | 36C85E04AF4A1B873FE78A5228270A15FF517DDCB6D5D2BC0A985BCBD535A830 |
| app/design/sections/SectionPalettes.tsx | client-page-reference | R | difere |  | ADFDEB1828033409BC9D0A05961B19EF32EC56F60892E7531B3AE601A34F65C7 |
| app/design/sections/SectionPatterns.tsx | client-page-reference | R | difere |  | 83E0618D9EA540EF8810FDADF561079BD659990221D09BA10509342187FDF368 |
| app/design/sections/SectionTokens.tsx | client-page-reference | R | difere |  | A7C6F19FDCB11E88FC0797AE63D4924647046258207CC31F997AC7C8E683F20C |
| app/design/sections/SectionTypography.tsx | client-page-reference | R | difere |  | 7E60D3EE4BEB586B5A68E0B2DFE0026541D703F6453553DFCCBB9C1E87B06963 |
| app/error.tsx | client-page-reference | R | difere |  | 995627C56D542F1D4102CCE7E69C57777C118E858179841068B9BDBCF2531132 |
| app/global-error.tsx | client-page-reference | R | difere | P | FE7DFC01FA399A7D71C36FC469DC74574F7CB0F8FE328D05B1E8811FF5DFD243 |
| app/onboarding/_components/OutrasOrganizacoes.tsx | client-page-reference | R | difere | V | 4BB72F085F757A5700AE1FF03546EE37A44E64C872DCA230DBE60BCBB2CBEA0E |
| app/onboarding/_components/SkipToEnd.tsx | client-page-reference | R | difere | V | 0C2A3226AB3A52C0789B8F2313D0173AA9FCEA4FD352D018C2C0D2AF486C4186 |
| app/onboarding/_components/Stepper.tsx | client-page-reference | R | difere |  | A8324813C778B03F985CE88104C20128BDA132E0B600C9FE67E092C2E7EA9EBC |
| app/onboarding/connect-whatsapp/_client.tsx | client-page-reference | R | difere | V,N | 24EB2904A779EBDE98134B5238D74CE4FA0D29BDBEC2D529E2578A15F07CAED4 |
| app/onboarding/done/_client.tsx | client-page-reference | R | difere | V | D4E7DD170FD06D1DC1C5B3400B2AB7E6FC2C240D89118AA5A63ACDFE7A631723 |
| app/onboarding/funil/_client.tsx | client-page-reference | R | difere | V | 15EE772006DC6CE629224E033FA02DD7D61E376744A5CD60EC0AB0BA25A5E402 |
| app/onboarding/invite-team/_form.tsx | client-page-reference | R | difere | V | AA1D8F3A6B3A83EAC149A5E1A2D8FF6B4E641C4D574969B1C4446E4FD2E2B3AA |
| app/onboarding/setup-ai/_form.tsx | client-page-reference | R | difere | V | CC88B829EC0ECF30A95105F6E176228C38AEF0FFC988E0FC5F458772EFDEA674 |
| app/onboarding/setup-ai/_inteligencia.tsx | client-page-reference | R | difere | V,N | B5CCFA14B7AF85D5DB350BF47F603D5443CCEE13C115DF5064AF5466C3D84237 |
| app/onboarding/testar/_client.tsx | client-page-reference | R | difere | V,N | 3245E90AB9AB2B7F61B1C3ECC1AD3799E8A52818F54A1DEEC8B31563CB6724A6 |
| app/onboarding/welcome/_form.tsx | client-page-reference | R | difere | V | 5E8E4FC317C544464EDFAD83DC3BF5251D2C8E4878D9B0B77CF44440C9248379 |
| app/team/accept-invite/[token]/AcceptInviteForm.tsx | client-page-reference | R | difere | V | BAA2C84736F7A59A6985B1E4E570903507CA7C23F2BC20B8260AF6FC76088C03 |
| app/vitrine-agenda/_client.tsx | client-page-reference | R | difere |  | DDD66B9A8DB613CB2D91CA544FDB056E7CF7188157F45BFD52DEBA684685042F |
| components/admin/AdminShell.tsx | requires-adaptation | R | difere |  | CFE8158C52EAC88C52D525DD5E37A208FFD394F0194F5AF84FEF943683DE21C9 |
| components/admin/AdminSidebar.tsx | requires-adaptation | O | - |  | 8C3B07F28FF017D6497D4B4373EFB75754F8430F8631A3C09E4DD056DC0246D9 |
| components/admin/audit/AuditFiltersAdmin.tsx | requires-adaptation | R | difere | H | 3099D183D2E8543BAAC83F31E5040D42D61A4BD214697A17460D836D82EAE076 |
| components/admin/audit/AuditTable.tsx | independent-source | A | difere | H | 08C247A7354161F00D65C1C060C542F6D8D26106662B8BC09541C1F83E6FE4FB |
| components/admin/AvisoSemSmtp.tsx | independent-source | A | difere |  | 6E29980BC165863250270CB8D94D3F45CFF63752A7460A3F60105F6C3D65F0F2 |
| components/admin/CampoDaInstalacao.tsx | requires-adaptation | R | difere | V | BB8684650988457427426920355504F0C405FFE0EF5D1F2B99D056DFC243DF5C |
| components/admin/dashboard/AlertItem.tsx | requires-adaptation | R | difere | N | 6CAFBF4947A8D5BA34B88CB0E99C72FBF965EB34B2D9C2C3DD832980B402252D |
| components/admin/dashboard/AlertsBanner.tsx | requires-adaptation | R | difere | N | 0CB2F0E94BE03DCD469B0540EC61DDA8838F93B4C6DAA82EC477A7714F0610A2 |
| components/admin/dashboard/KPICards.tsx | requires-adaptation | R | difere | N | 2AF6BA6573F05B94328789C176C10499E30E8214A6A82992D8406C63D91B50DD |
| components/admin/ImpersonateButton.tsx | requires-adaptation | R | difere | N | 4FC975906FB00877C271F86439029DB946EADE8EE034293AE91CEB7323C5D3FC |
| components/admin/inbox/TenantBadge.tsx | independent-source | A | difere |  | F48208A92D8986EEE4F29306ADA03AB5CC67C9120EDAA733C3B93F1522E1E8F2 |
| components/admin/incidents/IncidentsTable.tsx | independent-source | A | difere | H | 9945CA69847B81B07BE852BDE479D156203AAA4DB6CB2BBD1ADA083118B0A17C |
| components/admin/incidents/ResolveIncidentDialog.tsx | independent-source | A | difere | H | FC86E8B512F1C78BA2FC85D4CFBAEFB447668B815E94F0A5769F54AD84295E0D |
| components/admin/lgpd/LgpdRequestsTable.tsx | independent-source | A | difere | H | CE37EAF65B32937B246D70F8905A3C5D75A0CA6D108B50B8D41C50C13E5B09A6 |
| components/admin/lgpd/LgpdRiskBanner.tsx | independent-source | A | difere | H | 1078D60A27567F67ACB7AEB52BBEABDFEEB9E711A773743EFBAF1E7BA0FCBB38 |
| components/admin/PlatformModeBanner.tsx | independent-source | A | difere |  | D46FC8A05452DEF5060B4B2575B8EC22FCC834C684B29F01EB08CBEDCBE8EB3A |
| components/admin/usage/UsageCharts.tsx | requires-adaptation | R | difere | N | 8EFF9B2EEE80B6D9721004CC094A2785B2F360C8279D0918502F982ADFCD45E4 |
| components/admin/usage/UsageTable.tsx | requires-adaptation | R | difere | H,N | 755B7A030E9034D2AA51E9AC00B5B0793737305FF8594DFD69AB80BBAB2960EC |
| components/admin/users/UsersTableAdmin.tsx | independent-source | A | difere | H | 76B0BF26C6767A0DFC502A49F4089AFC44ED55B5791AF2380FC08E5E7678B3C5 |
| components/agenda/AgendaDosColegas.tsx | requires-adaptation | R | difere | V | F80B42BC9215592AD02B5FB822DC885E625E781B66232CDF5AE003079A0D4E87 |
| components/agenda/AgendaInterativa.tsx | requires-adaptation | R | difere |  | 6E29EF06BECE928F79A7927D1C1A6B938665484E98A47FD5A489A6F2A063F1C8 |
| components/agenda/AgendasConectadas.tsx | independent-source | A | difere | N | 57F5EE46C37CFFDBA58BF60929BAA10387746FBAED941ADB77CA2C6E7A5745CF |
| components/agenda/AvatarDaPessoa.tsx | independent-source | A | difere |  | F2E6F2996CA6D9E113C332403123E7687F7726D5B75E42AF97BD675CFB615A7A |
| components/agenda/ClientePelaAgenda.tsx | requires-adaptation | R | difere | V | 85BA36E6CFD247A210ADAEEA6529E8DC412482F3E9BA04AA6C67EEA21051B983 |
| components/agenda/ConfiguracaoDoServico.tsx | requires-adaptation | R | difere | N | BBC1DDDA4E7CBC119EA4C122FB050DD78EED7813B71AC340B78C428D95E3D1DD |
| components/agenda/DetalheDoCompromisso.tsx | requires-adaptation | R | difere | N | 29214AB1A8D43261EB9DFA21CD65532FDF009B4917DDB8230819E3264D975CBE |
| components/agenda/DiasBloqueados.tsx | independent-source | A | difere | N | B942E21841AA7DD70E7C4CB5580480E24A605C1381F1DFD571C8B60F17D208E6 |
| components/agenda/EnderecoDaMarcacao.tsx | independent-source | A | difere | N | 7451D16384AF9652D931ACDE85E70B17D1623260D5AD81A12AE8D3EBCEA4DDD2 |
| components/agenda/EntradaDaAgenda.tsx | requires-adaptation | R | difere | H | B13F19F5008CB9DCC9780824C5920352358B84BFD283EA101E6DBC4C157569A5 |
| components/agenda/estados.tsx | requires-adaptation | R | difere |  | DB50989D6C6DFED739419D6267F4CE7AA0B66158FF2FCF680CD5199AF258209B |
| components/agenda/FiltroDePessoas.tsx | independent-source | A | difere |  | D968D92B6979D6DA8401AF1E8D6A09200C47E08D6E486B056C7F853AA67C3F87 |
| components/agenda/GradeDaAgenda.tsx | requires-adaptation | R | difere | N | E3449A862BC49A104441B59C59CA7BA835A68B6EDDFFE534A68EA413316136FF |
| components/agenda/HistoricoDaAgenda.tsx | requires-adaptation | R | difere |  | 4D9ED6300C5E3E313F740CB15457FB3AAE5C9E0323712B139243BEB6A92F1AF7 |
| components/agenda/MeetComAcessoAberto.tsx | requires-adaptation | R | difere | V | 7DB284D126B87F301B64498FA11C922B3FFC90F4BF42026A1A3613900CEBA2B4 |
| components/agenda/MeetDoCompromisso.tsx | independent-source | A | difere | N | 365C8A6B80932D766A039C22B34DC4262D1A590F2BCCAF2C95193A41BF783DA0 |
| components/agenda/PainelDeMarcacao.tsx | requires-adaptation | R | difere | N | 0372050331C37681647D51C5D53DA566ACB58F1AA5FF917162FFD559DBF2F479 |
| components/agenda/PrazosDePresenca.tsx | independent-source | A | difere | N | D7A89957CECD60B7174771E930299D1BD27919DC5700D0437EB140FC1D794C19 |
| components/agenda/ReservarServicoNaConversa.tsx | requires-adaptation | R | difere | N | 155162D5871803F48A5E525B4350EDFA6302226796EB169C7CF73221C7A8DD75 |
| components/agenda/ReservasColetivas.tsx | requires-adaptation | R | difere | H,N | 764209EB86158741981706EC013735684BD90AD9C2783C457F915BDCDCC78A86 |
| components/agenda/SincronizacaoDoCompromisso.tsx | requires-adaptation | R | difere | N | F49684EB277B2A5451086D0AF26CC395E698ED3EB6DC62EF837768B7A5CDEC13 |
| components/agenda/TituloDaAgenda.tsx | independent-source | A | difere | N | 92CDE1E880C3F5CDEFE130456CD58E9D7A2F2920B420262D7A0C775AEB96C3CC |
| components/agenda/VinculoDaMarcacao.tsx | requires-adaptation | R | difere | N | 8021452D43464AE02C7716305D3287CA58C9C1240B51B38A682FBA76ED00EAF8 |
| components/ai/AgentEditor.tsx | independent-source | A | difere | H | 6D3FD038CC037FC1E5854207E7F1DBB1704FEBFE6000962A13A7FE983CFA644F |
| components/ai/BudgetCard.tsx | requires-adaptation | R | difere | H | C956C709B4DC8F4D12B725A201F1D5B4472D28B53A39835A3B032A1AC40D4F3F |
| components/ai/ChaveDeConhecimento.tsx | requires-adaptation | R | difere | N | 6F7C59DE70C2FBF8D1DB525AD07D9DAC61D2C48A138C382B9E0606494D3CD8C8 |
| components/ai/CitationButton.tsx | independent-source | A | difere |  | 99579C0DDE67783498CD2C8CB8232F72BF989EA3FBE589A2803A3C303A162688 |
| components/ai/CitationsPanel.tsx | independent-source | A | difere |  | 4C3362CA6B7C4584C983D65CA92E90B6FC11A5B6F5D2CAE3254D671D2E36B464 |
| components/ai/EditarFaqDialog.tsx | independent-source | A | difere | N | E8FBD06246D906D4FF2901565EF41C2591612A668029E4D1F00AC1995271595F |
| components/ai/EvolutionGaps.tsx | requires-adaptation | R | difere |  | 42F5D6C79A6942AE6EC0D7D547052AD1F63E05A442CB6045E7F138A8F52CEA86 |
| components/ai/EvolutionTimeline.tsx | requires-adaptation | R | difere |  | C18506C185377E225BC69B474A791A55143391ACD80227BA45932B403C57C71C |
| components/ai/GuardrailsEditor.tsx | independent-source | A | difere |  | 4F662E5DD2DF3724828B08E8AF33F1883C3DAFB738CA0D307213CD2547C2ED47 |
| components/ai/KnowledgeSourceCard.tsx | requires-adaptation | R | difere | H | 00C6DC9D5AA51D46C2F3F2ED9870FFEB3F6BE41088F9761B267F125EEACB0A18 |
| components/ai/NovoMaterialDialog.tsx | independent-source | A | difere | N | 462F89942D909426BF9917F312BC081FC1C5166B724D396BD979843A1D27F2C9 |
| components/ai/SourceStatusBadge.tsx | requires-adaptation | R | difere | H | ACBEBBAF42C4ED7A764EF28AA362E761D2E7EB71D71C784354F3E40F77D010FC |
| components/ai/StatusDaBase.tsx | requires-adaptation | R | difere | H,N | 921F1F7BAA415A3C94E32E61604332BD55C237F01BEA480C0F3C7E3544C19BB5 |
| components/ai/SystemPromptEditor.tsx | independent-source | A | difere |  | 67266EFEAD5219ABAF67688F14B89D0B84C08552031BA3F124CEE71AAEA5B9B8 |
| components/ai/TrechosDoMaterialDialog.tsx | independent-source | A | difere | N | AB16337FC524F4E3F17FDA72FAF5E6D0A8A252AF2A8016E5D8657890E0D77DA9 |
| components/ai/UsageChart.tsx | independent-source | A | difere |  | 3DC9C5DAD3EB8AD17434E0993DE988116679EE5AC1AF407994CC6EDD5626E675 |
| components/ai/UsageFilters.tsx | independent-source | A | difere |  | 39988C775A62329D62015D528FBEBCCD661ED6C2DC9B28490E845DB1ED794EA5 |
| components/app/ConexaoCaidaBanner.tsx | requires-adaptation | R | difere | H | 9E32799DFD60EED28840EC3B4D8FEA18263C31B0B49AF6344DD4754B1A920FB4 |
| components/app/ImpersonateBanner.tsx | requires-adaptation | R | difere | N | 65F0EEBFE7CD3C039B8B581F54CC28E65C1A1FC505C7182A9221FD0773EFC1AB |
| components/auth/EntrarComGoogle.tsx | requires-adaptation | R | difere | V | CFCC8B057E5BB0E34FF23CE07C8F97CFB3715C6B63178712A28F1A923C4FC458 |
| components/auth/ForgotPasswordForm.tsx | requires-adaptation | R | difere | V | F17003005D545EF603DA2F0FCB5124A93140F31F71AB4107DA3A4342DA59C958 |
| components/auth/LoginForm.tsx | requires-adaptation | R | difere | V | C6AF77B784E4EE0BD6B727EF552D3FD56F2A21C01EB207121DFE6FBC110355F5 |
| components/auth/MfaEnrollGate.tsx | requires-adaptation | R | difere |  | 369B68D3C2C8F9E18E290860A38DA95B4282BCBBBE6F4B1DDA3CD56D353DB8E1 |
| components/auth/MfaEnrollModal.tsx | requires-adaptation | R | difere | V | E5101E5BC69BC0918F5DD28AF7EA76B18C33BCB5B9417C200DDE2C39D60216EA |
| components/auth/MfaForm.tsx | requires-adaptation | R | difere | V | 2E92CFEECDB17A44E22CBBC8681F527DA548A1E2CEDA71EF33216E7E5C71F6EA |
| components/auth/PasswordStrength.tsx | independent-source | A | difere |  | AD4F643CDA0BD9554C3081FB9A92A68B0047BE15C5DA58E8C5BAB9106DEDA879 |
| components/auth/RecoverOrganizationForm.tsx | requires-adaptation | R | difere | V | 07727E1CDB7F7DB063219F389964C5796CD8928FC3C7AD08690757AC6458816E |
| components/auth/RecoveryCodesPanel.tsx | requires-adaptation | R | difere |  | B11C48CDDE8F9044E68E066FD8B0238952F0FCDC479E9E0901772476FAD292D9 |
| components/auth/RecoveryForm.tsx | requires-adaptation | R | difere | V | B91E7DB2ABE2D5E25F48EE86C810A8EC353ED18119D7371664E1C151DDCAF862 |
| components/auth/ResetPasswordForm.tsx | requires-adaptation | R | difere | V | 7F9FB0CCC7EB985F1AEAE55C73FB8637C2E19850E1FD3FAD3CEB313603F3B6C3 |
| components/auth/SignupForm.tsx | requires-adaptation | R | difere | V | 93B67F174A8D08B9CC277BD891BDE58EA4B1C307B9F5AC8EBDB4195C4AC7F5F8 |
| components/auth/teto-da-espera.tsx | independent-source | A | difere |  | 70C92587AC55AD778955B9764CA1E0CF8C87490FF7198B5AF97A248D3DA02791 |
| components/auth/TOTPInput.tsx | independent-source | A | difere |  | 831929F58E174B38EAA8C2A73177492AB8E2A822AA0DBFF17ED7FC0E1730BAD2 |
| components/branding/CampoDeLogo.tsx | requires-adaptation | R | difere | N | 03B51CCFAC32F67C1AC0433C9644ED5D59553E62D2265F9C1E29F972E269215A |
| components/branding/CampoDoIconeDaAba.tsx | requires-adaptation | R | difere | N | CD2B36C1754BEA10E677EACE919894610EBF55DA2C249A24C67D67623388AA92 |
| components/branding/MarcaDoProduto.tsx | independent-source | A | difere |  | 8DEFE8D362D47BA578E0B840CB008EAB82DCA1EB72BEC42F76E87CDCBC7A758F |
| components/branding/TiraDeTons.tsx | independent-source | A | difere |  | 60F88C94F76A4A1C834DBC37B05191C8D72E92BA0BC818EBE88FC7B65EF85C3A |
| components/campanhas/EstadoDaCampanha.tsx | independent-source | A | difere |  | 577DF5D5BA289154AD7F0A50A05D1117B8EEA87411407A17DDA0636C04C8D3E1 |
| components/channels/AbrirConversaAposSalvar.tsx | requires-adaptation | R | difere | H | D16A2DFFCB87C454D18C2A5D4CEDA75050471A7844C5FFBC5F66487DE4BF39B7 |
| components/channels/PreviaDoModelo.tsx | independent-source | A | difere |  | 63160809C83BE0891F1A498F03F0983F4285EA49A80B12E4A5D31927019761EE |
| components/channels/SeletorDeCanalParaConversa.tsx | requires-adaptation | R | difere | H,N | F5D79C9BC863564C7CADA7831B3C82733BA11565075150136F1389A6CE92FBB6 |
| components/connections/AgendaDePausa.tsx | requires-adaptation | R | difere | N | 02D006704F56A5B40F39BFDF1E520AADFC937ABE36E7D261EA476D0F05CB34A1 |
| components/connections/AntiBanSheet.tsx | requires-adaptation | R | difere | H | 2034661AC85D3C5C01C9977A52AB0F51157F01EFF470037F62F189C11DCAD21D |
| components/connections/CanalGraphParceiroClient.tsx | requires-adaptation | R | difere | N | 623A22055B779CA9DE8B80CDEC85751F2ADCDA21697EFB7E1EB4CA8C5FBFC2D0 |
| components/connections/CanalOficialClient.tsx | requires-adaptation | R | difere | H | 690F234767818C6F962BF418C08223B1EB7EA1800BF0C9AD34F774B4EB36BD36 |
| components/connections/CanalParceiroClient.tsx | requires-adaptation | R | difere | N | 30AF324F5541C077173166C5145ECAB1E95C9BC35F8877805DACB6E6BD3C6DEA |
| components/connections/CanalVozClient.tsx | independent-source | A | difere | N | BB835EFF246E6C1DACCD090FB106DA005189EBA4C69218822B111549E1299857 |
| components/connections/ChannelAcervo.tsx | independent-source | A | difere | N | BDC86F70D193EBCB116E1F2355D5E7BDE3662D5D78D72165FF83EAAB8C5F5918 |
| components/connections/ChannelAiAccess.tsx | requires-adaptation | R | difere | H,N | B7F6692291967124A0AF2878CF43DB4280E03D0740C98E4FC8A91C909090A5F4 |
| components/connections/ChannelHistorico.tsx | independent-source | A | difere | N | 8F9FE7136A2BEE8D8D5B166183A5C89527FF00679390696AEB886DA9F34C840F |
| components/connections/ConexoesShell.tsx | requires-adaptation | R | difere |  | A04AD2A7FD086F0051DCD502269819B33CBACBCC59E364C490EFECFD954DD7E1 |
| components/connections/ConnectionHealthDot.tsx | independent-source | A | difere | H | D1782191E7591491444A02E40513F8353DDF034A988E5A47C3D59E4DE53669F5 |
| components/connections/ConnectionsClient.tsx | requires-adaptation | R | difere | H,N | 37ABFEB4C19117371015001541D944E12803618751462ACB7B726FABDB9C38DE |
| components/connections/GruposSheet.tsx | independent-source | A | difere | N | 486B3ED9EB50F8D4EB217AF702865DEA8F801F97C5EAF931FF6C784430B1F8D2 |
| components/connections/PairingOptions.tsx | requires-adaptation | R | difere | H,N | 571011C9B0015CE06C219AC48357BA92E5FADB9ADCCA7BFBE5D3841BDBFE3F20 |
| components/connections/ParaIntegrar.tsx | independent-source | A | difere |  | 79DABCAF0B502D97FFF1B297200354B534040846827A64B72EDE0C8F47E86444 |
| components/connections/PreviaDaDefinicao.tsx | independent-source | A | difere |  | 05E5F803902CF09D0264CB2EE3B7C141E96F089491DD11E46B2A5902C770875C |
| components/connections/RedesSociaisClient.tsx | requires-adaptation | R | difere | N | 9BF945AB53B4F41FE96D850439799909B6C51D4672DBE090CB51779BA41F6B4E |
| components/connections/RenomearConexao.tsx | independent-source | A | difere | N | 28C4507EE8480F8105CE2AB53E29CE44959EC0A8696BFB6ACDFD9E22362DA47F |
| components/connections/TelefoniaClient.tsx | requires-adaptation | R | difere | H,N | C21E6F5B6959FC965A851B4F8025E0AD78EC85D2DC5DCEEE7A85DD8329CAF340 |
| components/connections/TemplatesClient.tsx | independent-source | A | difere | H | 59B984688F5AD8F90074B3A313A4F0D22208900B35A85035C67F31693F66C135 |
| components/connections/TemplatesParceiroClient.tsx | independent-source | A | difere | N | 4AE3F59A327F3302E466D5BEC6DD508DEFD4CB355ABB7889B39A990A1D241C3B |
| components/contacts/AnonymizeDialog.tsx | requires-adaptation | R | difere | H | DA3BBACE9233E82142241AE7BC81FE42D52E9BBACB523793E0E4C20F9E8A1236 |
| components/contacts/BarraDeContatosEmLote.tsx | independent-source | A | difere | H | 984C6EF05B95DA03DEBDFFA727A7467F71913C9C5874572D0BECEF09A2C04E0B |
| components/contacts/CartaoDaCarteira.tsx | requires-adaptation | R | difere | H | 229DF9B700BE89368C4BE674097D46AE2825178F6929BB57C7DFA27FE350D14E |
| components/contacts/ContactsTable.tsx | requires-adaptation | R | difere | H,N | 4B738465BE159E11F973C6E0B93628203121B2FCBBE3DD440F278DA3CF5F09AA |
| components/contacts/CustomFieldsEditor.tsx | requires-adaptation | R | difere | H | A0A17ECA67632FB4DA826B57BEB57C0DBA60C1185C32537EF1FC6487094DED33 |
| components/contacts/EditContactDialog.tsx | requires-adaptation | R | difere | H,N | 6F10AA4E95FDCA7A2BA014B09FD618ABEEC407E1FD176805775816394FD3F816 |
| components/contacts/EtiquetasDoContato.tsx | requires-adaptation | R | difere | N | 9F1824D4A2E42884A13FAA483B7E147EB96AEB4EA612900C92CB14E809388482 |
| components/contacts/ImportContactsDialog.tsx | independent-source | A | difere | H | 97AD10453B5A437FE9473F46009478F4988050B093C6ADA5F8FD4699500725E4 |
| components/contacts/MergeDialog.tsx | requires-adaptation | R | difere | H,N | 1854F6149CA88CA4FE6A8B6647434D7EDA2560A564827A3A250C0ACE77FED444 |
| components/contacts/NewContactDialog.tsx | requires-adaptation | R | difere | H | 666EDD5AF80D60449DB17A496AF75399B78C0D9C769D5874DA519DA191833DC2 |
| components/contacts/PropostasDeDado.tsx | independent-source | A | difere | N | 2F53A93D67EA0EB08F12C8849E2B20626C1116FC40E7BD04AC34967A5FCFE7B8 |
| components/contacts/RoteirosDoContato.tsx | requires-adaptation | R | difere | H | B1601426F966E78FD7B0A8DBE56C18ED43FB13E56F51C189BE738BF1FCCCE324 |
| components/contacts/SyncPhoneContactsDialog.tsx | requires-adaptation | R | difere | H | D482B85802B4399BE9706FB66EB5B269F978301AF2B30E67689C4FD35B2BF787 |
| components/contacts/TimelineView.tsx | requires-adaptation | R | difere | H,N | 7239C0C442BAFF18E8F41CB9AC4DDCF85A4B57974F402BB30F5E29231A9A2A28 |
| components/contacts/UltimasCompras.tsx | independent-source | A | difere | H,N | A6AE9E082988D62A071A501B0CC216FB7E5E4DF54D4A7E718E963D0DD5F5A6F8 |
| components/extensions/ExtensionCatalog.tsx | requires-adaptation | R | difere |  | 12B495869E70271FA53A6F5ADE5DD2C796BCB19C8963B0984C09F71955B9C8C6 |
| components/extensions/ExtensionGuide.tsx | requires-adaptation | R | difere | N | 22D0CD92F4872A294CB83C705BA54FDCBB5719BD5C8D3EF542E4A4FD218DE5F0 |
| components/extensions/ExtensionOperations.tsx | requires-adaptation | R | difere |  | 44C9831177AEC15C5BCF9A6F68DA14767DB4F1BBEE77447BA3230B9A3A22A612 |
| components/extensions/ExtensionsManager.tsx | requires-adaptation | R | difere | N | 253B267E945209137A57FC99E0590D62FA672934AF264BBAFD490C6CC29185F1 |
| components/extensions/InstalledExtensionCard.tsx | requires-adaptation | R | difere |  | 9617B6B5672D587E1ACB3D8B154DA323AA6702CDA4C0B05C35FC751561C5714E |
| components/feedback/ApiErrorToast.tsx | independent-source | A | difere |  | 11A2AD2786BF42483715E07DD6471EB49D1E6560270B1EAFFE2352953E54EEE6 |
| components/feedback/SegmentError.tsx | requires-adaptation | R | difere | P | 22A4D9172304C5225C0B3891BBD82AB8F624CFE72AFC9C626B89207DA5D4FD4D |
| components/inbox/AcervoSearch.tsx | independent-source | A | difere | N | 7DACFF738143DFF35A21C0340162764A5FFEDCF5EDD310BE268F5B1F97F53261 |
| components/inbox/AnuncioCard.tsx | independent-source | A | difere |  | 30D73CF39084215F5C0743A8DB5864745D14B2AD8E5ED2FE04110D57D5B0FD67 |
| components/inbox/AnuncioDoContato.tsx | independent-source | A | difere | H | F56080448DEC7DAF6279273724BC60AFCB421D68E47614B7A4ABBC307F43958C |
| components/inbox/BarraDeAcoesEmLote.tsx | independent-source | A | difere | H | 3F550A5E0DCCB3B089A9A295D736D226701AC64E4CE67FAF62D9BDF32C9490ED |
| components/inbox/ChannelLogo.tsx | requires-adaptation | R | difere | H,T | 6CFDF4DF7035F593088BA355615651A58061977C601405CE2A16147559DEE27B |
| components/inbox/ChatThread.tsx | requires-adaptation | R | difere | H,N,T | 5F0BEE305773F8373BF5BE75E53161CA671212838E0AE195E87CC5BE2D0EE98C |
| components/inbox/Composer.tsx | requires-adaptation | R | difere | H,N | EA57E58283DDD911B97FA148897F4BC85BABC03FE86CAFABF310470AAF98C5CD |
| components/inbox/composer/AttachmentPreviewDialog.tsx | independent-source | A | difere |  | 3362F0FB439C466CBCDCD2E96D0F19FF56A6D07E6B201CC51D1D1F2D4C5F82D2 |
| components/inbox/composer/AttachMenu.tsx | independent-source | A | difere |  | 51AFFCF16C0AFA6052C4C3FCE86D25AE8B7E57BAD08CB66573DB9A75AA6DF6E2 |
| components/inbox/composer/AudioRecorder.tsx | independent-source | A | difere | H | 79875BE264A196FB1F17E6189B15AE39C1F9276241B426C4AD5315788BF9C89F |
| components/inbox/composer/BarraDeRecursos.tsx | requires-adaptation | R | difere |  | F8BA5F3D9A926FA129A660528817DCC273EB74D6F0EE19A4BE059939610E147B |
| components/inbox/composer/ContactPickerDialog.tsx | requires-adaptation | R | difere | H | BB640951D4C3BE873729F6BD8AA8D498F29A8E5F481D173B0E87B191F45700E9 |
| components/inbox/composer/DraftReplyButton.tsx | independent-source | A | difere | H | FD10FB48D5D48620A030E72FF473FF3B7B34A989B70FB3D6E727345FC8161081 |
| components/inbox/composer/EmojiButton.tsx | independent-source | A | difere |  | CEE87C790B89C0B81E75858DE8F8AED32D83B0578C374BFEF5E17C00AA72BBE7 |
| components/inbox/composer/MentionMenu.tsx | independent-source | A | difere |  | 2E50C10BFA422FB2A62BC03D86F87E7A223DC11DD86D66C273FEDE9D57A447A2 |
| components/inbox/composer/ReplyReviewPanel.tsx | independent-source | A | difere | H,N | 49D4985779BC6B1C5295C9EB00778E8051FAB22E1509B8AF46C7A64B79C30EF9 |
| components/inbox/composer/TemplateMenu.tsx | requires-adaptation | R | difere | H | 4ADC698CDE7E6ABACF55A16DF6DBA85890F9EDC46A286A28B59963B559556474 |
| components/inbox/ContactTagsEditor.tsx | requires-adaptation | R | difere | H,N | 4B3111F85D21D553F1690657748D63FD5ADE95795DF6DEC222C4D6C6A74FC6C2 |
| components/inbox/ConversationHeader.tsx | requires-adaptation | R | difere | H,T | 4F165036FD8C3FD98F830B622D0FB90428E5F62C4E6DDA946BA762EC1B85E255 |
| components/inbox/ConversationList.tsx | requires-adaptation | R | difere | H,N,T | 5C1797E7C3E4974ECDFD039E4F9D3143CBAF87BE327C8D3A09B182D0D4781C31 |
| components/inbox/ConversationListItem.tsx | requires-adaptation | R | difere | H,N,T | 95A12F80D3BC8F9F76F134CD5124D94ED4EEABEB6427D67D4C76219A79F7B878 |
| components/inbox/ConversationTagsEditor.tsx | requires-adaptation | R | difere | H,N | DCE21CBE6E3D1C66B1E7A05EE9EDB4297C3D5156B6470B6BB2382B0EE06B6675 |
| components/inbox/CRMSidePanel.tsx | requires-adaptation | R | difere | S,H,N,T | ADAA1C963C7C17F68544229D20A57A311738E3BE45C4E7B10A602B81CF03BC68 |
| components/inbox/EmptyPorFiltro.tsx | independent-source | A | difere |  | B2B4E5AE5FA1A6F41637EC5E88A1B61C161961624EC11BD1442C0F9EF0AF7DD3 |
| components/inbox/EncaminharDialog.tsx | requires-adaptation | R | difere | H,T | DEED69DD6E5F3F059805CF052813A83A729FFE6C0219F002DB6EAC7344A62E20 |
| components/inbox/FaixaDaCarteira.tsx | independent-source | A | difere | H | 160D6482071025DA21F55C943E1E3C145D09849613B7165B46F5FE2446703573 |
| components/inbox/FollowupDoContato.tsx | independent-source | A | difere | N | 3A30C70BCC7389828D64764A493EED4CAFFEBCDD62C2C48E241AEC7DDF716BBC |
| components/inbox/InboxFilters.tsx | requires-adaptation | R | difere | H | 3A413914B30F2DFD4992980A4C7EE003D62124279C57FA4CCE346A7225DB1CD3 |
| components/inbox/InboxKeyboardShortcuts.tsx | independent-source | A | difere |  | 3E6E0802ACF22BC52AF23A9137376CF1577F45303BE91CADAAE353CCECA937DE |
| components/inbox/InboxLayout.tsx | requires-adaptation | R | difere | H,V,T | D4E68F7FEA187110D3586F265509B99A255A18C1955AFF6EEECB0346DD4AD9F4 |
| components/inbox/JanelaFechadaAviso.tsx | requires-adaptation | R | difere | H,N | 97BBB2FE013D75913268FF2A3B7702E5B9ADF17518CCA299FCBA4F687E83D9B8 |
| components/inbox/JanelaSelo.tsx | requires-adaptation | R | difere |  | 80828CB8478773DDFCDBED2BFF6B5F64D8AFFC91F1F8270AF886DE5DB508E6AC |
| components/inbox/LeadEnrichment.tsx | independent-source | A | difere |  | F35A8DE3A6AF730ACAB872B15308726B094C876A19763E6CA82BE17B786D7BE5 |
| components/inbox/media/AudioPlayer.tsx | independent-source | A | difere | N,T | B86A5D3EDA081900D2D17D01A3C116E235DCF11CCA9EC2A2224B04EC03301BAB |
| components/inbox/media/ContactCard.tsx | independent-source | A | difere | N | B6BDCD3FA46885606AD5338386C1C9EB3600DF9C31C4EA7C75E55A628CFD532D |
| components/inbox/media/DocumentCard.tsx | independent-source | A | difere | N,T | 046A1E84A05C55FE283FC5252D18B8B97453502356F11874D7F0292943C8E2D6 |
| components/inbox/media/ImageMedia.tsx | independent-source | A | difere | N,T | 1206BA5B27397E6D7D9A1F1D821B5EFD92CB294F9F252B296508623D49FCE68C |
| components/inbox/media/LocationCard.tsx | independent-source | A | difere |  | 5FAC91D0A5D1021BB03749C2D1B84A4A5055F04D3852C5E3F9D65B29897668AE |
| components/inbox/media/MediaRenderer.tsx | independent-source | A | difere |  | F02DECD19AC6C21856229A36AF3F7729AC95EA81AB051B699ADF821F2F9E60D0 |
| components/inbox/media/MediaUnavailable.tsx | independent-source | A | difere |  | 1706F7FA3CEAC140F4D8E45106CAC0B17A66D0F75AB2DAF7EC5EC264D2294AC2 |
| components/inbox/media/StickerMedia.tsx | independent-source | A | difere | T | 4C6DB2FF9DE113EE9168EE387F7CCD532C786C7EF66BB5D19FAEA3A4949E275D |
| components/inbox/media/VideoMedia.tsx | independent-source | A | difere | T | 58D087519C278DE1A6A829429203D0D19126557661EF6A4EB30441FD41DB0664 |
| components/inbox/MessageBubble.tsx | requires-adaptation | R | difere | N | 9BCDA68999A6E319F343A8FD64BA8B266BEB255466514B4A0D97E09D56E0C7BB |
| components/inbox/NoteCard.tsx | independent-source | A | difere | N | FC93CF03946B276058DA97CFC3929A0CEA423D0EDE052C0CD2DF4AC48074E07B |
| components/inbox/NumeroForaDoAr.tsx | requires-adaptation | R | difere | H | 23D8A30B3892CB931DD5BCB2DDD1F28AF5A3A086852928E64C5E450341212823 |
| components/inbox/PainelIniciarConversa.tsx | requires-adaptation | R | difere | H,N | 3928640A18332E69652E40658B2F1BADBD8124F3EF34385DA6EAADFA82A43487 |
| components/inbox/ParticipantesDaConversa.tsx | requires-adaptation | R | difere | H,N | A81DB70D75B8055F45E4D83D5CF711F5DB7020F94058F1ADA8F4822A2F49CD83 |
| components/inbox/PassagemCard.tsx | requires-adaptation | R | difere |  | 9B06FF75D997AF387AD690C97F9076531A32D195343B7FA44CE929AD5899FACA |
| components/inbox/ReassignDialog.tsx | requires-adaptation | R | difere | H | EA539B92942498FC520D88546D3CAD3A7074FD7D76914E75255D212B5EE57F3A |
| components/inbox/RetentionNotice.tsx | independent-source | A | difere | H | 22F117097375794E1FFA89452C10AE3090DAD1D2DEBEE1A7368364DCA0E93126 |
| components/inbox/SeletorDeAtendente.tsx | independent-source | A | difere | H | A0C94896A168F6C2D3E2EE54A9183F6451BC4664D883D1F26B94F9BB65D6B83F |
| components/inbox/ShortcutsHelpDialog.tsx | independent-source | A | difere |  | E1F9927CC7A53A60BEB745B2013D1F0E1D3F0846A82CAD107B20458A073857A3 |
| components/inbox/SnoozeButton.tsx | independent-source | A | difere | H | FF6A3094645AF0CAEF6CD66C159DDF533F6241BB9AF7C4C4A43AF9ABF041FA62 |
| components/inbox/TarefasDaDemanda.tsx | requires-adaptation | R | difere | H | FAB88A98B1E0056FC3CAEBC12BC567643F116DAB1701DB0029029AC1EC418EAF |
| components/inbox/VideoCallButton.tsx | requires-adaptation | R | difere | H,N | AE43898EB2063D28F2019A8B9B2A41879145A421BC6750AD1DC22EF5AE258752 |
| components/kanban/AbrirConversaDoLead.tsx | independent-source | A | difere | N | 79FDDC5A2607AD717C956C34568557AD9E74FBD7BF528BF1D5FA28EF24610F37 |
| components/kanban/BulkActionBar.tsx | requires-adaptation | R | difere | H,N | 220B9BDD11838AEB1BAEC19BB87295F30C6809022EFDAEA08DBD78ED6173E75B |
| components/kanban/CalendarioDoFunil.tsx | requires-adaptation | R | difere | H | BA35B79A485A8265453EBA62405FC2D58689B61305703C13A0C35A6A51923A2F |
| components/kanban/CamposObrigatoriosDialog.tsx | requires-adaptation | R | difere | H | 1EBC0280DBDAF43447A845C36808A0DC0D8F1FBD073CF701DDB2895F4BCB6396 |
| components/kanban/ContatoDoNegocio.tsx | requires-adaptation | R | difere | H,N | 3FC90651B4C04FCB48E2E9286A17B1761A96A91E979247A34488CF9B784ABA21 |
| components/kanban/ContatoNoCard.tsx | independent-source | A | difere |  | B26009744E0E6A818F0F36E9F252F69989FAE89FAAF786525111AA6C282978C5 |
| components/kanban/ConversaNoDossie.tsx | requires-adaptation | R | difere |  | 1DA908DBB2359437720AD52EA148862B2C5474E83F7F9684C5545087C04F1F88 |
| components/kanban/ConversaSlot.tsx | independent-source | A | difere |  | 22F02D61D22D15187951CD1B15B348A287580277F75F837B24AA21AC52531829 |
| components/kanban/EcoDoValor.tsx | independent-source | A | difere |  | 866B97194A69BF28FA625A820294EB57BFC4ADD0183FFDADFC6703BCE34DF153 |
| components/kanban/EditLeadDialog.tsx | requires-adaptation | R | difere | H,N | 5F02F958B3AADC9862A507ADDF6DBE7C9A91BBE1AF9AA371C9D9C42EF5A5260A |
| components/kanban/EtapaNoDossie.tsx | independent-source | A | difere |  | A906CFA08465D13E664BCB81B770C0529D241AD154F325947200BBB11E89C2F0 |
| components/kanban/FileUploadCustomField.tsx | requires-adaptation | R | difere | N | 086460B068DE125C0A62FB57A228DF2A830C04FAA844B954A6CC3A50AD833346 |
| components/kanban/FilterBar.tsx | requires-adaptation | R | difere | H | 51E918FD6018D98196EFD1D0056B13DD79433AFD3DCD7780F60650C3A1708B85 |
| components/kanban/KanbanBoard.tsx | requires-adaptation | R | difere | H,D | 0196A5728BC85A0F0DCBC01981AB8D34059559F2D039990299C7D338EFFFE276 |
| components/kanban/KanbanCard.tsx | requires-adaptation | R | difere | D | 632C463DD328C1C1F60C235E082D54BDCD30E4D598C2C0FA8BA1E92A1EDD6C85 |
| components/kanban/KanbanCardActions.tsx | requires-adaptation | R | difere | H,N | 4AF042D07D198ADFF8866905C34440CBB4F2F49F265672DE9F38F65F09B4AFA9 |
| components/kanban/LeadDossier.tsx | requires-adaptation | R | difere | H | 9FDAA5EAECB06BE5CDA3EA652014E7F94EC282F854AD970FD073DEEA7153AE50 |
| components/kanban/LeadFieldsForm.tsx | requires-adaptation | R | difere | H,N | 839A372168F2E42B7352C57FCC93EC3B7F913F07D3C5D736BA80BC8C3F202AE7 |
| components/kanban/LeadTimeline.tsx | requires-adaptation | R | difere |  | F44141FF860D601EDF9DC105BB1A2160E0CC1039D53E6F9B8F333227975AEE36 |
| components/kanban/ListaDoFunil.tsx | requires-adaptation | R | difere | H | 4F224E220789B85A69106F561FB19D9CCB8718EE5FA0E7C301B142BF120329A4 |
| components/kanban/LoseLeadDialog.tsx | requires-adaptation | R | difere | S,H | 9885E6D00093CF0C53617D0102B1EFEA3FA9E136745577C48E043E7B17ECBBBF |
| components/kanban/MoveToOtherPipelineDialog.tsx | independent-source | A | difere | H,N | 3814F150999388D4D2120D0A6D3E0D1ACBA10AD79C3C3635673FA0A5C72535D7 |
| components/kanban/NewLeadDialog.tsx | requires-adaptation | R | difere | H | EDA2E48F02912F5643852A288F38FA7ACF84F99CFD3DB9F8BF257D01BBD354D4 |
| components/kanban/NextActionSlot.tsx | independent-source | A | difere | H | EE7C96FB368FD26B17FCACB79B27B0FD9C8DDD8FC4655D0346C566AE63373CDF |
| components/kanban/OwnerBadge.tsx | independent-source | A | difere |  | 661CBCF7EE3880158C3D195D158B8858A7A26BB9752B9E9842D67E88CCEABB7C |
| components/kanban/PropostasDoNegocio.tsx | independent-source | A | difere | H | 04852CA3B33AE3A3D4BEF3E9470293A9E6CA3E8875E28F2488EA4FFCDBE2C693 |
| components/kanban/ReactivationSlot.tsx | independent-source | A | difere | H | 7D20046A4DC9A92DDA0FE0A6BEEC46B629A603E739C35373175DD754DCE997EA |
| components/kanban/RetomarComoNovoNegocioDialog.tsx | independent-source | A | difere | N | 3611FDAF90F5E557500DBE0F7AAF88621849F2988C88721520868ECD8078668D |
| components/kanban/RevisaoDoDocumento.tsx | independent-source | A | difere | N | FD7DE2AC6FA8DE36FF4FC6D8301CE7078BD525A497F5E5FBF979CA3F17ABA232 |
| components/kanban/ScoreSlot.tsx | independent-source | A | difere |  | BFB317F3972E3E816D4C3ED69AAAD77E59098953C130883D03414D1D492151E7 |
| components/kanban/SecaoDoDossie.tsx | independent-source | A | difere |  | 97CC2BB8265DA896F6912B64DC89FE2AE50348217D9854918D81252B176761DE |
| components/kanban/SeletorDeContato.tsx | requires-adaptation | R | difere | H,N | 3B2580B2F17536C327F80D772574E4E70773187019B63C113007EED7ECF001A0 |
| components/kanban/StageColumn.tsx | requires-adaptation | R | difere | N,D | A6226670C3A009FE6391D1C2931498CDC3D62E4096B74447C28798A1B3339C8C |
| components/kanban/TarefasDoNegocio.tsx | requires-adaptation | R | difere | H,N | FBF6E4177C328C74096D9CE2DA332BF0142D8A4410A8B29A8344F1A56AB621E3 |
| components/kanban/TarefasNoCard.tsx | independent-source | A | difere |  | A7A3A27655A24AA654C2F0D197625974F5E2410BB0F953CAD1C430828DD7FB9B |
| components/modulos/FichasDoModulo.tsx | independent-source | A | difere | N | B27AFD4BCD36EF3106711979160D3E62D809A50F75318ABB57439F361B34C34E |
| components/modulos/ModulosManager.tsx | independent-source | A | difere | N | 26A4ABBAEA069DA57C370C8750E907D1E43AB6B64F78A983DE8C589A2603E865 |
| components/operacao/SeloDeAutoria.tsx | requires-adaptation | R | difere |  | 7C648A51CDB724D2765AE6345DABEBD621D91094AA7F52D93B40965C69C4B162 |
| components/prospecting/AuditoriaDoSite.tsx | independent-source | A | difere |  | 7F5B51697320E3E310F2D959001EC71AA318B3DBFE7F79083CC1755748821309 |
| components/recursos-opcionais/LinhaDoRecurso.tsx | requires-adaptation | O | - |  | AFD15AC3FBD0B62DAD1298316F0CCF978EFFE4F831B3A79CDDC9EA7D5E5CC2CB |
| components/shell/AlertsBell.tsx | requires-adaptation | R | difere | H | B8A3928B73108693B61423E4512A6DAFAEE9FA2C5CCA62239C11246096475E4A |
| components/shell/AvisoDePropostaEmDestaque.tsx | requires-adaptation | R | difere | H | 0AEF1D687B1649D1D5B7BD18679C30D1FEFB91D6860A788492420BE902C88C61 |
| components/shell/BarraDeProgressoNavegacao.tsx | independent-source | A | difere |  | FF7E77DB62BF124733156D6C3661EBFB8E9D084FE8FDE35A62FFBBEF70157475 |
| components/shell/BarraInferior.tsx | requires-adaptation | R | difere | H | AD05350C7BB5B5CAA1D465BC57A6BF9F01054F1B3F847DB579757ED62892C2B8 |
| components/shell/CommandPalette.tsx | requires-adaptation | R | difere | H | 61378899E77A308F90CE04EB87D403002765554D612E1E4A781DCDC4664CCF11 |
| components/shell/ContadorDaFila.tsx | requires-adaptation | R | difere | H | B2384CE0C10690682B9B1261CD8D32B1668BBED46B70148D13A9D5EF73056119 |
| components/shell/ContadorDeCasos.tsx | requires-adaptation | R | difere | H | A83FD1FE3B400325A73848135D566352D7855F1FA5DB430791FF13013B8EC952 |
| components/shell/FaixasDeCima.tsx | independent-source | A | difere |  | 815C5C45DC4F59F407516B1BA87CFE4F0FAD572FB12831E01715833185ED63CB |
| components/shell/MobileSidebar.tsx | requires-adaptation | R | difere |  | FE471A9897ED122D24972F32714CEF76799D3CD499DDA795D8A9B8A77B49F38D |
| components/shell/NavHub.tsx | requires-adaptation | O | - |  | 38EEF98B299D0399B779DD6207A73750BE479B230BA822B6B720B82DEC50AAA7 |
| components/shell/OrganizationTransitionProvider.tsx | requires-adaptation | R | difere | S | 5F7793EA6651AE8012CFBF680F35D4EF929B63B12CD24553DA4401214753DC7B |
| components/shell/SearchTrigger.tsx | requires-adaptation | R | difere |  | A3D775D5CADDB1C2854A80038371B4D2F188C1A14251AEFF0ABB50A423ACDE32 |
| components/shell/SeletorDeIdioma.tsx | requires-adaptation | R | difere | V | A3E5C924C192587799E2EA4DC5FAE19322E7DD99813F0F43118B06EB19D46E5B |
| components/shell/Sidebar.tsx | requires-adaptation | O | - | H,V | 6A60F45D7298A46227C8343BEB3E254BC7A86954763026705BFBE78BCFE9350F |
| components/shell/TenantSwitcher.tsx | requires-adaptation | R | difere | H,V | A14A7807EE99BB8AA5C0F4367EF54654EB3FCEFC281B31DFB66623041F1B451B |
| components/shell/TopBar.tsx | requires-adaptation | R | difere |  | AD82B5685E1EA89A80F32758115275D73D9EFD72FBA06F614E03E5460A9EA0C5 |
| components/shell/UserMenu.tsx | requires-adaptation | R | difere | H | D2A4324D7D879EEA351B24617D83E3065B1D5878AAAE988D13F9BF6A31CC2BD2 |
| components/shell/VersionFooter.tsx | independent-source | A | difere |  | A8CAE7DE301BFE3EEB4DC8E09C6363D5C47CB9EB4B7C0D498A895E26A887CBC4 |
| components/tags/ChipDeEtiqueta.tsx | requires-adaptation | R | difere |  | F4EBCE97321EE543B9DDDD65BA9E90C7F1DE0A7A557D8AF2BFF8D377646A5D45 |
| components/tags/CoresDasEtiquetas.tsx | requires-adaptation | R | difere | H,N | FCC4D4C61A2593B42035EBF9D16C2954F16EC6014CCC40D1B48170912E083900 |
| components/tags/DialogoDeNovaEtiqueta.tsx | requires-adaptation | R | difere | N | F982E440F81C1973AE9C7A16F3A866F47ED4B55BCE7222B293AEF5087461CFF6 |
| components/tags/PontoDaEtiqueta.tsx | requires-adaptation | R | difere |  | B0B153ED837B313FA9CCC10C41B6B04B69EF8CC9BAC8C557AB2E04B8B57B14DD |
| components/tags/SeletorDeCorDaEtiqueta.tsx | requires-adaptation | R | difere | H,N | D8C5F3C1B763219E6C591457AD2A139BD618E8651AD971D3CD0D1DC3E39BB9CF |
| components/team/InterfaceEditor.tsx | requires-adaptation | R | difere |  | 57342CC153D257A3E658F200625BB4AA252F5106E304C9552B30D3CFA5E4E0CE |
| components/team/MemberInterfaceDialog.tsx | requires-adaptation | R | difere | N | FBF63C16550A6CC80B4EF0DFD78172B62A11F1C86DE402EB1AFC948A678E91D7 |
| components/voice/ActiveCallPanel.tsx | requires-adaptation | R | difere | H,N | 697EEA0E053F37C3F02E30DFC977809C7D0AA0E3B2F0334603E5E1B8C1FA56D5 |
| components/voice/DialButton.tsx | requires-adaptation | R | difere |  | EAE58A0E073A1E2E09E808A2BD971B474CA505FB4313CEA18FAF7426C082D391 |
| components/voice/IncomingCallBanner.tsx | requires-adaptation | R | difere | H,N | BF78D67F7C584909B4C19C4C70C75EE2047E51DDD5039E1672F4357B46DA3A4F |
| components/voice/PainelDeChamadaDeVoz.tsx | independent-source | A | difere | N | AEF8E1365DBCC866F1F6D8D3C0024A370BCCDA79E1580F2B69A849EF4FFB0954 |
| components/voice/VoiceCallContext.tsx | requires-adaptation | R | difere |  | 995FAD6E9FB2D18A0A3D560CF37DB6D966411A7438D1ED37F4232839D736EEE1 |

### DESCONTINUAR (45)
| Caminho original | Status do inventario | Presenca | Bytes | Sinais | SHA256 origem |
| --- | --- | --- | --- | --- | --- |
| app/(public)/signup/page.tsx | not-copied-mixed-or-server-page | O | - | S | 6647EF81D1B1F33096C9F037DED2FD2C390467D8096A53A0E86FE8CAD0243395 |
| app/admin/(protected)/cobranca/_abas.tsx | client-page-reference | R | difere |  | F864D1993C4C8C2D5E32EA0608DE12BC3238C3A9B2450B6C598783C72E7710BA |
| app/admin/(protected)/cobranca/_conexao.tsx | client-page-reference | R | difere | N | A0F260C30769B4FA226D4F65CF1E931302F237CB6CB3C098D645ABCD1E0C0D82 |
| app/admin/(protected)/cobranca/_planos.tsx | client-page-reference | R | difere | N | 9CE95F3B5137ADA7EA4B67B77A1C56EE0CA036ECE8EBA53D0231B270063E6C92 |
| app/admin/(protected)/cobranca/_regua.tsx | client-page-reference | R | difere | N | 0433698464B8C26B037A71231E19BCA44E58B31CBFBB18132B1F9BEFEC64E592 |
| app/admin/(protected)/cobranca/_visao-geral.tsx | not-copied-mixed-or-server-page | O | - |  | 756996D08D679D38CFDB92D903D923825F47391F7F226613BF655DE1E552FCD6 |
| app/admin/(protected)/cobranca/page.tsx | not-copied-mixed-or-server-page | O | - | S | 01A80FC4D06C5AF330CCF5F756CFEBF6BBC44D72080DB18A461BDED57591AA99 |
| app/admin/(protected)/platform-admins/_client.tsx | client-page-reference | R | difere | H | 9A487DFE8AEBBCE48677A9EC6C542D43C70A6C28EB916C0FB572A76E2DFD0766 |
| app/admin/(protected)/platform-admins/page.tsx | not-copied-mixed-or-server-page | O | - |  | 68104E5BF1D93695309F71CBFC4B4D288AD4C946A9081464E2D6BC6041C441D8 |
| app/admin/(protected)/tenants/[id]/_client.tsx | client-page-reference | R | difere |  | 5C9E12AEB53E500E41D360712078AA3281008A70CF257CCB6FE7AF0FD7DA2BE0 |
| app/admin/(protected)/tenants/[id]/_tab-nav.tsx | client-page-reference | R | difere |  | DC8866F809E6C0DEEAC1E177E7F66832BB817AA4DC6B763F6F4CE10A2C93D9E0 |
| app/admin/(protected)/tenants/[id]/agent/_client.tsx | client-page-reference | R | difere |  | C9A0AD42C093FE02B87BAE274B2F060679FA4E8480D4293FB751B0803A2794C6 |
| app/admin/(protected)/tenants/[id]/agent/page.tsx | not-copied-mixed-or-server-page | O | - |  | 99FB66441AFCC4A4438AC20473551DDF37833C1A57D56A1B4F0659FDF56BF71B |
| app/admin/(protected)/tenants/[id]/health/_client.tsx | client-page-reference | R | difere |  | E32B64CFB9D33B730C621968154F4896BDA8ABE960AB8259FAB5FC59E073D851 |
| app/admin/(protected)/tenants/[id]/health/page.tsx | not-copied-mixed-or-server-page | O | - |  | 931C63BDE507FD743E60022F5A4C52BE2F052CBBFBF0D7F3CB674D216B43414C |
| app/admin/(protected)/tenants/[id]/layout.tsx | not-copied-mixed-or-server-page | O | - | S | 52F0FD7C6D89E836EBBEA80448101747ED32F61A972FE5099136135D98A0BD84 |
| app/admin/(protected)/tenants/[id]/page.tsx | not-copied-mixed-or-server-page | O | - | S | F8EC2C6698D7081242CBDEFA6123DD41A2944B9A29CCAABBB7FFCDF7AAC17FD2 |
| app/admin/(protected)/tenants/_client.tsx | client-page-reference | R | difere | H | BBA5124B37DB542F600BE4EA93697A76BCAFBC5583C071D2FA812082FBE2BCCA |
| app/admin/(protected)/tenants/new/_form.tsx | client-page-reference | R | difere |  | A46F1AEF2B5743F3E862F11D2E7143E1CF59894DC5811142B1C061A8226485AB |
| app/admin/(protected)/tenants/new/page.tsx | not-copied-mixed-or-server-page | O | - | S | DC1630F0308B8EA14866FFF3E9388306CB0D7CE37F772251C09987AFE215583E |
| app/admin/(protected)/tenants/page.tsx | not-copied-mixed-or-server-page | O | - |  | 8D20F093C5B6AFABB824AD9F4B599B90D8DF8CB2F342AD9E0F2E79B33552B553 |
| app/app/faturamento/_client.tsx | client-page-reference | R | difere | N | 51369C45053E34615757807D98B6A23FAB69536DCAF9755499FB42E8A5C318F2 |
| app/app/faturamento/_lancamentos.tsx | client-page-reference | R | difere |  | F6A49392F2831412940C75F23E31D8AC0447F9E046C283888F87EE7C9E4CC542 |
| app/app/faturamento/page.tsx | not-copied-mixed-or-server-page | O | - | S | F714949F93ECDA728FB08872C9C66E4A169B185F3EA031A7FD4F5FA0DCBFB61E |
| components/admin/cobranca/CopiarLinkDePagamento.tsx | independent-source | A | difere |  | C92493EBB18E3AEA360C55E0425820DCAA849E0FE2B9482933A51FB0EE762583 |
| components/admin/platform-admins/DBAOnlyNotice.tsx | independent-source | A | difere |  | 9D3BC49508E7740C89DEEBAE5AAC0315865F5C6892E8C3EDA4AEF1751DF059D9 |
| components/admin/platform-admins/PlatformAdminsTable.tsx | independent-source | A | difere | H | E8F04155E9D00D0715E01B6873B58F77BEE5B9E228F22FCD837E536DEEC3CC8A |
| components/admin/tenants/CardDeCobranca.tsx | requires-adaptation | R | difere | N | D0707C8C33CBD4B36491B11A7511719951E53F4424E96E2EDA6F41568FA5B831 |
| components/admin/tenants/DeleteTenantDialog.tsx | requires-adaptation | R | difere |  | C0B0D1A702EF8265F7E9BE060BC495FCD6D6E8516CA4967BE0CB95FE0D6F6CE5 |
| components/admin/tenants/EditTenantDialog.tsx | requires-adaptation | R | difere |  | 28D20CFAC7068ED4813D89A5681E107BDEA87478DDD380AB185F6C822FDA4EB2 |
| components/admin/tenants/HealthCard.tsx | requires-adaptation | R | difere | N | 360FA31EBFE59993954809DED15E6437B8C1179FC8A2145D54105A7E465DCC51 |
| components/admin/tenants/HealthGrid.tsx | requires-adaptation | R | difere | N | C737E38919F81463DE19BB93BABD559B4DC2A79446DD5D970722A8F7D53AB928 |
| components/admin/tenants/ReactivateDialog.tsx | independent-source | A | difere | H | D9804DFF927D9B256B6657AE05D974A74502B290FE0612E40F3AE652B2F2320B |
| components/admin/tenants/SuspendDialog.tsx | independent-source | A | difere | H | 40AE01AF634EB3CA2838BF1146FDE1E567DC9183045EF5AD791500120CF1F066 |
| components/admin/tenants/SuspendedBanner.tsx | independent-source | A | difere |  | 2210EB643E9B5C74B6789EC918D869F77F6DCDCCC4E714534FC780CB97BA476D |
| components/admin/tenants/TenantActions.tsx | requires-adaptation | R | difere |  | F2BE46186BDC9E2C236A33BC2755C7D476A396316FBA58C507870F08AB792871 |
| components/admin/tenants/TenantMembers.tsx | requires-adaptation | R | difere |  | 093CB4A9E0CF60A1D1615F556D9C1FEC731F7114301D3C433C1360610E5710EE |
| components/admin/tenants/TenantOverview.tsx | requires-adaptation | R | difere | S | 17EE6FBA4898CB09052CD69032C4261BD1C2E6C1F635E09E39B9C83B16B77AEF |
| components/admin/tenants/TenantRowActions.tsx | independent-source | A | difere | H | 10F1F85849B408873C70A386412DFAF5FC61F9A959FF1B43FCD6E01B804E50DA |
| components/admin/tenants/TenantsFilters.tsx | independent-source | A | difere | H | 7159CB5D0D3B3AC5D6CC466FABB66571C6BCBBCD04E71A0A466A48A825EE5749 |
| components/admin/tenants/TenantsTable.tsx | independent-source | A | difere | H | EFEEE3051CD303681B61B8699CEEF8B3B08C9557A01C8446101431B3677D79CE |
| components/cobranca/AcoesDaAssinatura.tsx | requires-adaptation | R | difere | N | 1592CD293F89DC2B8F22405A4890E72E2FBF0E720CE8F6B5971420CB25FCC4FB |
| components/cobranca/FaixaDaCobranca.tsx | independent-source | A | difere |  | 378DB624FB5C7F4A6D1BD94B256801CB403D9E4071FC233D1B5B66A9046C158B |
| components/cobranca/FaixaDoTesteGratis.tsx | independent-source | A | difere |  | D7A315F41621A2EB0E946FE5E0127D05D39A927DA6BEDE7032BEB2CB420EEF47 |
| components/cobranca/PainelDaAssinatura.tsx | requires-adaptation | O | - |  | C992B80D08B90F2331ACD3AA293BFA8D7EC26D1A5F94B482FB1A03BA22734BE7 |

### RECRIAR (195)
| Caminho original | Status do inventario | Presenca | Bytes | Sinais | SHA256 origem |
| --- | --- | --- | --- | --- | --- |
| app/(public)/layout.tsx | not-copied-mixed-or-server-page | O | - | S | D34742EECE874CC5ABC443175E1E8AD37597E446C8D34711693286CFB18ABB28 |
| app/(public)/login/continuar/page.tsx | not-copied-mixed-or-server-page | O | - | S | B4499574C029FE2E6E59C22A103D31CB805F0561C3B20555D554F42FB2252B0C |
| app/(public)/login/forgot/page.tsx | not-copied-mixed-or-server-page | O | - | S | 1B8F69E53B35130F5A6A889F434C782284F02DD11A025EE30807CBF2E41041E5 |
| app/(public)/login/mfa/page.tsx | not-copied-mixed-or-server-page | O | - | S | 0755B33A23F691D4398B4298551102349FA04441EEE18D6323D4BDAAD3EBB207 |
| app/(public)/login/page.tsx | not-copied-mixed-or-server-page | O | - | S | B893222F24ACA293F2E0068F1FA647FA7244854A92DCEF2987D50D90AD983F35 |
| app/(public)/login/recovery/page.tsx | not-copied-mixed-or-server-page | O | - | S | 355C209638199BE225E94353DD5865EB721DCD29C9F9BAE9BB1E71F47A555D95 |
| app/(public)/login/reset/page.tsx | not-copied-mixed-or-server-page | O | - | S | 0198C5058A6F07D3B36E566D99B0E5B02EF73282345517F8DDF352B1CFF71DB4 |
| app/403/page.tsx | not-copied-mixed-or-server-page | O | - | S | EDC669265C5BBC0445FA5F5BB94F4DB9A728F4E9AB8C6F5E9D2F615E14747D6D |
| app/500/page.tsx | not-copied-mixed-or-server-page | O | - | S | DCB7FE55C5A3D53C319C78C245D457042D7F9422294238A5067998E00638EAD2 |
| app/503/page.tsx | not-copied-mixed-or-server-page | O | - | S | 1EF3475BA873497AF07484B71F63F3286BA432E11106A22098320EB19300908B |
| app/account-suspended/page.tsx | not-copied-mixed-or-server-page | O | - | S,V,N | 03210A4BDA8ABE2BB2666736C980151E3C439DA635424ADB95FA570805B626D2 |
| app/acesso-revogado/page.tsx | not-copied-mixed-or-server-page | O | - | S,V | 06A9B3BAEA76BA1A801A2AFBBE3606C87A519C3AAFDA932BD34FCDB1D5D5DE94 |
| app/admin/(protected)/audit/[entryId]/page.tsx | not-copied-mixed-or-server-page | O | - |  | 2B9AEBAECB84AAF571078E546E0AA5FB29D42861C86451CFF61F148015011961 |
| app/admin/(protected)/audit/page.tsx | not-copied-mixed-or-server-page | O | - |  | BB8D523716F6C82657D5C0762883587BEDB445F7464B25D8A1DF31CB6644580F |
| app/admin/(protected)/cadastro/page.tsx | not-copied-mixed-or-server-page | O | - | S | DA8A6CB52E69AC61E071CBBD778DFEA92FAA322C9C9AACD1F9A0D6442AA01A57 |
| app/admin/(protected)/configuracao/page.tsx | not-copied-mixed-or-server-page | O | - |  | 48CCFE8B5C1B948EBEB31DEA7CE07CABD2BDD6D1896EC595CBC28CBDD2D36157 |
| app/admin/(protected)/dashboard/page.tsx | not-copied-mixed-or-server-page | O | - |  | AF8B0D33DBA3E621351EB900580EB510AA4B0A05F46D24180568CED4312DD06A |
| app/admin/(protected)/destinos-internos/page.tsx | not-copied-mixed-or-server-page | O | - |  | D331F842A10A9FDC7F4835D3512EA680629D035E814942355F1379F9EBC22C4F |
| app/admin/(protected)/email/page.tsx | not-copied-mixed-or-server-page | O | - | P | 2DEB32F73DF21DD0DFC36C0E2B69A88EDF2318DCF124AC554093B5566DB3EBE2 |
| app/admin/(protected)/extensoes/page.tsx | not-copied-mixed-or-server-page | O | - | S | 022DA43F4DE7DE92A0C42CF26C4F747576C2C136BE21ADC3CA51D50CF27F2FB6 |
| app/admin/(protected)/google/page.tsx | not-copied-mixed-or-server-page | O | - | S | 93129D62E18A2A577CA38385F833B5093775EBD0EE6A9C4ED0C0F86D5F6B9CBF |
| app/admin/(protected)/inbox/[conversationId]/page.tsx | not-copied-mixed-or-server-page | O | - |  | 352EE86CEB92FB4DF2EFD88B04FABC6740A6E857AF1B2AAAF83F65A5E8868548 |
| app/admin/(protected)/inbox/layout.tsx | not-copied-mixed-or-server-page | O | - |  | 551BC47C2EB2413D920EBC8488543D90BFA674B90EAA70433FCAD4E5385AB5FB |
| app/admin/(protected)/inbox/page.tsx | not-copied-mixed-or-server-page | O | - |  | A682919A104C6E6A1E869209602B7B2F5335CA88B061F428788B813C2F2B0558 |
| app/admin/(protected)/incidents/[id]/page.tsx | not-copied-mixed-or-server-page | O | - |  | 2ADB235FDC094AEE2E05496ED087F67FFB3E3E28EFB68A4D996AB76A6E46485A |
| app/admin/(protected)/incidents/page.tsx | not-copied-mixed-or-server-page | O | - |  | 66870113F119C179639C94601F57A22059BD2D9DDE1AA85C1D3E7F3D02E2F3AB |
| app/admin/(protected)/layout.tsx | not-copied-mixed-or-server-page | O | - | S,P | 98D9188F5960B6E09FD2FF359859152EBE8A978EFBEC64F83E724DD63A742B41 |
| app/admin/(protected)/lgpd/page.tsx | not-copied-mixed-or-server-page | O | - |  | EA2127CC4826D9851A979B86EBE86C5540E33181DB7E9D6F27F01E91444D2608 |
| app/admin/(protected)/lgpd/requests/[id]/page.tsx | not-copied-mixed-or-server-page | O | - |  | F5C46CC6853FE001F53F5356C0D4555E2DF21458B1CF59A6EFE34FC6422CE0AB |
| app/admin/(protected)/marca/_form.tsx | not-copied-mixed-or-server-page | O | - | V,N | 9272E30508E5A3E9FA1E38032E9F0F4444DC944004BDFBF79A553D8BA5FC80BA |
| app/admin/(protected)/marca/page.tsx | not-copied-mixed-or-server-page | O | - |  | 68F585A123EED9F4723905B192584853400195F1857BAB1985C72154262E2187 |
| app/admin/(protected)/meta/page.tsx | not-copied-mixed-or-server-page | O | - | S | A8F4A3DFC94443D89C079B830BA0ED3117702177AEB1DD935FDA784F6E01B8C5 |
| app/admin/(protected)/modulos/page.tsx | not-copied-mixed-or-server-page | O | - |  | 49B5E0718BC1EF44E2BA30A2624047CAEBB256CB966BB6915601F5207BA99F5E |
| app/admin/(protected)/page.tsx | not-copied-mixed-or-server-page | O | - |  | C530BC54DE08E7B8787F341D1B2F8D1FE3885A4D1DA3BAD1FFE6E3D18BFFBCCB |
| app/admin/(protected)/sistema/page.tsx | not-copied-mixed-or-server-page | O | - | S | FCD27E705E2C3AA31737A72190B2BF13AE2DDE136F682013E180D07B28205B48 |
| app/admin/(protected)/usage/page.tsx | not-copied-mixed-or-server-page | O | - |  | CF209BD77CB02677FE24F052E456220B137B8AC48B7C3D4463F5EC554206B94D |
| app/admin/(protected)/users/[id]/page.tsx | not-copied-mixed-or-server-page | O | - |  | 4BE5356CAE7FDCBEB2050025B8522CE4DCE3B8365C49179D2023E8F253B758FC |
| app/admin/(protected)/users/page.tsx | not-copied-mixed-or-server-page | O | - |  | E03ACB28CBE7335C51525DB5C7114BC21CFE26B0D6414C24406704F2A0C99094 |
| app/admin/forbidden/page.tsx | not-copied-mixed-or-server-page | O | - | S | 3C0F9FA216514ECAB83E08EE889F7FBA0B504F9F0C9E5FB0AA33E0A81402B09F |
| app/admin/layout.tsx | not-copied-mixed-or-server-page | O | - |  | 756D30AFDE4B7D924E57CBC3530879198B59DA4353A0E7691CDAB0DE14AAD953 |
| app/app/_components/EstiloDaMarcaDaOrganizacao.tsx | not-copied-mixed-or-server-page | O | - |  | D97C7D8CC0EE756540E9FF67F58565FA221E767FBA30F98D5C829A0128B70D76 |
| app/app/_components/EstiloDoTemaDaExtensao.tsx | not-copied-mixed-or-server-page | O | - |  | 868CC6EBCFBF291A80EA509E508668CBB5A2DCE918F4D742413FDA0EC00AE4B8 |
| app/app/activities/page.tsx | not-copied-mixed-or-server-page | O | - |  | C7BED6B742933EA90778A60A425DC40DDCBCE8A01089CD32A34A70C384BCEAC0 |
| app/app/ads/meta/page.tsx | not-copied-mixed-or-server-page | O | - | S | 58F4713DD53660DE724F6A62DB20D475B5965957D4C2080D47CACD768C0B2885 |
| app/app/agenda/avisos/page.tsx | not-copied-mixed-or-server-page | O | - |  | E105B13BCA468812DBD5C51642EEBB310F2A385C1C02AE0C5B8F4994843BFA45 |
| app/app/agenda/loading.tsx | not-copied-mixed-or-server-page | O | - |  | 193643D1BC856449254EE5F3CC7DECE438260F6EDF09FEB2FFAEA0D1A33C0DBC |
| app/app/agenda/page.tsx | not-copied-mixed-or-server-page | O | - | S,N | B077D496DFC1FA5C9BA616EF8AC15D3718A8D5C74BAC9AE598821973EAC2AC4D |
| app/app/ai/agents/[id]/page.tsx | not-copied-mixed-or-server-page | O | - | S,H | D658BE05CC104DB92E90AB5ECB211496E25740EE1F8832F3F8E3615DB65AA259 |
| app/app/ai/agents/new/page.tsx | not-copied-mixed-or-server-page | O | - | S,H | 54E450CEB3A171F90DAE5ED28C26DE1A98FF4C3A256785912F0D22BDF8DBD629 |
| app/app/ai/agents/page.tsx | not-copied-mixed-or-server-page | O | - | S,H | 13EC18D6EC560B445FA3F10D3E1615141860B559E986AB0DF94106E73544616D |
| app/app/ai/atendimento/[id]/page.tsx | not-copied-mixed-or-server-page | O | - | S | 248686EF0624717742C2ED813D64C08158B67755B359DE11EA6341174B736F40 |
| app/app/ai/atendimento/_components/ComoUsar.tsx | not-copied-mixed-or-server-page | O | - |  | F385EC1F6631E8E74CC992CC0A16AA2C06B3864B3429732BF5A387C2D81DCB66 |
| app/app/ai/atendimento/layout.tsx | not-copied-mixed-or-server-page | O | - | S | 3A691B079C4F114945276B6A9518AA444F34B0B3EBEC6C6538D36F5F1BE3A5FD |
| app/app/ai/atendimento/page.tsx | not-copied-mixed-or-server-page | O | - | S | B04CFBE2F4A204D3898B209FE0B2B715B78B57734BBC6B4CDB74D33962CA84A9 |
| app/app/ai/cases/avisos/page.tsx | not-copied-mixed-or-server-page | O | - |  | ABC48BCE47F8D2E6F66DA970B501E3D3D404B646C832224CE1AC12B1B86FA1EC |
| app/app/ai/cases/page.tsx | not-copied-mixed-or-server-page | O | - | N | 1CCB75C11CCFA45525B7A033F4B247D2675D6BC0BEBE4571303E67A8490FC8A7 |
| app/app/ai/credentials/page.tsx | not-copied-mixed-or-server-page | O | - | S,H | 9E238052689D0A3920DCEE1121DAAA11B94E9B5B917BFEB308D29C2543F13B03 |
| app/app/ai/evolution/page.tsx | not-copied-mixed-or-server-page | O | - |  | 11F361C2969CFC14E2209CF2BEFDCABF901744F96CE8E1A4EFC7A9AB0BF6227F |
| app/app/ai/followups/[id]/page.tsx | not-copied-mixed-or-server-page | O | - | S | 84BCA913C2C41D5C21009200FEFB98F68758F34A02DB1F12B5EE980D9A454FA7 |
| app/app/ai/followups/_components/FlowStatusBadge.tsx | not-copied-mixed-or-server-page | O | - |  | 26DD03CE3A8AD877BAF26F94488BDA244587FDC09AF2AEA32E231B861D0BBD54 |
| app/app/ai/followups/enrollments/[id]/page.tsx | not-copied-mixed-or-server-page | O | - |  | 86EB1C635EF61BE9BB58B4F3D9A85AE4E0026C354F1662394A7EF8259805EE32 |
| app/app/ai/followups/page.tsx | not-copied-mixed-or-server-page | O | - | S | B1810FCD73FB2FCBAD5720CAF95C4DD43F1E35DFC44CFB6FBD5C7DF9C158F082 |
| app/app/ai/inbox/page.tsx | not-copied-mixed-or-server-page | O | - | S | 37166338136F04F5A36093679D4B0DA52A030FC15505D43379E6FBC605F4E6C1 |
| app/app/ai/knowledge/sources/[id]/page.tsx | not-copied-mixed-or-server-page | O | - | S | 332AE37B92096FF20832358C8EDF6F70426F310313C9EE06E4D466F68D9D290F |
| app/app/ai/knowledge/sources/page.tsx | not-copied-mixed-or-server-page | O | - | S,H | 7C6BA79A2A41FA46EA3A33A38B15014736013F83DD71E9E468E10E712E957F89 |
| app/app/ai/layout.tsx | not-copied-mixed-or-server-page | O | - |  | E6CEE01FAAB09A2F0CD5629F9ECDB092083089C67BBF45FDBA65E386E7E337D2 |
| app/app/ai/memory/page.tsx | not-copied-mixed-or-server-page | O | - | S,H | 4CAA304FC2E0745F827270720A95A8C5BE134D2E0BB96F0631A127BC8F9AEF1C |
| app/app/ai/page.tsx | not-copied-mixed-or-server-page | O | - | S | 5E7304DE84C0D775B4E48CC3239F044E387B458CD790C17505EC084565A1C5A9 |
| app/app/ai/proposals/page.tsx | not-copied-mixed-or-server-page | O | - |  | 2D0B97CF39AFBEA5AC95C0B762A7A22AFD627F0413839F129E72524E0579FD4F |
| app/app/ai/providers/page.tsx | not-copied-mixed-or-server-page | O | - | N | 11F72030A1FF2E29E9EED6142B571FFEF433C4C2A639557F464908B3C63AF701 |
| app/app/ai/routers/[id]/page.tsx | not-copied-mixed-or-server-page | O | - | S,H | C3E6CC542643720D8D7A419CBF5C85984B5C2024902DF2D65179B87EA52F0EEE |
| app/app/ai/routers/page.tsx | not-copied-mixed-or-server-page | O | - | S,H | 8C2FC5AE3D71B4FA082DF4E164531B06232147BD5B562E6D9321A311EB021817 |
| app/app/ai/runs/page.tsx | not-copied-mixed-or-server-page | O | - |  | 4A1823C051A1F231FE301276167A1AA83C6F2F3E607CDEC4D7925732B3DF19B2 |
| app/app/ai/skills/page.tsx | not-copied-mixed-or-server-page | O | - | S,H,N | EC0897FECF690868A0AAF7CA4024AC4934DDF7252B45E34C705E67B312BB9323 |
| app/app/ai/usage/page.tsx | not-copied-mixed-or-server-page | O | - | S | EE919B34118FA901D8089D7F1FF41EA959E7E4762DBDD31C5B61DFD8B86FBC29 |
| app/app/analise/page.tsx | not-copied-mixed-or-server-page | O | - | S | E278E89C0361718EA864631C79586BEA245E28FE4091A1192FE2C655B7848844 |
| app/app/audit/loading.tsx | not-copied-mixed-or-server-page | O | - |  | D48C41CB949B481D701CD5FEE0E6032218AA4B33242A19161B367696E8D16C6C |
| app/app/audit/page.tsx | not-copied-mixed-or-server-page | O | - |  | D7B1D7D74862A07D870E7D1D2A6832092B5F562286C5EE4E8DF8EDB2B60933CD |
| app/app/calls/page.tsx | not-copied-mixed-or-server-page | O | - |  | A0D38EE5896E8EE8371431ECBD3BE75A2C61F8F27EF0A49952B063021B515037 |
| app/app/campaigns/[id]/edit/page.tsx | not-copied-mixed-or-server-page | O | - |  | F449C0D968CCBF8B4AAFD7863F0443B50AC87AA20ABBE8843F0E20E020EACB6C |
| app/app/campaigns/[id]/page.tsx | not-copied-mixed-or-server-page | O | - |  | BF83BDD41077F5E0B268FC167B448196B2F134AEEC935DCBF1CDC8DFDA22DC74 |
| app/app/campaigns/new/page.tsx | not-copied-mixed-or-server-page | O | - |  | DABEFBB693B06B30FFB5C715F240C65DA20F1DD58A651B84AD8FD34A9C92F6C0 |
| app/app/campaigns/page.tsx | not-copied-mixed-or-server-page | O | - |  | 14FE8EC2E57BD3E593B7A56B90C72A8EBC8737232CA8E719B5C2645298044EF1 |
| app/app/campaigns/settings/page.tsx | not-copied-mixed-or-server-page | O | - |  | 9EEAF0A5F6E6C5F957581AADB17489B2978480AD0BF2F5FF43BCA77BCA4E9DD9 |
| app/app/comandas/layout.tsx | not-copied-mixed-or-server-page | O | - | S | 13F30C8434610CDDACB5B2806E32782A8CDB35E887CB8325C1E5723424F44D90 |
| app/app/comandas/page.tsx | not-copied-mixed-or-server-page | O | - | S | 1D9B712FD582FE943296C93F89C0A42EC74F6EF51BC64022754AE6BE1948083D |
| app/app/companies/[id]/page.tsx | not-copied-mixed-or-server-page | O | - |  | 2CF8F32197FC5854E854FC38365C79156E18B37FD1D836DFA0781C5159D966DA |
| app/app/companies/layout.tsx | not-copied-mixed-or-server-page | O | - | S | DA4A1D1991A4B25282136077DF3370DFFDF444FB6CF4776F195C353697E33C7D |
| app/app/companies/page.tsx | not-copied-mixed-or-server-page | O | - |  | C598001097B23DD879D46043766D1A9D3E7F19582BC89E494727C547A6F1B016 |
| app/app/connections/page.tsx | not-copied-mixed-or-server-page | O | - |  | F31E9FEF9E29A33402BA5050FF3FB076C4F37FFEA667CD76C55C45A327CD1AF5 |
| app/app/contacts/[id]/page.tsx | not-copied-mixed-or-server-page | O | - | S | E2AF0796041E1C0EF10E82EFB061EA5D1E785D31BC927865C46841A587F83323 |
| app/app/contacts/loading.tsx | not-copied-mixed-or-server-page | O | - |  | 422AA8FA1CE054F2F8122424CF2F22FDED1FDEA91FC154396AEA0A5323486E68 |
| app/app/contacts/page.tsx | not-copied-mixed-or-server-page | O | - |  | 04FB230605DDFC9C266EF1E1EEA3671730277F7DF8418131F42ACDDDE6F78EF5 |
| app/app/crm/page.tsx | not-copied-mixed-or-server-page | O | - | S | F83A6BCD3F127CB6420705C396C6C7B775B14818F22009AADD190708E2953F97 |
| app/app/extensions/[id]/page.tsx | not-copied-mixed-or-server-page | O | - |  | 789AF16A5080ACCF9AE2024523D6F8C117EC4F1AEA2F098AF8CDFB56F0F73750 |
| app/app/extensions/page.tsx | not-copied-mixed-or-server-page | O | - |  | 7418229B2DE31CBE947A004CEE9542D9DDADC63B3233DA010FE348463E204EC2 |
| app/app/honorarios/page.tsx | not-copied-mixed-or-server-page | O | - |  | E7FDE8FF29FE984A5BB5033737E211FBC805502D0C994031380EF6D4F17F88CD |
| app/app/imports/[id]/page.tsx | not-copied-mixed-or-server-page | O | - |  | 618662602D3998D05086438A7C8FF82DDC7F5AC104F6147D3C33AFF932693923 |
| app/app/imports/layout.tsx | not-copied-mixed-or-server-page | O | - |  | 8F6E6ABC1154C25D4CF2C28EED79A1B98325DF38EDE6F21FA5CCD12034800905 |
| app/app/imports/page.tsx | not-copied-mixed-or-server-page | O | - |  | 03D700DFFD63F00E8A365595A635CB05EBD77F73F2DC748BF5D5495B3ACAA988 |
| app/app/inbox/[id]/page.tsx | not-copied-mixed-or-server-page | O | - |  | F24FDC430CA575E564B52578CDFD49BCAD4A08117D54C24EB592EEE13480B08A |
| app/app/inbox/loading.tsx | not-copied-mixed-or-server-page | O | - |  | 10EEA57FF91115C7BAD79AABF91ACF88C68EDC60D6D2309201E17B1461A315AB |
| app/app/inbox/page.tsx | not-copied-mixed-or-server-page | O | - | S | B5733A97F78F2BF205C7C5ECD5AA35D3E9B098981F93173FF69CC699F349C5B7 |
| app/app/integracao-dados/[id]/page.tsx | not-copied-mixed-or-server-page | O | - | S | 8CC7C73CF4479E173CA7A11BDEFCD7FA3FC324B70CCB1A66077A5C2D63ECEC63 |
| app/app/integracao-dados/layout.tsx | not-copied-mixed-or-server-page | O | - | S | 0EB5E473EB963AF2246A1FD2FB6925FAFF1CF049C97C58750685218F1E664178 |
| app/app/integracao-dados/page.tsx | not-copied-mixed-or-server-page | O | - | S | 5764A6B986A427AC5543244961B35385A2CE2316C8A4A1182C487CEF3E969CB4 |
| app/app/integrations/nuvemshop/page.tsx | not-copied-mixed-or-server-page | O | - | S,N,P | 27A5C4C5FBD9382820B39AABB29A1757C3E15272F2ABF181FCB7386339DDC7A7 |
| app/app/kanban/loading.tsx | not-copied-mixed-or-server-page | O | - |  | FF1655F931A3F90BFDF49B63BD91DA210E0D7C87A54C8B7B9A3418575BAE949A |
| app/app/kanban/page.tsx | not-copied-mixed-or-server-page | O | - | S | 1568B64AA53970801102F2D94177A2D4BEF293730B033AE85B91925AC15EA8DB |
| app/app/layout.tsx | not-copied-mixed-or-server-page | O | - | S,H,N | 23729A50E2ECF600195C34B4146B5D9EABA331A44D5343006F4D06CE4E666F4D |
| app/app/leads/[id]/page.tsx | not-copied-mixed-or-server-page | O | - | S | 3F7C8910978C92CD59E038712D54B0E1A28D90A6DA8A7B7DE1F51844571AB037 |
| app/app/lgpd/requests/[id]/page.tsx | not-copied-mixed-or-server-page | O | - |  | 63284C06CF14D74267663AAE6D3175B633F90965C46096D57F54DE007B5FDF9D |
| app/app/lgpd/requests/page.tsx | not-copied-mixed-or-server-page | O | - |  | C48D749C983E6E5371502EE11D5747B77C4BBBC6FB35E0F781FA199DEBE39AEA |
| app/app/loading.tsx | not-copied-mixed-or-server-page | O | - |  | 7B8E2BEF9CBFBEA1C7DA6E8645F25918DEEFBBDB03B5FF9C61C32AE087543840 |
| app/app/metrics/page.tsx | not-copied-mixed-or-server-page | O | - |  | E790519C11F72440AEA629A1C6E9A68014188C4F5D67B770C93F8C2B929C8E60 |
| app/app/page.tsx | not-copied-mixed-or-server-page | O | - |  | BF4403EA9FE922BA7F4503E838F8E3B027543B64A08651F919A13523E1895010 |
| app/app/people/[id]/page.tsx | not-copied-mixed-or-server-page | O | - |  | 32F3A39EAB0AD166CEBFBC7194475A185F8E1316AE7F8578E85EBF99A14A5B64 |
| app/app/people/layout.tsx | not-copied-mixed-or-server-page | O | - |  | 8F6E6ABC1154C25D4CF2C28EED79A1B98325DF38EDE6F21FA5CCD12034800905 |
| app/app/people/page.tsx | not-copied-mixed-or-server-page | O | - |  | E67F29A94DEE2B9337BC356C0DF47BDD001994A14EF85FDE68068B54D2F54765 |
| app/app/pipelines/[id]/page.tsx | not-copied-mixed-or-server-page | O | - | S | 3270C7E2630F225B7C4D7AA47C82575EE39A15A586F4B5B5143492106A842DF4 |
| app/app/products/page.tsx | not-copied-mixed-or-server-page | O | - | S,T | F4BF3A2EFCA1C0FD5A605550B3FC9A757AE120D7551B00C0C3D7C65C00E90858 |
| app/app/proposals/[id]/page.tsx | not-copied-mixed-or-server-page | O | - |  | 6BA9EFDC616FD8D0B4162B6191085C603D04C80B220A927BCF97D88646CE92F1 |
| app/app/proposals/layout.tsx | not-copied-mixed-or-server-page | O | - | S | 9AFBFB07F155AA6923342247C38304F64859F189A41EAD9DF4027FC857BE6BBB |
| app/app/proposals/novo/page.tsx | not-copied-mixed-or-server-page | O | - | S | 1E6700CFF5BDE344BCA554E5FFCE9CAF4D870286A5286C5A06BE769A1A6E88A9 |
| app/app/proposals/page.tsx | not-copied-mixed-or-server-page | O | - |  | 430AB0EF88A77463A5653DE5EA45038043D893649A6F17AC0A820E9AC69BBF9B |
| app/app/prospecting/page.tsx | not-copied-mixed-or-server-page | O | - |  | C7459673FA7E8F3F4B2215BC3C86656479B912B11111974335E6525870801F1C |
| app/app/radar/page.tsx | not-copied-mixed-or-server-page | O | - |  | 3988DFE3CE972D52721B5BD3AD9F01F168B99C116BAE633E4232AA4B35D3272B |
| app/app/settings/api-tokens/page.tsx | not-copied-mixed-or-server-page | O | - |  | 4D8137116BCC124F70AF6962C8CE1D80237CDA9DFA7CAB4C2656791A3B2E8510 |
| app/app/settings/aplicativo/page.tsx | not-copied-mixed-or-server-page | O | - |  | 18B3BB36E1BA6DF3D50EDE4D96369C9F5862E8FB98F8CB3F4243DE10D28B462B |
| app/app/settings/atendimento/page.tsx | not-copied-mixed-or-server-page | O | - | S,N | AC999A826D740368530EF8BA79DE4FE417439C4EB62D3712C71A545A4F12B863 |
| app/app/settings/atualizacao/page.tsx | not-copied-mixed-or-server-page | O | - | N | 09C8C320601A1ED7D6879B647FB85A912157A3FE3B5DDB7016330F6AD63CB3C4 |
| app/app/settings/automacoes/page.tsx | not-copied-mixed-or-server-page | O | - | S | 7491C1FD45B849830E72DD83BE8E0EC07E135351E90C8EE615383F918C059333 |
| app/app/settings/billing/page.tsx | not-copied-mixed-or-server-page | O | - | S | 8641444F924602296BD49E0F3C733D5F2989AEE677BD53829B08DE5BCEE10755 |
| app/app/settings/canal-oficial/page.tsx | not-copied-mixed-or-server-page | O | - |  | DDFA6D287920F135D2D4922BBE735DCE1B8E968ED5510A913CBFA42469141536 |
| app/app/settings/conversoes/_diagnostico.tsx | not-copied-mixed-or-server-page | O | - |  | 69323528926C3162B3AB033B3D2EE97E14ED1CD5FC623F578DF739CB1A2C5743 |
| app/app/settings/conversoes/_historico.tsx | not-copied-mixed-or-server-page | O | - |  | 5FA2CEDC1702EDD7542A1C71A01C9E9AEF8C1DF6CAE7A69B60A9AF0E613A0955 |
| app/app/settings/conversoes/_historicoCliques.tsx | not-copied-mixed-or-server-page | O | - |  | 28DFEB78AAC50AA4D2891D601E18E7BE43B8C27661595D56F218334B8276D738 |
| app/app/settings/conversoes/_linkDoNegocio.tsx | not-copied-mixed-or-server-page | O | - |  | A3224CCF3F9689D19233513DA851FB7E1CC903F78B655AB491DD81470C1B2568 |
| app/app/settings/conversoes/page.tsx | not-copied-mixed-or-server-page | O | - | S | 66F0521B0389DD477085EFDACE3F8C3293EBAFC39072C9D842DC0290D52937FA |
| app/app/settings/marca/page.tsx | not-copied-mixed-or-server-page | O | - | S | C6173503DD5E503D6C561EE0559EF1E5C633646E04229BEB83BD4399083D264A |
| app/app/settings/meta-ads/page.tsx | not-copied-mixed-or-server-page | O | - | S | A2A9A88FA1CCADB634B77183BFF1DBE3214FB8A0060E0BDE9401802DD5F2D546 |
| app/app/settings/metas/page.tsx | not-copied-mixed-or-server-page | O | - | S | 0848FA5A45D6E2D8731AC0B882EE81F368CBA195B62244E1174508DD7DD680DB |
| app/app/settings/notifications/_tela-bloqueada.tsx | not-copied-mixed-or-server-page | O | - | S | 8628C63F8DAAC9315020ED34DFBC346195AF7506F9B7C2C897A6F698EF92190E |
| app/app/settings/notifications/page.tsx | not-copied-mixed-or-server-page | O | - | N | B2026E290E33997DFF49D6F8563572DF0DE59C62DB0E58D9426F3CDCE01A9694 |
| app/app/settings/page.tsx | not-copied-mixed-or-server-page | O | - | S | 859839FBC8FEF514AA74C592BC09A08B8018640242AB0D9F100D2BD18094FEB9 |
| app/app/settings/profile/page.tsx | not-copied-mixed-or-server-page | O | - |  | 57B99E899361040B8A925C6955D285B513C9CA6423A2C19A8A2818FB00427692 |
| app/app/settings/recursos/page.tsx | not-copied-mixed-or-server-page | O | - | S | DE22A99175CC097F0C2882917065D5B450D960CD38FAC7B3EEEABC8F338CC8EE |
| app/app/settings/security/page.tsx | not-copied-mixed-or-server-page | O | - | S | 49D147C59373A26E6BB9706F3C2435C0F2ED68510D55DA3A0DF8820536DBB14C |
| app/app/settings/servidor-mcp-externo/page.tsx | not-copied-mixed-or-server-page | O | - |  | 69FC29CEE4215B973EF7CE3C844414B4AB29BCC9F40F4DC5628A5DEA1CB25505 |
| app/app/settings/tags/page.tsx | not-copied-mixed-or-server-page | O | - | S | 7F008819C1F5C807A6A6BCAFC79109C83CB1A2C1382EEC0B34C47C5EE9680C85 |
| app/app/settings/templates/page.tsx | not-copied-mixed-or-server-page | O | - |  | 5E6E55ADD40CF6405EE45B918FB25EBEA63EDB407575E5CEF9CE729E18B6CC0F |
| app/app/settings/tenant/agenda/page.tsx | not-copied-mixed-or-server-page | O | - | S | 4CF2A7A40586C58F32FC8C89FEDA696DEE029243654675B42E3FC944DD3AFE0E |
| app/app/settings/tenant/financeiro/page.tsx | not-copied-mixed-or-server-page | O | - | S | 2A5E713B3F18D9DA6C1143945DE9337AE43A66BA7C2FC17A14A027D0B606640D |
| app/app/settings/tenant/page.tsx | not-copied-mixed-or-server-page | O | - | S | 90D51EA984E20CC3EA7577CFF3282DD06B53305D84165347E026A2F96207B94E |
| app/app/settings/tenant/pipelines/page.tsx | not-copied-mixed-or-server-page | O | - | S | C13235910E52BD23291F7EF63F354EEB6ECC691B255B2517FF94C5BB08FC7FE4 |
| app/app/settings/tenant/proposals/layout.tsx | not-copied-mixed-or-server-page | O | - | S | DE2236887E58AF33E3804DB8E8688AEF76A8427F26EF7F5FED917E5F7B137484 |
| app/app/settings/tenant/proposals/modelos/[slug]/page.tsx | not-copied-mixed-or-server-page | O | - |  | 03601DF5A8F29E751EDD0D7D751ED161D277757002A0BCC2C27F81A9B316B6BB |
| app/app/settings/tenant/proposals/modelos/page.tsx | not-copied-mixed-or-server-page | O | - |  | 2591D24009FFA25E2A4B300FBED3693225DBE10607B25ECADFDBC8F34B3ABCB6 |
| app/app/settings/tenant/proposals/page.tsx | not-copied-mixed-or-server-page | O | - |  | D169D86407B58FBC0CAE377367D3DFE6F85AC34D2F5E6C7F04D74AEE09B777F2 |
| app/app/settings/tenant/whatsapp/page.tsx | not-copied-mixed-or-server-page | O | - |  | 9FE07B9846FC87CEE93E441C89EDE1F725382E0BAA6116D488CA942E28C1E6D9 |
| app/app/settings/voip-trunk/page.tsx | not-copied-mixed-or-server-page | O | - | S | F3CFD5348654D95214BE94C67B53BAFF22CA7D8E11503D794E066E1305C33901 |
| app/app/tasks/page.tsx | not-copied-mixed-or-server-page | O | - |  | 119B8969DE31E46D06DFED560308F1665C8F2FA6B70FEBB3D51F4F9C663A4051 |
| app/app/tasks/planos/page.tsx | not-copied-mixed-or-server-page | O | - |  | 61D8F0075E6FB3186F4E52B66FEA5E54EE5855AA9C928A5FAB53DE3BBE11CA02 |
| app/app/team/invite/page.tsx | not-copied-mixed-or-server-page | O | - |  | BFD868717B6559F10D65B79378D7D30058A565A088C471DC50390A5E0BD9F926 |
| app/app/team/page.tsx | not-copied-mixed-or-server-page | O | - | N | D6ACD7C5F61A5FD9F575A010CCAD483A62494D2BEADD6CD2F6089F118AEFBB0D |
| app/app/templates/page.tsx | not-copied-mixed-or-server-page | O | - |  | 928C65C51DBEBA8DD846B9F180FCC2EB851AC871A4823594FB1999C0FD015F86 |
| app/app/webhooks/_components/SourceDetail.tsx | not-copied-mixed-or-server-page | O | - | H,N | 79DC5D7C271BE41C16E8750D7980E6CAA2AAF8C3A44ABED5689042D1803C06CF |
| app/app/webhooks/automacoes/[id]/page.tsx | not-copied-mixed-or-server-page | O | - | N | B414C6B1831F1F4FE14DBE9634048D4DEB542F945D77343E7D795128EF30D701 |
| app/app/webhooks/page.tsx | not-copied-mixed-or-server-page | O | - |  | 113532A109A043DC26015D4CFEAE6732065042C917FBAC55C1EDB904C062ADBE |
| app/design/layout.tsx | not-copied-mixed-or-server-page | O | - |  | E7EB91E5A909092967E9E6691E9EF1A20B0E45A6CB94FD28B76B0EE25240E058 |
| app/get-started/page.tsx | not-copied-mixed-or-server-page | O | - | S | 4C9DC73639219843D9096A7AA69990F3A0C89DD39E586E10B9A901A6C82BAB15 |
| app/icon.tsx | not-copied-mixed-or-server-page | O | - | S | 80428CD651D8016AA22D90D694C539E94D46E626079AA4FACBC9128C7C30F435 |
| app/layout.tsx | not-copied-mixed-or-server-page | A | difere | S | 1EEC15B85C413D551D83EF55EAE62E4195544AD92F928F32EC0DC8FF43CA630C |
| app/legal/layout.tsx | not-copied-mixed-or-server-page | O | - | S | B9B3915017EFE767DE8001FCD692887F060A8881ED5819AF4F8C48BBF2ADE142 |
| app/legal/privacy/page.tsx | not-copied-mixed-or-server-page | O | - | S | F0DA8CDDE231609769E659E0419DB8A3CE967AB3BA9D51FA24B25A578531D353 |
| app/legal/terms/page.tsx | not-copied-mixed-or-server-page | O | - | S | 5F0AFBF045871A387E521ED3F8B61918A7BF75CA81CB87CE87334024B080F6FF |
| app/not-found.tsx | not-copied-mixed-or-server-page | O | - | S | 57ECCE036E6567B9DDDEBC74B9C7DC040052EC6F50A7550D7ADF5378BB0821BB |
| app/onboarding/_components/JaEstaPronto.tsx | not-copied-mixed-or-server-page | O | - |  | 243875DF13CAF7402D3F84A3CC9DB31FA40FB311B222C9CC0D00A74D3985166F |
| app/onboarding/connect-nuvemshop/_client.tsx | not-copied-mixed-or-server-page | O | - | V | 2F31D1460AED84FC4FB108AE3767035443C95453E40949DA815DA7B51BB2CD8D |
| app/onboarding/connect-nuvemshop/page.tsx | not-copied-mixed-or-server-page | O | - |  | 31965B3ED34422B75FF27B7CC1545106E01B6A7A389798EF45DCA038DCE637E0 |
| app/onboarding/connect-whatsapp/page.tsx | not-copied-mixed-or-server-page | O | - | P | 3EB70BB45A3FF5BBF2D3860310EE51FF20C60A02303F8DB3E610143E52E28663 |
| app/onboarding/done/page.tsx | not-copied-mixed-or-server-page | O | - | S,V | C084D7AEEF5FF9CA30A0F6AFB63531C8CB7BD8775F1F4D68C1BC3011828A2B43 |
| app/onboarding/funil/page.tsx | not-copied-mixed-or-server-page | O | - | V | 708E70276E517AA195635393E4203FBFB1641546A83C59EB959DE42A5C47ED51 |
| app/onboarding/invite-team/page.tsx | not-copied-mixed-or-server-page | O | - | P | B70B36A04181189C116E89EEF1D52C30842447F7B38D1B310273407E3B39152D |
| app/onboarding/layout.tsx | not-copied-mixed-or-server-page | O | - | V | DC15A00FE8CD81E2748BEA57BF8D010DB5BD5518B6DA7E3544C4C770349A5FB8 |
| app/onboarding/page.tsx | not-copied-mixed-or-server-page | O | - | V | B5F82E90E6FC4C8D98AB19AF507B1C40EF25939FDEAFA902B48C18F4D5859694 |
| app/onboarding/setup-ai/page.tsx | not-copied-mixed-or-server-page | O | - | S | DB1B6259A2CB6CB3E006F9429C972BBA0DF5B561B43728BAE6A0C2C85302C37E |
| app/onboarding/testar/page.tsx | not-copied-mixed-or-server-page | O | - | S | AEF89ECCB5E1D5FA399493B07753F1CDF1A0EDA00C107CE2CDBA047FFE989FB8 |
| app/onboarding/welcome/page.tsx | not-copied-mixed-or-server-page | O | - | S | E507FA252F11535CADF8D1D6135CCA6A998BBA6677BE478CD014271695287C21 |
| app/page.tsx | not-copied-mixed-or-server-page | A | difere | S | 9DA7D7C87235EB7BE7209DA4FF5E251E838D58803B6911A80BA74FA71D3493E4 |
| app/providers.tsx | not-copied-mixed-or-server-page | O | - |  | B8D0C1EF07F0132699246B56B011939F3EB0B92DF595F59B58488985F8F76994 |
| app/public-env-script.tsx | not-copied-mixed-or-server-page | O | - | S | 63FD98B6D6E6B470C98F976296B5D660305D6B3A41A403BBC33C68D509BDC31B |
| app/support-ended/page.tsx | not-copied-mixed-or-server-page | O | - |  | 56F060CA00A4AD5E772F062FD894418433DD777A6A504A249AC67C8856928578 |
| app/team/accept-invite/[token]/page.tsx | not-copied-mixed-or-server-page | O | - | S | B8D78EECC1971ED78A74364CA2692B08BB4301EF725DFB01D142167DE0C1DBDE |
| app/vitrine-agenda/page.tsx | not-copied-mixed-or-server-page | O | - |  | 09F96D9D11B97BDC25796C9DD31D289B814584A9C50FFDAFA62B828875A42683 |

### REUTILIZAR (24)
| Caminho original | Status do inventario | Presenca | Bytes | Sinais | SHA256 origem |
| --- | --- | --- | --- | --- | --- |
| components/empty/EmptyState.tsx | independent-source | A | difere |  | 33075A6183EFED3D8FBD45A71FE36BE109B7D1FEC9002215DCF1C043A1F8833C |
| components/empty/variants.tsx | independent-source | A | difere |  | 987CC4C8B321D3CA2FF1372C8C9916D0EE21B2D1761FD27FD01AA179ED8568BF |
| components/theme/theme-toggle.tsx | independent-source | A | difere |  | 3394C316DEF78AD2E32E283F224FAD7B98A448928AB44CBC44CB53F749BEAB26 |
| components/ui/alert-dialog.tsx | independent-source | A | difere |  | EA86C2B3DF1436E8CE5EB657BF802CD008DF7DAF1165AD424F196B5CFD203669 |
| components/ui/avatar.tsx | independent-source | A | difere |  | E78B35ED76C67D8FF50603FBE0DFA4FE600097BD860D89E65BEEA3E16683DAD8 |
| components/ui/badge.tsx | independent-source | A | difere |  | 8E3939D3DF21104F6AC652E77EF66E3F6B3CD12312423012741AE2A78E4A3267 |
| components/ui/button.tsx | independent-source | A | difere |  | 41C42E6F9E2A0949A3FC7AF30D345F58916F62E44352F578DBFC510534D238DE |
| components/ui/card.tsx | independent-source | A | difere |  | F3FD6EE54F7C9E84A7E764811E993FCCCCCB4B7AB1DB55B4E26F7286D4EA88F4 |
| components/ui/dialog.tsx | independent-source | A | difere |  | 7B5CA6EE37E818B39857735FC6CA17F392DB8C89CFD768780FA752EE631B0EE9 |
| components/ui/dropdown-menu.tsx | independent-source | A | difere |  | 88D44E3AD4BD0F5AD89F692AB4AE7D4A7848D87BF019F4946DB7773277074277 |
| components/ui/input.tsx | independent-source | A | difere |  | C93DE27E2A4A037183C01A3A7AD256B42D20344BE1599667513DA6333C765EBB |
| components/ui/label.tsx | independent-source | A | difere |  | 1248B3B2F54D531FAB7CA030C5A919D0A4315D231AA8F0DB8508CA3003F368ED |
| components/ui/popover.tsx | independent-source | A | difere |  | FB8256723362CC72474B2BF452CF5E2F294A6A12B3DC5CECF1512E601035F849 |
| components/ui/scroll-area.tsx | independent-source | A | difere |  | EDBAECBC4F5CB6E16ECB39D3678D81B26E1A968DFC273DBB77821DE3C8626377 |
| components/ui/select.tsx | independent-source | A | difere |  | 1FC0F53DBAE5782F94E72A88252BF2E7FBB16B1AF5E5339CF5C621F140A9094E |
| components/ui/separator.tsx | independent-source | A | difere |  | 995C54F1C5C688F712A675FE35D55BCADA2B31DBA561DCC71553A1AD601E59EC |
| components/ui/sheet.tsx | independent-source | A | difere |  | 2C42575C4FB793F5F8C8310859C43A3C2EC0EB278F53D98501F31BB340A90BDE |
| components/ui/skeleton.tsx | independent-source | A | difere |  | 5DC872CED002BA6608721518F3F8AB3304C10972F0A064E801DF7DF56356D2BA |
| components/ui/sonner.tsx | independent-source | A | difere |  | 771AB8637D27384C3ED030BA3BE01A07B90C791C294EAE06646250F8E81BC49E |
| components/ui/switch.tsx | independent-source | A | difere |  | 2E38AB5027B9E07492B8AD1D4CCAF7402A471F9BEBE8A05200F1BDA1123B61FE |
| components/ui/table.tsx | independent-source | A | difere |  | A4A6972C2D47D465D7F02C1DC4A6CBFEDA7A97E46479C1B0CEBDAF26BF9B497A |
| components/ui/tabs.tsx | independent-source | A | difere |  | C6C659C22116B1C4D123FF8C7498BD913DEBE2A4FD32231573944096F03B29C2 |
| components/ui/textarea.tsx | independent-source | A | difere |  | 302C4367E3AFD6CAD8C7B363A3CCBE20F4A7305FCE0AE60F4074FE0A6E4C2111 |
| components/ui/tooltip.tsx | independent-source | A | difere |  | 542610FE35ECB3F59C97E73F440D3EC43E5F427DAE63B270DF2AC7DD8F4174AA |

## Resultado da validacao
- 825 linhas, 825 caminhos unicos: 24 reutilizar, 561 adaptar, 195 recriar, 45 descontinuar (proposta).
- 138 caminhos ativos, 478 referencias, 209 somente origem. Os 616 caminhos presentes diferem nos hashes de bytes; apos leitura textual e remocao de CR, 614 coincidem e 2 diferem (bootstrap). Diferenca bruta nao demonstra alteracao semantica.
- Validacao documental e estatica; sem build, testes de interface ou integracao nesta tarefa. A303 permanece bloqueada ate revisao e regularizacao de escopos.
