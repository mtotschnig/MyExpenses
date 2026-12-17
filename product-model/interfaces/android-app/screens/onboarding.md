---
entities:
- {entity: account, collects: [Name, Description, Currency, Account type, Opening balance, Color]}
references:
- kind: code
  role: implementation
  target: myExpenses/src/main/java/org/totschnig/myexpenses/compose/onboarding/OnboardingScreen.kt
- kind: code
  role: implementation
  target: myExpenses/src/main/java/org/totschnig/myexpenses/compose/onboarding/AccountSetupStep.kt
- kind: code
  role: implementation
  target: myExpenses/src/main/java/org/totschnig/myexpenses/activity/OnboardingActivity.kt
---

# Welcome

The first-run setup, where the user learns about privacy and chooses an isolated setup path:

- **Start fresh** (primary action on the Welcome split button): configure safeguards (database encryption, automatic backup & passphrase, telemetry/crash reporting), create the initial account, and enter the app.
- **Restore a backup** (split menu): choose whether the restored database should be encrypted on this device and restore from a local backup file or a cloud backup, preserving the backup's own settings.
- **Sync from cloud** (split menu): configure safeguards, connect or choose a cloud synchronization backend, and import remote accounts.
- **Banking** (split menu, when FinTS banking is available): configure safeguards (showing the Professional Key trial notice when the user does not already hold access), add a FinTS bank connection inline in onboarding, and import bank accounts.

When database encryption is enabled and the `:sqlcrypt` module is not yet installed, the user is prompted to confirm downloading it before proceeding. Preferences and database state are committed only when the chosen path finishes; if an earlier onboarding attempt was interrupted before completion, any uncompleted database is reset before committing a fresh setup.
