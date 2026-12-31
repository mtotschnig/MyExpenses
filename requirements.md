# Opt-in synchronization of parties and debts

[Upstream issue #1366](https://github.com/mtotschnig/MyExpenses/issues/1366) covers synchronization of parties and debts. The scope below comes from inspection of My Expenses at `1151cbcbc6`. The preferred design uses one separate file for parties and debts at the backend root. The protocol is open for upstream discussion.

## Global Guidelines

- Start with an upstream proposal. Follow the existing Kotlin, Java, SQLite provider, Gradle and dynamic feature conventions. Target WebDAV first and expose capabilities through the shared sync interface.
- A user should be able to create a debt without a payment, record payments from multiple accounts, then edit it from another device. Both clients must show the same native Debts list, direction and amount once all dependencies are available.
- Default off. Keep existing sync working when disabled or unsupported. Limit disclosure to the selected backend and agreed records. Use synthetic data for tests and reports. Keep names, notes, bank details and raw payloads out of diagnostics.
- Never infer debts from account balances. Deployment and personal data are outside this work.

## Findings that determine the design

Paths below are relative to [the app package](./myExpenses/src/main/java/org/totschnig/myexpenses/) unless stated otherwise.

| Current behavior | Implementation consequence |
| --- | --- |
| `provider/BaseTransactionDatabase.kt` and `provider/TransactionDatabase.java` use local integer keys for payees and debts. A debt references a payee, with no account key. Transactions and templates reference debts with `ON DELETE SET NULL`. | A payment-free debt has no account stream to carry it. Preserve local foreign keys and synchronize independent records. Deleting a party can cascade into debts and child parties. |
| `sync/SyncAdapter.kt` reads changes and maintains cursors per account. `sync/json/TransactionChange.kt` carries a payee name. `provider/SyncHandler.kt` resolves that name locally. Neither the changes table nor the payload carries a debt link. | Capture link-only edits, renames and deletions independently. Names cannot distinguish same-name parties or survive renames reliably. |
| `sync/json/Utils.kt` decodes with strict Kotlin serialization. `SyncDelegate` setting `ignoreUnknownKeys` does not relax the backend reader. | Preserve existing account metadata, change arrays and enum values. Test the original reader against new writes. |
| `provider/DbConstants.kt` (`amountCteForDebts`), `BaseTransactionProvider.debtProjection` and `viewmodel/data/DisplayDebt.kt` compute balances from linked rows across accounts. | Use the native query as the reference. |

## Task 1: Propose the contribution upstream

[HighPriest’s proposal on #1366](https://github.com/mtotschnig/MyExpenses/issues/1366#issuecomment-8249684936) · 31 December 2026

> I’d like to contribute optional two-way synchronization of parties and debts. A debt can exist before its first payment and can receive payments from several accounts. Would you support one versioned file per backend alongside the account folders, with stable party and debt IDs and references to existing transactions and split parts? This would keep existing account files readable by older versions.
>
> I propose starting with WebDAV, using the existing sync encryption setting and conditional writes. Users would opt in for a selected backend, with bank identifiers excluded. I would test upgrades, edits on both devices, incomplete account coverage, deletions and compatibility with two Android clients.
>
> Should this cover all parties or only those associated with shared debts and accounts? How should we treat grouped parties, debts paid from private accounts and different home currencies? Is WebDAV first acceptable, and do you prefer a different storage or conflict strategy? I can split the work into independently reviewable changes.

**Open for maintainer feedback**

- Is a separate versioned file per backend acceptable, with WebDAV as the first supported backend? Which write and conflict strategy should it use?
- Should sync include all parties or only those associated with shared debts and accounts? How should grouping work?
- How should clients handle payments from private accounts and differences in home currency?

The contributor favors a separate file. Upstream approval and implementation preferences remain unconfirmed.

## Task 2: Agree on the contract

Proceed with implementation against the provisional contract. The user will relay maintainer feedback when it arrives. Revisit affected decisions then and record any upstream agreement separately. The [draft contract and operation examples](./doc/party-debt-sync/README.md) pair [synthetic account streams](./doc/party-debt-sync/accounts.json) with a [proposed root file](./doc/party-debt-sync/parties-debts-v1.json).

Two Android constraints affect the contract. `MainDelegate.setDebt` keeps an existing transaction payee even when another party owns the debt. Preserve both references independently. `DebtEdit` disables currency selection on an existing debt. Flag an incompatible currency change for resolution.

The [snapshot measurements](./doc/party-debt-sync/README.md#cost-of-replacing-the-file) distinguish party records from links to every historical transaction. Confirm whether payee-only history belongs in the first version and what size limit is safe. The 16 MiB example is a test boundary pending upstream review.

| Record | Proposed fields and semantics |
| --- | --- |
| Backend document | `parties-debts-v1.json` or the existing encrypted `.enc` form, schema version, document ID, revision, account sequence dependencies, records and deletion markers. Bound document size and measure full rewrites on a large fixture. |
| Party | UUID, name, optional short name and parent UUID. Normalize locally. Exclude IBAN and BIC. Decide how to resolve same-name collisions without exposing identifiers. |
| Debt | UUID, party UUID, label, description, date in epoch seconds, signed opening amount in integer minor units, currency code and precision, optional equivalent amount with its currency, sealed flag. Preserve the owner except for explicit party merges. |
| Transaction association | Account UUID and transaction UUID, using the actual split child UUID where relevant. Identify the party and debt independently. Distinguish unchanged, set, replace and explicit unlink. Never serialize a local row ID or add a second payment transaction. |
| Deletion or merge | Keep a durable deletion marker by record type and UUID. Retain the surviving UUID on merges. Define retention before allowing cleanup or a long-offline device could recreate deleted data. |

**Balance rule.** Signed outstanding amount equals the opening amount minus the signed sum of eligible linked payments. Positive means owed to me. Negative means I owe. Preserve zero and overpayment. For a home-currency debt with a foreign payment Android uses the home equivalent, which can depend on exchange rates and split allocation. Agree how to reproduce that exact deduction, including rounding, when rates differ. Carry the resolved deduction and its currency if required. Flag unsupported conversions and missing payments as incomplete. Never substitute a guessed exchange rate or a cached balance.

**Mixed coverage.** Propose sharing only explicitly selected records and their approved dependencies. Include unlinked debts. Withhold an incomplete debt or report incomplete coverage without exposing private account identifiers or amounts. Resolve how to invalidate a previously complete debt after a private payment. Keep account-only clients functional and document that they cannot synchronize debt edits.

## Task 3: Stable identities and local changes

- Update fresh schema and upgrade paths in both database classes, using the next available version (baseline 195). Backfill unique, persistent UUIDs, preserve existing IDs, references and balances, and cover creation through imports, restore and repository writes.
- Track changes independently of account sequences. Persist the last synchronized base per backend, pending local operations and deletions in the same transaction as the edit. Include debt-only saves, party cleanup, merges, grouping, seal/reopen, link changes, moves and cascades. Ignore temporary sealed value `-1` and suppress echoes during remote apply.
- Test populated upgrades, fresh installs, backup/restore, repeated initialization, same-name parties, deletes and rollback. Two independently upgraded copies can assign different UUIDs to the same historical record. Require explicit reconciliation for ambiguous matches.

## Task 4: Records and reconciliation

- Implement a separate Kotlin serializer and a deterministic three-way merge using the last acknowledged base, local changes and the latest remote document. Merge independent edits. Surface incompatible edits, edit versus deletion and competing links for resolution. Never use device clocks alone to resolve conflicts.
- Validate version, references, uniqueness, currency precision, ranges, hierarchy and cycles. Retain unknown or missing dependencies for retry without publishing a partial total. Reject unsupported versions without rewriting the file.
- Test replay, stale snapshots, deletion followed by offline edits, reordered deliveries and concurrent first sync. Check that either device applying the same resolved data twice produces identical records and no outgoing changes.

## Task 5: Backend storage and WebDAV

- Extend `sync/SyncBackendProvider.kt` and `AbstractSyncBackendProvider.kt` with an optional capability. Preserve existing encryption, file extensions and account discovery. Leave unsupported providers usable.
- In [the WebDAV provider and client](./webdav/src/main/java/org/totschnig/webdav/sync/), use conditional creation and replacement (`If-None-Match: *`, then `If-Match` with a strong ETag). On precondition failure, fetch and merge again. Existing account locks do not serialize a shared root file. After timeouts verify the saved revision and contents before acknowledging. File existence alone is insufficient.
- Test simultaneous writers, unsupported conditions, timeouts, missing or replaced documents, malformed input, encrypted and readable stores. Disable this capability if safe writes cannot be established. Never silently recreate a missing established store.

## Task 6: Android sync and payment links

- Run shared synchronization once per backend pass, including changes with no account transaction. Schedule it for party, debt and link edits. Respect backup-only runs. Publish associations after the related account changes succeed and record the required account sequence for each dependency.
- Stage incoming associations until accounts and transactions are available. Reconcile both arrival orders, interrupted runs and newer account histories. Handle transfer peers, UUID relinking, splits, unsplit, archive, moves, deletion and explicit unlink. Avoid creating duplicate parties via the legacy name lookup.
- Use provider transactions and the change suppression pattern in `BaseTransactionProvider.applyChangesFromSync`. Apply parties before debts, resolve links and restore the final seal state. Respect sealed-debt triggers during ordinary edits. Deleting a debt must preserve payments. Prevent remote party deletes from cascading into unrelated local data.
- Test both directions, rollback, replay, link-only updates, seals, delayed transactions and partial account failures. Advance shared acknowledgments only after successful persistence. Do not discard newer edits made during a sync.

## Task 7: Consent and recovery

- Integrate with `activity/ManageSyncBackends.kt` and the sync view models. Explain the data shared, the selected backend, readable versus encrypted storage and the limits of older clients. Handle first join, disabling, re-enabling, account removal and backend replacement without silently deleting remote data or copying records between backends.
- Provide actionable status for conflicts, missing dependencies and unsupported servers. Test disabled behavior, fresh and upgraded installs, opt-out, failed sync recovery, and a backend shared by a subset of accounts.

## Task 8: Two-client acceptance and handoff

Use two independent Android installations, synthetic data and a clean WebDAV root. Record app revisions, server configuration, account coverage, steps and expected versus observed values. Run A → B, edit on B, sync B → A, then repeat without changes.

| Scenario | Expected result on both devices |
| --- | --- |
| PLN debt +10000, then +2500 payment. Another debt −10000, then −2500 payment. | First sync shows both opening amounts before payment. Then +7500 owed to me and −7500 I owe, in minor units. |
| Edit the first payment to +4000, add a +1000 split part from another account, unlink it, then delete the payment. | +6000 → +5000 → +6000 → +10000. No double counting or lost transactions. |
| Rename and group parties, merge duplicates, change opening amount, settle, overpay, close, reopen and delete. | Stable references, correct direction and visibility with Show all, no stale links or resurrection. |
| Foreign payment, different precision, missing account, excluded account, void, archive and transfer peer. | Compare with native Debts using the same scope and date. Missing inputs remain visible as incomplete. |
| Concurrent offline changes, failed upload, retry, fresh third installation or cleared test profile, old client and opt-out. | No lost writes, duplicate rows or sync loops. Legacy account sync remains usable. |

Repeat the core round trip with sync encryption enabled. Provide sanitized readable fixtures, expected totals, compatibility notes and the first supporting release.

## Verification & Definition of Done

- Tasks 1–2 require a reviewed proposal and a record of the relevant upstream decisions respectively. Check examples against the source and verify document links. Distinguish open questions from agreed behavior.
- For each implementation task run relevant automated tests, including new regression cases. Use Java 21, the Android SDK and the extern debug variant. Start with `ChangeReaderTest`, `SyncAdapter*Test`, `PartyTest`, `TransactionDebtTest` and `SyncEncryptionSaltTest` as applicable. Run provider and UI instrumentation on an emulator or device.
- From the repository root on Windows, use the commands below for the affected suites. Run both modules, the debug build and the repository CI quality checks before sign-off. Do not refresh baselines to hide findings.

```powershell
.\gradlew.bat :myExpenses:testExternDebugUnitTest
.\gradlew.bat :webdav:testDebugUnitTest
.\gradlew.bat :myExpenses:connectedExternDebugAndroidTest
.\gradlew.bat :myExpenses:assembleExternDebug
.\gradlew.bat --continue ktlintCheck detekt
```

- Final sign-off requires the two-client Android WebDAV evidence in Task 8. Record failures and untested cases. A serializer test alone cannot establish round-trip correctness.
