---
entities:
- {entity: account, collects: [Name, Description, Currency, Account type, Opening balance, Color]}
references:
- kind: code
  role: implementation
  target: myExpenses/src/main/java/org/totschnig/myexpenses/compose/onboarding/AccountSetupStep.kt
- kind: code
  role: implementation
  target: myExpenses/src/main/java/org/totschnig/myexpenses/activity/OnboardingActivity.kt
---

# Welcome

The first-run setup, where the user learns about privacy, creates their first account, or restores existing data.
