# Local workflow

Repository: `clodhub/customer-wallet`. Licence: `Apache-2.0` (`LICENCE`, `NOTICE`).
Suite commands from the package root: `node --test tests/web.test.ts`; `python3 tests/native.py apple`; `python3 tests/native.py android`.
Pack: `python3 -B -m clod pack . --store STORE`. Review: `python3 -B -m clod review DIGEST --store STORE --policy POLICY --trusted --allow-network`.
Always run Python with `-B`; never write bytecode into the repository.
