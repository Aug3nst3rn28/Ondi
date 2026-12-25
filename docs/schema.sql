-- Reference copy of database version 11, made from the file Room writes to data/schemas/ on each build.
-- That file is the authoritative one.

CREATE TABLE categories (
  "id" INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
  "name" TEXT NOT NULL,
  "nameKey" TEXT NOT NULL,
  "icon" TEXT NOT NULL,
  "colorArgb" INTEGER NOT NULL,
  "archived" INTEGER NOT NULL,
  "sortOrder" INTEGER NOT NULL
);

CREATE UNIQUE INDEX index_categories_nameKey ON categories(nameKey);

CREATE TABLE expenses (
  "id" INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
  "amountSen" INTEGER NOT NULL,
  "categoryId" INTEGER NOT NULL,
  "paymentMethod" TEXT NOT NULL,
  "occurredAt" INTEGER NOT NULL,
  "merchant" TEXT NOT NULL,
  "note" TEXT NOT NULL,
  "source" TEXT NOT NULL,
  "receiptId" INTEGER,
  "cardId" INTEGER,
  "idempotencyKey" TEXT,
  "createdAt" INTEGER NOT NULL,
  "updatedAt" INTEGER NOT NULL,
  "unrecordedSen" INTEGER,
  FOREIGN KEY("categoryId") REFERENCES "categories"("id") ON DELETE RESTRICT,
  FOREIGN KEY("cardId") REFERENCES "credit_cards"("id") ON DELETE SET NULL
);

CREATE INDEX index_expenses_occurredAt ON expenses(occurredAt);

CREATE INDEX index_expenses_categoryId ON expenses(categoryId);

CREATE INDEX index_expenses_cardId ON expenses(cardId);

CREATE UNIQUE INDEX index_expenses_idempotencyKey ON expenses(idempotencyKey);

CREATE TABLE expense_tags (
  "expenseId" INTEGER NOT NULL,
  "tag" TEXT NOT NULL,
  PRIMARY KEY("expenseId", "tag"),
  FOREIGN KEY("expenseId") REFERENCES "expenses"("id") ON DELETE CASCADE
);

CREATE TABLE installment_plans (
  "id" INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
  "title" TEXT NOT NULL,
  "totalPayableSen" INTEGER NOT NULL,
  "principalSen" INTEGER NOT NULL,
  "feeMode" TEXT NOT NULL,
  "feeValue" INTEGER NOT NULL,
  "startDate" TEXT NOT NULL,
  "billingDay" INTEGER NOT NULL,
  "totalMonths" INTEGER NOT NULL,
  "categoryId" INTEGER NOT NULL,
  "paymentMethod" TEXT NOT NULL,
  "status" TEXT NOT NULL,
  "pausedOn" TEXT,
  "note" TEXT NOT NULL,
  FOREIGN KEY("categoryId") REFERENCES "categories"("id") ON DELETE RESTRICT
);

CREATE INDEX index_installment_plans_categoryId ON installment_plans(categoryId);

CREATE TABLE installment_postings (
  "planId" INTEGER NOT NULL,
  "month" TEXT NOT NULL,
  "kind" TEXT NOT NULL,
  "amountSen" INTEGER NOT NULL,
  "expenseId" INTEGER,
  PRIMARY KEY("planId", "month"),
  FOREIGN KEY("planId") REFERENCES "installment_plans"("id") ON DELETE CASCADE,
  FOREIGN KEY("expenseId") REFERENCES "expenses"("id") ON DELETE SET NULL
);

CREATE INDEX index_installment_postings_expenseId ON installment_postings(expenseId);

CREATE TABLE monthly_bills (
  "id" INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
  "name" TEXT NOT NULL,
  "amountSen" INTEGER NOT NULL,
  "categoryId" INTEGER NOT NULL,
  "paymentMethod" TEXT NOT NULL,
  "cardId" INTEGER,
  "day" INTEGER NOT NULL,
  "nextMonth" TEXT NOT NULL,
  "paused" INTEGER NOT NULL,
  "foundExpenseId" INTEGER,
  "remindDays" INTEGER,
  "remindedOn" TEXT,
  "paidMonth" TEXT,
  "cardBill" INTEGER,
  FOREIGN KEY("categoryId") REFERENCES "categories"("id") ON DELETE RESTRICT,
  FOREIGN KEY("cardId") REFERENCES "credit_cards"("id") ON DELETE SET NULL,
  FOREIGN KEY("foundExpenseId") REFERENCES "expenses"("id") ON DELETE SET NULL
);

CREATE INDEX index_monthly_bills_categoryId ON monthly_bills(categoryId);

CREATE INDEX index_monthly_bills_cardId ON monthly_bills(cardId);

CREATE INDEX index_monthly_bills_foundExpenseId ON monthly_bills(foundExpenseId);

CREATE TABLE pending_captures (
  "id" INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
  "packageName" TEXT NOT NULL,
  "appLabel" TEXT NOT NULL,
  "amountSen" INTEGER NOT NULL,
  "merchant" TEXT,
  "reference" TEXT,
  "paymentMethod" TEXT NOT NULL,
  "postedAt" INTEGER NOT NULL,
  "fingerprint" TEXT NOT NULL,
  "status" TEXT NOT NULL,
  "cardId" INTEGER
);

CREATE UNIQUE INDEX index_pending_captures_fingerprint ON pending_captures(fingerprint);

CREATE INDEX index_pending_captures_status_postedAt ON pending_captures(status, postedAt);

CREATE TABLE budgets (
  "month" TEXT PRIMARY KEY NOT NULL,
  "amountSen" INTEGER
);

CREATE TABLE no_spend_days (
  "day" TEXT PRIMARY KEY NOT NULL
);

CREATE TABLE upkeep (
  "id" INTEGER PRIMARY KEY NOT NULL,
  "lastRun" TEXT NOT NULL,
  "keptFrom" TEXT,
  "fullTrays" INTEGER NOT NULL,
  "runStart" TEXT
);

CREATE TABLE credit_cards (
  "id" INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
  "name" TEXT NOT NULL,
  "colorArgb" INTEGER NOT NULL,
  "minSpendSen" INTEGER NOT NULL,
  "otherBps" INTEGER NOT NULL,
  "otherCapSen" INTEGER,
  "lowBps" INTEGER NOT NULL,
  "lowCapSen" INTEGER,
  "totalCapSen" INTEGER,
  "yearlyFeeSen" INTEGER NOT NULL,
  "startDay" INTEGER NOT NULL,
  "preset" TEXT
);

CREATE TABLE card_rules (
  "id" INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
  "cardId" INTEGER NOT NULL,
  "position" INTEGER NOT NULL,
  "name" TEXT NOT NULL,
  "weekdayBps" INTEGER NOT NULL,
  "weekendBps" INTEGER NOT NULL,
  "capSen" INTEGER,
  "shops" TEXT NOT NULL,
  "takesReloads" INTEGER NOT NULL,
  FOREIGN KEY("cardId") REFERENCES "credit_cards"("id") ON DELETE CASCADE
);

CREATE INDEX index_card_rules_cardId ON card_rules(cardId);

CREATE TABLE card_rule_categories (
  "ruleId" INTEGER NOT NULL,
  "categoryId" INTEGER NOT NULL,
  PRIMARY KEY("ruleId", "categoryId"),
  FOREIGN KEY("ruleId") REFERENCES "card_rules"("id") ON DELETE CASCADE,
  FOREIGN KEY("categoryId") REFERENCES "categories"("id") ON DELETE CASCADE
);

CREATE INDEX index_card_rule_categories_categoryId ON card_rule_categories(categoryId);

CREATE TABLE card_reloads (
  "id" INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
  "cardId" INTEGER NOT NULL,
  "day" TEXT NOT NULL,
  "amountSen" INTEGER NOT NULL,
  FOREIGN KEY("cardId") REFERENCES "credit_cards"("id") ON DELETE CASCADE
);

CREATE INDEX index_card_reloads_cardId ON card_reloads(cardId);
