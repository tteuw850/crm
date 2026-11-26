# A300 - Frontend baseline
Date: 2026-11-26. Agent: agente-3. Contract 1; API baseline v0.1.
Base: 921311e9bbff1dc076c68373515648dfab1a2d8e
Branch: cbma/crm-atlantic-frontend/a300-24685e38

## Isolation
Node 22.22.2; Corepack 0.34.6; pnpm 9.15.9 as declared in packageManager. Store D:/CRM-Atlantic-pnpm-store/v3.
Worktree had no node_modules before install; after install it is an ordinary directory. Original junction unchanged: D:\CRM-Atlantic-Frontend\frontend\node_modules -> D:\CRM-Atlantic-Drones\node_modules. No commands wrote to original; full original tree not hashed.
Direct AGENT-3, ADR and API contract read; official RAG awaiting source approval. No Supabase, DB migrations, push, merge or deploy.

## Changes
Added .npmrc and independent pnpm-lock.yaml. No package.json changes. Next build added .next/dev/types/**/*.ts to tsconfig include.

## Evidence - exit 0
corepack pnpm install --no-frozen-lockfile --reporter=append-only: 152 packages added, 205 resolved, 3m21.1s.
corepack pnpm typecheck: passed twice, before and after build/dev.
corepack pnpm build: Next 16.4.6, compilation, TypeScript and static generation passed; routes / and /_not-found.
Dev smoke: 127.0.0.1:3103, ready in 788ms, GET / HTTP 200, 24593 bytes; process tree stopped and port released.
corepack pnpm install --frozen-lockfile --offline --reporter=append-only: passed, lockfile up to date.
Lockfile SHA256: CCA5E29EDA29FFBFCE8E01E90B4EBD16422CD1BDD29EBB22C21C4359409C01B6 (99501 bytes, working copy).
.npmrc SHA256: 4B9D37149F255C1FB7A620932EFDBB5D18C4170AF67FCFF2D491DC8272052036.
tsconfig SHA256: CD42B56DEE2C3CD18BCF7ED86B5905B1B6011F4CC9E283F5344E2F9ADAE0A0B.

## Limitations
Peer warning: emoji-mart React 1.1.1 declares support through React 18; installed React 19.3.1. No substitution; review before emoji UI acceptance.
Turbopack reported frequent file updates during dev startup; HTTP smoke passed.
Frozen offline install checked existing independent installation, not a second clean machine. Root smoke only; no business flows, backend integration or hot reload editing validated.
Store is Windows/D-drive specific. Next generated untracked next-env.d.ts; remove only that generated file after tests, outside A300 commit. Next recreates it at startup.
Await orchestrator review; do not start subsequent task.
