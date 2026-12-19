---
kind: alternative
routes:
  app: Android app
steps:
- text: The User selects all accounts, one currency, or a group of accounts
  kind: actor
  actor: user
  entities:
  - {entity: account, effect: reads, facts: []}
  contexts:
    app:
      place: android-app::transactions
- text: The Product lists the transactions of each account in the group that is not excluded from totals, in the home currency where currencies differ, positioning the list according to Settings
  kind: product
  actor: user
  entities:
  - {entity: account, effect: reads, facts: [Exclude from totals, Currency]}
  - {entity: transaction, effect: reads, facts: [Amount, Equivalent amount]}
  - {entity: settings, effect: reads, facts: [Home currency, Scroll transaction list to current date]}
  contexts:
    app:
      place: android-app::transactions
---

# Review all accounts

## Trigger

The User selects all accounts, one currency, or a group of accounts by type or flag.

## Outcome

Entries of every account in the group that is counted in totals are listed together.

## Decision points

### Initial scroll position

Where does the list start when the group of accounts is shown?

- Scroll transaction list to current date is never → the list opens at the start of the current sort order without auto-scrolling.
- Scroll transaction list to current date is only when app launches → the first time the group of accounts is shown in the session, the list loads until today's date boundary and scrolls there.
- Scroll transaction list to current date is every time you navigate to account → each time the User navigates to the group of accounts, the list loads until today's date boundary and scrolls there.
