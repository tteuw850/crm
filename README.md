# CRM Atlantic Drones — frontend

Extração parcial da camada visual do [DeskComm](https://github.com/thalena-lima/deskcomm), commit d9b1cbe6caeff751e8e6fb3c3a3f5be17a9bf9b2, sob licença MIT (ver LICENSE).

- `frontend/components`: componentes cuja cadeia de imports passou por análise estática de separação.
- `frontend/reference`: componentes e páginas client-side ainda acoplados a hooks, contratos, ações ou Supabase; apenas referência, fora do build. Não são rotas operacionais.
- `frontend/app`: página inicial de desenvolvimento, CSS original e layout novo. Não há autenticação fictícia, dados de clientes ou ações de envio.
- `docs/frontend-inventory.json`: inventário de extração e impedimentos.

Não inclui APIs, migrations, workers, credenciais nem banco do DeskComm. A API Spring Boot será implementada separadamente; adaptar cada tela antes de ativá-la.

Executar: `cd frontend`, `corepack pnpm install`, `corepack pnpm dev`.

O inventário é análise estática, não comprovação de paridade funcional.
