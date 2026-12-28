# Financial Discipline Tracker: Build Specification (Beta)

## 0. Instructions for the building AI
- Build exactly what is written here. Do not add features.
- If something is missing or contradictory, **stop and ask**. Do not assume.
- Section 12 lists proposed defaults. Get the product owner's confirmation before coding them.
- Build in the order given in section 11. Each milestone must pass its tests before the next.

## 1. Product summary
An Android app for users in India. The user saves money by depositing into their own savings account, following a 10x10 grid. Each cell is an amount. One deposit per day strikes one cell. Missing a day wipes all progress.

The app does **not** move money or connect to any bank. In the beta, the user records deposits manually and is trusted.

## 2. Scope
**In:** Google Sign-In, grid, manual deposit entry, missed-day reset, push and email notifications, PNG export to device and Google Drive, account deletion.

**Out (later):** bank SMS reading, SMS alerts, iOS, bank APIs, payments, reminders before the deadline, social features.

## 3. Tech stack
| Layer | Choice |
|---|---|
| App | Kotlin, Jetpack Compose, MVVM, Coroutines/Flow, Hilt |
| Minimum Android | API 29 |
| Target Android | Whatever Google Play requires at build time |
| Local cache | Room (read-only cache of server data) |
| Sign-in | Firebase Auth with Google, via Credential Manager |
| Database | Cloud Firestore (asia-south1) |
| Backend | Cloud Functions, TypeScript (needs Blaze plan) |
| Push | Firebase Cloud Messaging |
| Email | Firebase "Trigger Email" extension with an SMTP provider |
| Export | MediaStore (device), Drive API with `drive.file` scope |
| Tests | JUnit, Compose UI Test, Firebase Emulator Suite |

Ask the owner for the SMTP provider and credentials. Never commit secrets.

## 4. Business rules

### 4.1 Grid
- 100 cells, numbered 1 to 100, row by row.
- Cell `k` value = `k × n`. This is an add-n sequence, **not** Fibonacci.
- `n` is entered by the user in cell 1. Whole rupees, greater than zero.
- Grid total = `5050 × n`. Example: n = 20 gives cells 20, 40, 60 … 2000, total ₹1,01,000.
- Show amounts with ₹ and Indian digit grouping.
- One active grid per user.

### 4.2 Time
- A day runs from 00:00:00 to 23:59:59 IST (`Asia/Kolkata`).
- The **server clock** decides the date. Never trust the device clock.
- Day 1 is the day the grid is created (exception in 4.7).

### 4.3 Deposit entry
The user types an amount. The server checks in this order:

1. Apply any pending missed-day reset (4.4).
2. Grid not started yet (starts tomorrow): reject.
3. A cell was already struck today: **reject** and notify, even if the amount matches an open cell.
4. Amount matches no open cell (including amounts of struck cells): reject and notify. State is unchanged, and the user may try again the same day.
5. Otherwise strike that cell. Any open cell is allowed, in any order.

Ask the user to confirm before striking. There is no undo. There is no backdating.

Recording a deposit requires an internet connection. Offline, show the grid read-only with a clear message. This stops a late sync from wiping a valid streak.

### 4.4 Missed day
- A day with no successful strike is a miss. A rejected entry does not count.
- On a miss: clear **all** strikes, keep the same `n`, start again with day 1 = today. No grace day.
- Send push and email once.
- Do not send further miss alerts until the user records a successful deposit again. This prevents daily spam to abandoned grids.
- Completed grids are never reset.

Implementation:
- Scheduled function at 00:00 IST.
- `coveredThrough` = `lastStrikeDate` if present, else `startDate − 1`.
- Miss if `coveredThrough < yesterday`.
- The same check runs inside `recordDeposit`, in case the scheduler is late or failed.
- Run it in a transaction. It must be idempotent.

### 4.5 Completion
- Striking the 100th open cell marks the grid `COMPLETED`.
- Notify the user (in-app and push) immediately.
- Offer "Save as PNG" and "New grid". If not saved, warn before creating the new grid. Saving stays available for past completed grids.
- A new grid is only offered when the current one is complete. Midway, only Reload is available.

### 4.6 Reload
- Available on an active grid.
- Confirmation dialog: all progress will be wiped.
- Wipes the grid and asks for `n` again.

### 4.7 New or reloaded grid on a day with a deposit
If the user already struck a cell today, the new grid's day 1 is **tomorrow**. This keeps "one cell per day" true per user.

### 4.8 Export
- PNG containing: grid with struck cells, `n`, total, start and completion dates.
- Only for completed grids.
- Save to `Pictures/FinancialDisciplineTracker/` and, if the user chooses, to their Google Drive.
- Request Drive permission only when first needed. A Drive failure must not lose the local copy.

## 5. Notifications
| Event | Channel |
|---|---|
| Wrong amount | In-app dialog and push |
| Second deposit in a day | In-app dialog and push |
| Missed day | Push and email |
| Grid completed | In-app dialog and push |

- The missed-day message is user-editable: email subject, email body, push text.
- Placeholders: `{name}`, `{missed_date}`, `{cells_lost}`, `{amount_lost}`, `{n}`. `{amount_lost}` means the total of cleared cells; no actual money is lost.
- Provide defaults and a "Reset to default" button. Reject empty text. Limit subject to 100 and body to 1,000 characters.
- Email goes only to the signed-in Google address.
- Handle the Android 13+ notification permission. If denied, email still works.

## 6. Screens
1. **Sign-in:** Google button, privacy policy link.
2. **Home:** the 10x10 grid, struck cells clearly crossed, progress (cells and ₹), today's status, "Record deposit", "Reload". The grid must be readable on a small phone and support large fonts and screen readers.
3. **Set amount:** input for `n`, preview of the largest cell and total, and a warning that a deposit is due **today** by midnight IST (or tomorrow, per 4.7).
4. **History:** completed grids, export.
5. **Settings:** edit miss message, sign out, delete account.

## 7. Data model (Firestore)
```
users/{uid}
  name, email, fcmTokens[], createdAt
  lastStrikeDate            // yyyy-MM-dd IST, across all grids
  missTemplate { subject, body, push }

users/{uid}/grids/{gridId}
  n, status                 // ACTIVE | COMPLETED | DISCARDED
  startDate, completedAt
  struck { "<cell>": "<yyyy-MM-dd>" }
  lastStrikeDate
  awaitingRestart           // true after a miss, false after a strike

users/{uid}/events/{eventId}
  type, amount, createdAt   // STRIKE, REJECT, MISS, RELOAD, COMPLETE
```

## 8. Server functions and security
Callable: `createGrid(n)`, `recordDeposit(amount, requestId)`, `reloadGrid(n)`, `deleteAccount()`.
Scheduled: `checkMissedDays`.

- Clients may read only their own data.
- Grids and events are written **only** by functions.
- Users may edit only their `missTemplate` and FCM tokens.
- `recordDeposit` is idempotent on `requestId`, so a double tap cannot act twice.
- Enable Firebase App Check.

## 9. Play Store readiness
- Privacy policy and Data safety form.
- Account deletion inside the app, plus a web link for deletion requests.
- A new personal developer account needs a closed test with at least 12 testers opted in for 14 continuous days before applying for production.

## 10. Acceptance tests
Use an injectable server clock.

| # | Given | When | Then |
|---|---|---|---|
| 1 | n = 20 | grid created | cell 1 = 20, cell 100 = 2000, total = 101000 |
| 2 | open cells | enter 60 | cell 3 struck |
| 3 | struck today | enter another open amount | rejected, notified |
| 4 | not struck today | enter 30 (n = 20) | rejected, day still open |
| 5 | cell 3 struck earlier | enter 60 | rejected |
| 6 | 23:59:59 IST | valid deposit | counts for that day |
| 7 | 98 strikes, none yesterday | 00:00 check | all cleared, same n, one alert |
| 8 | already reset, still idle | next checks | no new alert |
| 9 | scheduler runs twice | same day | one reset, one alert |
| 10 | 99 strikes | valid deposit | completed, notified, never reset |
| 11 | struck today | reload | new grid starts tomorrow |
| 12 | offline | open app | grid visible, entry disabled |
| 13 | device date changed | enter deposit | server date used |
| 14 | same requestId twice | record deposit | one strike |

## 11. Build order
1. Project setup, sign-in, security rules.
2. Grid creation and display.
3. Deposit recording and rejections.
4. Missed-day job and notifications.
5. Completion, reload, export.
6. Message editor, account deletion, Play readiness.

## 12. Proposed defaults awaiting owner confirmation
1. Maximum `n` = ₹10,000 (largest cell ₹10,00,000).
2. No backdating: money deposited but not recorded before midnight counts as a miss.
3. Miss alerts pause until the next successful deposit (4.4).
4. A new grid after today's deposit starts tomorrow (4.7).
5. Internet required to record a deposit (4.3).
6. Minimum Android API 29.
7. App name: "Financial Discipline Tracker".
8. No pre-midnight reminder in the beta. (Recommended to add, given the reset rule.)
