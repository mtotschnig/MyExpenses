---
entities:
- {entity: settings, shows: [Home currency, Scroll transaction list to current date], collects: [Home currency, Scroll transaction list to current date]}
references:
- kind: code
  role: implementation
  target: myExpenses/src/main/java/org/totschnig/myexpenses/activity/PreferenceActivity.kt
- kind: code
  role: implementation
  target: myExpenses/src/main/java/org/totschnig/myexpenses/fragment/preferences/PreferenceDataFragment.kt
- kind: code
  role: implementation
  target: myExpenses/src/main/java/org/totschnig/myexpenses/fragment/preferences/PreferenceUiFragment.kt
- kind: code
  role: implementation
  target: myExpenses/src/main/res/xml/preferences_ui.xml
---

# Settings

The app's settings; among them the home currency under Data and scrolling the transaction list to the current date under User interface.
