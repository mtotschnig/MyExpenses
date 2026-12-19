---
kind: primary
routes:
  app: Android app
steps:
- text: The User opens Settings and selects when automatic scrolling to today takes effect
  kind: actor
  actor: user
  entities:
  - {entity: settings, effect: reads, facts: [Scroll transaction list to current date]}
  contexts:
    app:
      place: android-app::settings
- text: The Product saves the selected scrolling preference in Settings
  kind: product
  actor: user
  entities:
  - {entity: settings, effect: changes, facts: [Scroll transaction list to current date]}
  contexts:
    app:
      place: android-app::settings
---

# Change scroll to current date

## Trigger

The User opens Settings under User interface and changes Scroll transaction list to current date.

## Outcome

The chosen option (never, only when app launches, or every time you navigate to account) is saved.

## Edge cases

- By default, Scroll transaction list to current date is set to never.
- Changing the setting to only when app launches applies to accounts not yet opened in the current session and on subsequent app launches; changing to every time you navigate to account takes effect on the next navigation to an account.
