Recovered exec_e0c7b4ffad38a224144276eb304c5b8b: 8/8 HTTP, browser 14 PASS but timed out after scenarios before SQL assertions. Evidence in previous csv-visits folder.
A328 exec_d6a0b2331d30a1b69626bcde459167dd: 22 historical domain tests + 1 HTTP passed; 15 browser checks passed, process terminated with failure due to Crashpad EBUSY profile cleanup. SQL browser assertions not reached. Next build and typecheck passed.
A332 exec_827fb7b832256a9ccfe654ff98acf21d: TypeScript and 1 HTTP campaign scenario passed. No full consolidated build or browser yet.
Routing admin code and UI added, targeted tests next. Calendar actual domain recalculation uses same transaction and shared identity lock; BLOCKED rolls back whole change; cap 1000 active cycles. Scheduler and worker remain disabled.
No main/worktree changes, production DB, official migrations, external provider, commit/push/merge/deploy. Formal task closures unchanged.
