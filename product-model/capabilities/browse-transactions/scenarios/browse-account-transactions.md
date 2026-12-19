---
kind: primary
routes:
  app: Android app
steps:
- text: The User selects an account
  kind: actor
  actor: user
  entities:
  - {entity: account, effect: reads, facts: [Name, Current balance]}
  contexts:
    app:
      place: android-app::transactions
- text: The Product lists its transactions, transfers, split transactions and archives grouped by period, with the balance and the sums of income, expenses and transfers, positioning the list according to Settings
  kind: product
  actor: user
  entities:
  - {entity: account, effect: reads, facts: [Opening balance, Current balance, Cleared total, Reconciled total]}
  - {entity: transaction, effect: reads, facts: [Amount, Date, Category, Party, Notes, Tags]}
  - {entity: transfer, effect: reads, facts: [From account, To account, Amount, Date]}
  - {entity: split-transaction, effect: reads, facts: [Amount, Date, Party, Parts]}
  - {entity: archive, effect: reads, facts: [Period, Amount, Status]}
  - {entity: settings, effect: reads, facts: [Scroll transaction list to current date]}
  contexts:
    app:
      place: android-app::transactions
---

# Review an account

## Trigger

The User selects an account.

## Outcome

The account's entries are listed by period with its balance and the sums of income, expenses and transfers.

## Decision points

### Initial scroll position

Where does the list start when the account is shown?

- Scroll transaction list to current date is never → the list opens at the start of the current sort order without auto-scrolling.
- Scroll transaction list to current date is only when app launches → the first time the account is shown in the session, the list loads until today's date boundary and scrolls there.
- Scroll transaction list to current date is every time you navigate to account → each time the User navigates to the account, the list loads until today's date boundary and scrolls there.

## Edge cases

- Grouping is by day, week, month, year or none, and sorting by date or amount.
- When the account has a default budget for the shown period, its progress is shown with the list.
- When auto-scrolling is active, the list loads until the first entry past today's date boundary (start of today in ascending order, end of today in descending order) or the end of pagination and scrolls there; when the list is empty, no scroll occurs.
