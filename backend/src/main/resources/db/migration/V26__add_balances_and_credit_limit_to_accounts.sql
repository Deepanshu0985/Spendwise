-- Balances (Phase 17). An account's balance is not stored as a running total that every transaction has to keep in step;
-- it is DERIVED: the person tells us what the balance was on one date (the anchor), and every confirmed transaction after that
-- date moves it. Earlier months are worked out backwards from the same anchor. So importing old statements later never
-- corrupts the balance, and correcting the anchor corrects every month at once.
--
-- opening_balance is the balance on balance_as_of: for a bank, cash or wallet account, the money in it; for a credit card, the
-- amount currently OWED (so a card with 12,000 spent and not yet paid is 12000). Nullable: accounts that existed before this
-- migration, and accounts whose balance the person skipped, simply have no balance until one is entered.
ALTER TABLE accounts ADD COLUMN opening_balance NUMERIC(19, 4);
ALTER TABLE accounts ADD COLUMN balance_as_of DATE;
ALTER TABLE accounts ADD COLUMN credit_limit NUMERIC(19, 4);

ALTER TABLE accounts ADD CONSTRAINT chk_accounts_balance_pair
    CHECK ((opening_balance IS NULL) = (balance_as_of IS NULL));
ALTER TABLE accounts ADD CONSTRAINT chk_accounts_credit_limit
    CHECK (credit_limit IS NULL OR (credit_limit > 0 AND account_type = 'CREDIT_CARD'));
