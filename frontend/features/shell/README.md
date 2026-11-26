# A303 - Shell Atlantic: evidencias e execucao

Base do worktree: c01c0ae852141ecda8be7172617c62a22e7e140b; referencia integrada: 43b0977f59bce2834b9939f4b49cbc6d8e583d60. Eventos 163/164 autorizam apenas a A303 isolada. Contrato 1, API baseline v0.1; RAG oficial ainda exige aprovacao.

## Implementacao
- Shell responsivo com sidebar agrupada/recolhivel e gaveta Radix para celular/tablet; foco restaurado ao fechar, link de salto para o conteudo e navegacao inicial real.
- 22 modulos planejados, sem links de negocio, dados ficticios ou login simulado. A pagina inicial e um painel de desenvolvimento, nao um dashboard operacional.
- Reuso de tokens originais Sage, componentes UI, icones e ThemeProvider (claro, escuro, sistema e persistencia). Monograma textual AD provisório, nao logotipo oficial; nenhuma mudanca na paleta ou no CSS original.
- Health real server-side, GET http://127.0.0.1:8081/actuator/health, no-store, timeout 3000ms, somente HTTP bem-sucedido com JSON status UP produz data-backend-status=up. Refresh revalida no servidor. Loading e indisponibilidade explicitos.
- Transporte somente leitura, sem credenciais e sem contrato de autenticacao ou endpoints de negocio inventados. Mutacoes, CSRF, Problem Details completo e autenticacao ficam para contratos posteriores.

## Evidencias de validacao
Executados no worktree A303:
- corepack pnpm install --frozen-lockfile --offline: exit 0, 152 pacotes, store local.
- corepack pnpm typecheck: exit 0.
- corepack pnpm build: exit 0, Next.js 16.4.6, rota / dinamica.
- node --experimental-transform-types --test features/shell/backend-health.test.mjs: 9/9, incluindo status DOWN, HTTP 503, JSON invalido, falha de rede, timeout real do sinal, URL restrita e erro HTTP tipado. Primeira tentativa falhou por literal JSON corrompido na escrita do terminal; fixture corrigida e suite integral repetida.
- Chrome headless com Playwright externo ja instalado, next start isolado em 127.0.0.1:3103: 11/11 verificacoes. HTTP 200, Spring Boot UP real, 22 controles desabilitados, grupos, sidebar, claro/escuro/sistema e persistencia, refresh RSC, mobile 360px, tablet 768px, desktop 1440px, Escape e foco, zero erros de console/pagina.
- O DOWN foi testado por fetch injetado apenas; nao paramos backend/supervisor principal. Nao e homologacao de negocio, acessibilidade integral ou regressao visual pixel a pixel.

## Repeticao
Em frontend: executar os comandos de instalacao, typecheck, build e teste HTTP acima. Em seguida iniciar o build com next start numa porta alternativa livre. Rodar node features/shell/interface-smoke.mjs com SHELL_TEST_URL apontando para essa porta. PLAYWRIGHT_MODULE deve resolver @playwright/test existente; SHELL_BROWSER_PATH opcional aponta para Chromium/Chrome instalado. Nenhuma dependencia adicionada ao package.json ou lockfile. A suite exige backend real UP na porta 8081. Encerrar apenas o servidor isolado apos o teste.
