---
singleton: true
references:
- kind: code
  role: implementation
  target: myExpenses/src/main/java/org/totschnig/myexpenses/fragment/preferences/PreferenceDataFragment.kt
- kind: code
  role: implementation
  target: myExpenses/src/main/java/org/totschnig/myexpenses/activity/PreferenceActivity.kt
- kind: code
  role: implementation
  target: myExpenses/src/main/java/org/totschnig/myexpenses/fragment/preferences/PreferenceUiFragment.kt
- kind: code
  role: implementation
  target: myExpenses/src/main/java/org/totschnig/myexpenses/preference/PrefKey.kt#SCROLL_TO_CURRENT_DATE
---

# Settings

The app-wide choices that affect how money is kept and how transaction lists open.

## Information kept

- **Home currency** — the currency totals across currencies and equivalent amounts are expressed in
- **Default transfer category** — the category given to transfers that have none
- **Scroll transaction list to current date** — whether and when an account's transaction list automatically scrolls to today's date: never (default), only when app launches, or every time you navigate to account
