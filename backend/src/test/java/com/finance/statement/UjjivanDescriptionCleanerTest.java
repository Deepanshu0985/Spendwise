package com.finance.statement;

import com.finance.infrastructure.pdf.KeywordMerchantNameResolver;
import com.finance.infrastructure.pdf.UjjivanDescriptionCleaner;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class UjjivanDescriptionCleanerTest {

    private final UjjivanDescriptionCleaner cleaner = new UjjivanDescriptionCleaner(new KeywordMerchantNameResolver());

    @Test
    void showsThePayeeNameFromAUpiNarration() {
        assertThat(cleaner.clean("UPI/DR/100000000005/RAHUL/PUNB/rahulk/Sent")).contains("UPI: RAHUL");
        assertThat(cleaner.clean("UPI/CR/100000000006/ASHA TEST/IBKL/4000000001/UPI")).contains("UPI: ASHA TEST");
    }

    @Test
    void namesAWellKnownBrandFromTheHandle() {
        assertThat(cleaner.clean("UPI/DR/100000000007/AIRTEL P/UTIB/airtelpaym/UPIIn")).contains("UPI: Airtel");
    }

    @Test
    void showsTheAutoDebitPayeeWithoutTheDate() {
        assertThat(cleaner.clean("NACH_DR/TEST BANK CFD/ON 20260915")).contains("Auto-debit: TEST BANK CFD");
        assertThat(cleaner.clean("NACH_DR/TESTFINANCELTD/ON 20260904")).contains("Auto-debit: TESTFINANCELTD");
    }

    @Test
    void hasNoOpinionOnOtherNarration() {
        assertThat(cleaner.clean("ATM WDL/1234")).isEmpty();
    }
}
