package com.finance.application.transaction;

import java.util.UUID;

/** Finds money that moved between the person's own accounts in what is already imported, and records it as transfers. */
public interface TransferPairingService {

    /**
     * @param paired    transactions already stored in two accounts (same reference and amount, opposite sides) that were
     *                  linked as one transfer, so they stop counting as income and spending
     * @param recovered legs that were skipped as "duplicates" when their statement was imported (the debit seen from BOB
     *                  was skipped because the credit seen from Ujjivan was already there) and have now been added as the
     *                  other half of a transfer
     */
    record Result(int paired, int recovered) {
    }

    Result pairExisting(UUID userId);
}
