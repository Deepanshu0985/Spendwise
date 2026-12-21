package com.finance.statement;

import com.finance.support.ApiResult;
import com.finance.support.PdfFixtures;
import com.finance.support.TestData;
import com.finance.support.TestHttpClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Automates the upload -> review -> confirm flow (api-specification.md's Statements endpoints, pdf-processing.md's state machine). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("it")
class StatementFlowIT {

    private static final String PASSWORD = "correcthorse123";

    @LocalServerPort
    private int port;

    private TestHttpClient client;
    private String accountId;

    @BeforeEach
    void setUp() {
        client = new TestHttpClient(port);
        client.primeCsrfToken();
        String email = TestData.uniqueEmail("stmt-flow");
        client.post("/auth/register", Map.of("email", email, "password", PASSWORD, "fullName", "Statement Flow Test"));
        client.post("/auth/login", Map.of("email", email, "password", PASSWORD));

        accountId = client.post("/accounts", Map.of("name", "Bank", "accountType", "BANK", "currency", "INR"))
                .data().get("id").asText();
    }

    @Test
    void theStoredPdfIsRemovedOnceItsRowsAreImportedButKeptWhileAwaitingReview() throws Exception {
        byte[] pdf = PdfFixtures.statementPdf(
                "HDFC BANK Statement of Account",
                List.of("15/09/26 SWIGGY BANGALORE UPI123456 15/09/26 500.00 0.00 4500.00"));
        String userId = client.get("/users/me").data().get("id").asText();
        ApiResult upload = client.postMultipart("/statements/upload", Map.of("accountId", accountId), "file", "statement.pdf", pdf);
        String statementId = upload.data().get("id").asText();
        java.nio.file.Path stored = java.nio.file.Path.of(System.getProperty("java.io.tmpdir"), "spendwise-it-storage", userId, statementId + ".pdf");

        assertThat(java.nio.file.Files.exists(stored)).as("kept while awaiting review").isTrue();
        assertThat(client.post("/statements/" + statementId + "/confirm", Map.of()).status()).isEqualTo(200);
        assertThat(java.nio.file.Files.exists(stored)).as("removed once imported (D-06)").isFalse();
        assertThat(client.post("/statements/" + statementId + "/confirm", Map.of()).status()).as("a repeat confirm is still fine").isEqualTo(200);
    }

    @Test
    void aBankAppStatementThatForbidsCopyingTextAndNeedsAPasswordImportsCleanly() throws Exception {
        // The two things a real Bank of Baroda mobile-app statement did at once: protected by a password whose permissions
        // switch off "copy text" (refused as "doesn't allow its text to be read"), and laid out in the bob World format the
        // older BOB reader did not recognise. Synthetic lines, ASCII only (the Hindi headings cannot be drawn with the
        // fixture's font and carry nothing the parser reads).
        List<String> lines = new java.util.ArrayList<>();
        boolean started = false;
        try (var in = StatementFlowIT.class.getResourceAsStream("/statements/samples/BOB_WORLD.txt")) {
            for (String line : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).split("\n")) {
                started = started || line.contains("Opening Balance");
                if (started && !line.isBlank() && line.chars().allMatch(c -> c < 128)) {
                    lines.add(line);
                }
            }
        }
        byte[] pdf = PdfFixtures.copyRestrictedStatementPdf("Account Statement from 01-10-2026 to 31-10-2026", lines, "statement-password");

        ApiResult withoutPassword = client.postMultipart("/statements/upload", Map.of("accountId", accountId), "file", "bob-app.pdf", pdf);
        assertThat(withoutPassword.status()).isEqualTo(200);
        assertThat(withoutPassword.data().get("status").asText()).isEqualTo("FAILED");
        assertThat(withoutPassword.data().get("errorMessage").asText()).contains("password");

        ApiResult upload = client.postMultipart(
                "/statements/upload", Map.of("accountId", accountId, "password", "statement-password"), "file", "bob-app.pdf", pdf);
        assertThat(upload.status()).isEqualTo(200);
        assertThat(upload.data().get("status").asText()).isEqualTo("READY_FOR_REVIEW");
        String statementId = upload.data().get("id").asText();

        var rows = client.get("/statements/" + statementId + "/transactions").data();
        assertThat(rows).hasSize(11);
        int debits = 0;
        for (var row : rows) {
            // The sample's UPI Lite load is money out too, but it is a move to the person's own wallet, so a transfer.
            String type = row.get("suggestedTransactionType").asText();
            if (type.equals("EXPENSE") || type.equals("TRANSFER_OUT")) {
                debits++;
            }
        }
        assertThat(debits).as("debits and credits read from the statement's own columns").isGreaterThanOrEqualTo(7);
    }

    @Test
    void uploadReviewConfirmPromotesStagedRowsIntoRealTransactions() {
        byte[] pdf = PdfFixtures.statementPdf(
                "HDFC BANK Statement of Account",
                List.of(
                        "15/09/26 SWIGGY BANGALORE UPI123456 15/09/26 500.00 0.00 4500.00",
                        "18/09/26 SALARY CREDIT ACME CORP NEFT999 18/09/26 0.00 50000.00 54500.00"));

        ApiResult upload = client.postMultipart("/statements/upload", Map.of("accountId", accountId), "file", "statement.pdf", pdf);
        assertThat(upload.status()).isEqualTo(200);
        String statementId = upload.data().get("id").asText();
        assertThat(upload.data().get("status").asText()).isEqualTo("READY_FOR_REVIEW");

        ApiResult list = client.get("/statements");
        assertThat(list.status()).isEqualTo(200);
        assertThat(list.data()).hasSize(1);

        ApiResult get = client.get("/statements/" + statementId);
        assertThat(get.status()).isEqualTo(200);
        assertThat(get.data().get("periodStart").asText()).isEqualTo("2026-09-15");
        assertThat(get.data().get("periodEnd").asText()).isEqualTo("2026-09-18");

        ApiResult transactions = client.get("/statements/" + statementId + "/transactions");
        assertThat(transactions.status()).isEqualTo(200);
        assertThat(transactions.data()).hasSize(2);
        String stagingId = transactions.data().get(0).get("id").asText();

        ApiResult update = client.put(
                "/statements/" + statementId + "/transactions/" + stagingId,
                Map.of(
                        "transactionDate", "2026-09-15",
                        "amount", 550,
                        "transactionType", "EXPENSE"));
        assertThat(update.status()).isEqualTo(200);
        assertThat(update.data().get("amount").asDouble()).isEqualTo(550.0);
        assertThat(update.data().get("reviewStatus").asText()).isEqualTo("EDITED");

        ApiResult confirm = client.post("/statements/" + statementId + "/confirm", Map.of());
        assertThat(confirm.status()).isEqualTo(200);
        assertThat(confirm.data().get("statement").get("status").asText()).isEqualTo("IMPORTED");
        assertThat(confirm.data().get("importedTransactionIds")).hasSize(2);

        ApiResult confirmedStatement = client.get("/statements/" + statementId);
        assertThat(confirmedStatement.data().get("status").asText()).isEqualTo("IMPORTED");

        ApiResult ledgerTransactions = client.get("/transactions");
        assertThat(ledgerTransactions.data()).hasSize(2);
        boolean anyFromStatement = false;
        for (var tx : ledgerTransactions.data()) {
            if (tx.get("source").asText().equals("STATEMENT")) {
                anyFromStatement = true;
            }
        }
        assertThat(anyFromStatement).isTrue();
    }

    @Test
    void repeatedConfirmIsIdempotentAndNeverImportsTwice() {
        byte[] pdf = PdfFixtures.statementPdf(
                "HDFC BANK Statement of Account",
                List.of("15/09/26 COFFEE SHOP REF001 15/09/26 200.00 0.00 4800.00"));
        String statementId = client.postMultipart("/statements/upload", Map.of("accountId", accountId), "file", "statement.pdf", pdf)
                .data().get("id").asText();

        ApiResult first = client.post("/statements/" + statementId + "/confirm", Map.of());
        ApiResult second = client.post("/statements/" + statementId + "/confirm", Map.of());

        assertThat(first.status()).isEqualTo(200);
        assertThat(second.status()).isEqualTo(200);
        assertThat(second.data().get("importedTransactionIds")).isEqualTo(first.data().get("importedTransactionIds"));

        ApiResult ledgerTransactions = client.get("/transactions");
        assertThat(ledgerTransactions.data()).hasSize(1);
    }

    @Test
    void confirmIsRejectedUnlessTheStatementIsReadyForReview() {
        byte[] scanned = PdfFixtures.scannedLookingPdf();
        String statementId = client.postMultipart("/statements/upload", Map.of("accountId", accountId), "file", "scanned.pdf", scanned)
                .data().get("id").asText();

        ApiResult statement = client.get("/statements/" + statementId);
        assertThat(statement.data().get("status").asText()).isEqualTo("FAILED");

        ApiResult confirm = client.post("/statements/" + statementId + "/confirm", Map.of());
        assertThat(confirm.status()).isEqualTo(400);
    }

    @Test
    void retryReprocessesAFailedStatementAndRejectsRetryingANonFailedOne() {
        byte[] scanned = PdfFixtures.scannedLookingPdf();
        String statementId = client.postMultipart("/statements/upload", Map.of("accountId", accountId), "file", "scanned.pdf", scanned)
                .data().get("id").asText();
        assertThat(client.get("/statements/" + statementId).data().get("status").asText()).isEqualTo("FAILED");

        ApiResult retry = client.post("/statements/" + statementId + "/retry", Map.of());
        assertThat(retry.status()).isEqualTo(200);
        // Same unreadable content, so it fails again - the point of this assertion is that retry
        // actually re-ran processing (not just returned the old state), landing back on FAILED cleanly.
        assertThat(retry.data().get("status").asText()).isEqualTo("FAILED");

        byte[] goodPdf = PdfFixtures.statementPdf("HDFC BANK", List.of("15/09/26 TEST REF 15/09/26 100.00 0.00 900.00"));
        String readyStatementId = client.postMultipart("/statements/upload", Map.of("accountId", accountId), "file", "ok.pdf", goodPdf)
                .data().get("id").asText();
        ApiResult retryNonFailed = client.post("/statements/" + readyStatementId + "/retry", Map.of());
        assertThat(retryNonFailed.status()).isEqualTo(400);
    }

    @Test
    void unsupportedFormatFailsCleanlyAndUploadingTheSameFileTwiceIsIdempotent() {
        byte[] unsupported = PdfFixtures.statementPdf(
                "Totally Unknown Bank", List.of("this line matches no known bank's row format at all"));

        ApiResult firstUpload = client.postMultipart("/statements/upload", Map.of("accountId", accountId), "file", "unknown.pdf", unsupported);
        assertThat(firstUpload.status()).isEqualTo(200);
        assertThat(firstUpload.data().get("status").asText()).isEqualTo("FAILED");
        String statementId = firstUpload.data().get("id").asText();

        // file_hash gives upload-level idempotency - re-uploading the identical bytes returns
        // the same statement rather than creating a second row (database-design.md).
        ApiResult secondUpload = client.postMultipart("/statements/upload", Map.of("accountId", accountId), "file", "unknown.pdf", unsupported);
        assertThat(secondUpload.data().get("id").asText()).isEqualTo(statementId);

        ApiResult list = client.get("/statements");
        assertThat(list.data()).hasSize(1);
    }

    @Test
    void rejectsAnUploadThatIsNotAPdfAtAll() {
        ApiResult upload = client.postMultipart(
                "/statements/upload", Map.of("accountId", accountId), "file", "not-a-pdf.pdf", PdfFixtures.notAPdf());
        assertThat(upload.status()).isEqualTo(415);
        assertThat(upload.errorCode()).isEqualTo("UNSUPPORTED_FILE");
    }

    private static final String SWIGGY = "15/09/26 SWIGGY BANGALORE UPI123456 15/09/26 500.00 0.00 4500.00";
    private static final String SALARY = "18/09/26 SALARY CREDIT ACME CORP NEFT999 18/09/26 0.00 50000.00 54500.00";
    private static final String AMAZON = "20/09/26 AMAZON PAY INDIA UPI777777 20/09/26 250.00 0.00 54250.00";

    private String upload(String fileName, String... rows) {
        ApiResult upload = client.postMultipart(
                "/statements/upload", Map.of("accountId", accountId), "file", fileName,
                PdfFixtures.statementPdf("HDFC BANK Statement of Account", List.of(rows)));
        assertThat(upload.data().get("status").asText()).isEqualTo("READY_FOR_REVIEW");
        return upload.data().get("id").asText();
    }

    private String duplicateStatusOf(String statementId, int index) {
        return client.get("/statements/" + statementId + "/transactions").data().get(index).get("duplicateStatus").asText();
    }

    @Test
    void anOverlappingStatementsRepeatedRowsAreFlaggedAndSkippedOnConfirm() {
        String first = upload("first.pdf", SWIGGY, SALARY);
        // Staged while the first is still unconfirmed, so nothing can be flagged yet.
        String overlapping = upload("overlapping.pdf", SWIGGY, SALARY, AMAZON);
        assertThat(duplicateStatusOf(overlapping, 0)).isEqualTo("NOT_DUPLICATE");

        client.post("/statements/" + first + "/confirm", Map.of());

        ApiResult recheck = client.post("/statements/" + overlapping + "/duplicates/recheck", Map.of());
        assertThat(recheck.status()).isEqualTo(200);
        long duplicates = 0;
        for (var row : recheck.data()) {
            if (row.get("duplicateStatus").asText().equals("DUPLICATE")) {
                duplicates++;
                assertThat(row.get("duplicateReason").asText()).isEqualTo("EXACT_REFERENCE");
            }
        }
        assertThat(duplicates).isEqualTo(2);

        ApiResult confirm = client.post("/statements/" + overlapping + "/confirm", Map.of());
        assertThat(confirm.data().get("importedTransactionIds")).hasSize(1);
        assertThat(confirm.data().get("skippedDuplicateCount").asInt()).isEqualTo(2);
        assertThat(client.get("/transactions").data()).hasSize(3);
    }

    @Test
    void aFlaggedDuplicateCanBeKeptAnywayAndThenImports() {
        String first = upload("first.pdf", SWIGGY);
        client.post("/statements/" + first + "/confirm", Map.of());

        String second = upload("second.pdf", SWIGGY, AMAZON);
        assertThat(rowFor(second, "500").get("duplicateStatus").asText()).isEqualTo("DUPLICATE");

        String stagingId = rowFor(second, "500").get("id").asText();
        ApiResult keep = client.post("/statements/" + second + "/transactions/" + stagingId + "/keep-duplicate", Map.of());
        assertThat(keep.status()).isEqualTo(200);
        assertThat(keep.data().get("duplicateStatus").asText()).isEqualTo("NOT_DUPLICATE");
        assertThat(keep.data().get("duplicateOverridden").asBoolean()).isTrue();

        ApiResult confirm = client.post("/statements/" + second + "/confirm", Map.of());
        assertThat(confirm.data().get("importedTransactionIds")).hasSize(2);
        assertThat(confirm.data().get("skippedDuplicateCount").asInt()).isZero();
    }

    private com.fasterxml.jackson.databind.JsonNode rowFor(String statementId, String amount) {
        for (var row : client.get("/statements/" + statementId + "/transactions").data()) {
            if (row.get("amount").asDouble() == Double.parseDouble(amount)) {
                return row;
            }
        }
        throw new AssertionError("no staged row with amount " + amount);
    }

    @Test
    void aCategoryChosenOnceIsRememberedForTheSamePayeeAcrossRowsAndStatements() {
        String category = client.get("/categories").data().get(0).get("id").asText();
        String first = upload(
                "first.pdf",
                "15/09/26 SWIGGY BANGALORE UPI111111 15/09/26 500.00 0.00 4500.00",
                "16/09/26 SWIGGY BANGALORE UPI222222 16/09/26 300.00 0.00 4200.00",
                "17/09/26 AMAZON PAY INDIA UPI333333 17/09/26 250.00 0.00 3950.00");
        assertThat(rowFor(first, "300").get("suggestedCategoryId").isNull()).isTrue();

        client.put(
                "/statements/" + first + "/transactions/" + rowFor(first, "500").get("id").asText(),
                Map.of("transactionDate", "2026-09-15", "amount", 500, "categoryId", category, "transactionType", "EXPENSE"));

        // Editing a row must not move it: the list stays newest-first in statement order.
        var order = client.get("/statements/" + first + "/transactions").data();
        assertThat(order.get(0).get("amount").asDouble()).isEqualTo(250.0);
        assertThat(order.get(1).get("amount").asDouble()).isEqualTo(300.0);
        assertThat(order.get(2).get("amount").asDouble()).isEqualTo(500.0);

        // The second Swiggy row of the same statement picks it up straight away; Amazon is untouched.
        assertThat(rowFor(first, "300").get("suggestedCategoryId").asText()).isEqualTo(category);
        assertThat(rowFor(first, "250").get("suggestedCategoryId").isNull()).isTrue();

        // And the next statement for the same payee is pre-filled when it is staged.
        String second = upload("second.pdf", "20/09/26 SWIGGY BANGALORE UPI444444 20/09/26 410.00 0.00 3540.00");
        assertThat(rowFor(second, "410").get("suggestedCategoryId").asText()).isEqualTo(category);
    }

    @Test
    void aFailedStatementWhoseStoredFileVanishedCanBeRetriedByUploadingItAgain() throws Exception {
        byte[] unsupported = PdfFixtures.statementPdf("Totally Unknown Bank", List.of("matches no known bank at all"));
        String id = client.postMultipart("/statements/upload", Map.of("accountId", accountId), "file", "unknown.pdf", unsupported)
                .data().get("id").asText();

        // Simulate a redeploy wiping the ephemeral disk.
        java.nio.file.Path storage = java.nio.file.Path.of(System.getProperty("java.io.tmpdir"), "spendwise-it-storage");
        try (var files = java.nio.file.Files.walk(storage)) {
            files.filter(java.nio.file.Files::isRegularFile).forEach(f -> f.toFile().delete());
        }

        // Retry now fails cleanly with an explanation instead of an unexpected server error.
        ApiResult retry = client.post("/statements/" + id + "/retry", Map.of());
        assertThat(retry.status()).isEqualTo(200);
        assertThat(retry.data().get("status").asText()).isEqualTo("FAILED");
        assertThat(retry.data().get("errorMessage").asText()).contains("upload it again");

        // Uploading the same file again stores it afresh and reprocesses the same statement.
        ApiResult again = client.postMultipart("/statements/upload", Map.of("accountId", accountId), "file", "unknown.pdf", unsupported);
        assertThat(again.data().get("id").asText()).isEqualTo(id);
        assertThat(again.data().get("errorMessage").asText()).doesNotContain("upload it again").contains("isn't recognized");
        assertThat(client.get("/statements").data()).hasSize(1);
    }

    @Test
    void aStatementRowMatchingAHandTypedEntryIsFlaggedAndCanBeSkippedOrRestored() {
        client.post("/transactions", Map.of(
                "accountId", accountId, "transactionDate", "2026-09-15", "amount", 500, "currency", "INR",
                "description", "lunch", "transactionType", "EXPENSE"));
        String statement = upload("manual-match.pdf", SWIGGY, AMAZON);

        var flagged = rowFor(statement, "500");
        assertThat(flagged.get("duplicateStatus").asText()).isEqualTo("POSSIBLE_DUPLICATE");
        assertThat(flagged.get("duplicateReason").asText()).isEqualTo("MANUAL_ENTRY_MATCH");
        assertThat(rowFor(statement, "250").get("duplicateStatus").asText()).isEqualTo("NOT_DUPLICATE");

        String stagingId = flagged.get("id").asText();
        ApiResult skipped = client.post("/statements/" + statement + "/transactions/" + stagingId + "/skip", Map.of());
        assertThat(skipped.data().get("reviewStatus").asText()).isEqualTo("REJECTED");

        ApiResult restored = client.post("/statements/" + statement + "/transactions/" + stagingId + "/restore", Map.of());
        assertThat(restored.data().get("reviewStatus").asText()).isEqualTo("PENDING");

        client.post("/statements/" + statement + "/transactions/" + stagingId + "/skip", Map.of());
        ApiResult confirm = client.post("/statements/" + statement + "/confirm", Map.of());
        assertThat(confirm.data().get("importedTransactionIds")).hasSize(1);
        // the typed lunch plus the one imported row; the skipped duplicate was left out
        assertThat(client.get("/transactions").data()).hasSize(2);
    }

    @Test
    void rowsCanNoLongerBeSkippedOnceTheStatementIsImported() {
        String statement = upload("done.pdf", SWIGGY);
        String stagingId = rowFor(statement, "500").get("id").asText();
        client.post("/statements/" + statement + "/confirm", Map.of());

        ApiResult skip = client.post("/statements/" + statement + "/transactions/" + stagingId + "/skip", Map.of());

        assertThat(skip.status()).isEqualTo(400);
    }

    @Test
    void theStatementsListShowsTheNewestUploadFirst() {
        upload("older.pdf", SWIGGY);
        upload("newer.pdf", SWIGGY, SALARY);

        var list = client.get("/statements").data();

        assertThat(list.get(0).get("fileName").asText()).isEqualTo("newer.pdf");
        assertThat(list.get(1).get("fileName").asText()).isEqualTo("older.pdf");
    }

    @Test
    void aPasswordProtectedStatementAsksForThePasswordThenImportsOnceItIsGiven() {
        byte[] protectedPdf = PdfFixtures.encryptedStatementPdf("HDFC BANK Statement of Account", List.of(SWIGGY, AMAZON), "pw-for-test-only");

        ApiResult first = client.postMultipart("/statements/upload", Map.of("accountId", accountId), "file", "protected.pdf", protectedPdf);
        assertThat(first.data().get("status").asText()).isEqualTo("FAILED");
        assertThat(first.data().get("errorMessage").asText()).contains("password-protected");
        String id = first.data().get("id").asText();

        ApiResult wrong = client.post("/statements/" + id + "/retry", Map.of("password", "wrong-password"));
        assertThat(wrong.data().get("status").asText()).isEqualTo("FAILED");
        assertThat(wrong.data().get("errorMessage").asText()).contains("incorrect").doesNotContain("wrong-password");

        ApiResult right = client.post("/statements/" + id + "/retry", Map.of("password", "pw-for-test-only"));
        assertThat(right.data().get("status").asText()).isEqualTo("READY_FOR_REVIEW");
        assertThat(client.get("/statements/" + id + "/transactions").data()).hasSize(2);
        assertThat(right.data().toString()).doesNotContain("pw-for-test-only");
    }

    @Test
    void aPasswordGivenAtUploadTimeImportsAProtectedStatementInOneStep() {
        byte[] protectedPdf = PdfFixtures.encryptedStatementPdf("HDFC BANK Statement of Account", List.of(SWIGGY), "pw-for-test-only");

        ApiResult upload = client.postMultipart(
                "/statements/upload", Map.of("accountId", accountId, "password", "pw-for-test-only"), "file", "protected.pdf", protectedPdf);

        assertThat(upload.data().get("status").asText()).isEqualTo("READY_FOR_REVIEW");
    }

    @Test
    void uploadingAFailedProtectedStatementAgainWithThePasswordReprocessesIt() {
        byte[] protectedPdf = PdfFixtures.encryptedStatementPdf("HDFC BANK Statement of Account", List.of(SWIGGY), "pw-for-test-only");
        String id = client.postMultipart("/statements/upload", Map.of("accountId", accountId), "file", "p.pdf", protectedPdf)
                .data().get("id").asText();

        ApiResult again = client.postMultipart(
                "/statements/upload", Map.of("accountId", accountId, "password", "pw-for-test-only"), "file", "p.pdf", protectedPdf);

        assertThat(again.data().get("id").asText()).isEqualTo(id);
        assertThat(again.data().get("status").asText()).isEqualTo("READY_FOR_REVIEW");
    }

    private static final List<String> PAYTM_LINES = List.of(
            "30 AUG'26 - 29 SEP'26",
            "Passbook Payments History",
            "29 Sep", "10:05 PM", "Paid to Test Grocery", "UPI Ref No: 615023242614", "Tag:", "# Groceries",
            "Ujjivan Small Finance Bank - 82", "- Rs.110",
            "28 Sep", "12:44 PM", "Paid to Test Cafe", "UPI Ref No: 216815884724", "Tag:", "# Food",
            "UPI Lite - Rs.30");

    private String uploadPaytm(String fileName) {
        ApiResult upload = client.postMultipart(
                "/statements/upload", Map.of("accountId", accountId), "file", fileName,
                PdfFixtures.statementPdf("Paytm Statement for", PAYTM_LINES));
        assertThat(upload.data().get("status").asText()).isEqualTo("READY_FOR_REVIEW");
        return upload.data().get("id").asText();
    }

    @Test
    void aPaytmRowsFundingAccountCanBeMappedToTheUsersOwnAccountAndIsUsedOnConfirmAndRemembered() {
        String bobAccount = client.post("/accounts", Map.of("name", "BOB", "accountType", "BANK", "currency", "INR"))
                .data().get("id").asText();
        String statement = uploadPaytm("paytm.pdf");

        var grocery = rowFor(statement, "110");
        assertThat(grocery.get("sourceAccountLabel").asText()).isEqualTo("Ujjivan Small Finance Bank - 82");
        assertThat(grocery.get("accountId").isNull()).isTrue();
        assertThat(rowFor(statement, "30").get("sourceAccountLabel").asText()).isEqualTo("UPI Lite");

        ApiResult mapped = client.put("/statements/" + statement + "/source-accounts",
                Map.of("label", "Ujjivan Small Finance Bank - 82", "accountId", bobAccount));
        assertThat(mapped.status()).isEqualTo(200);
        assertThat(rowFor(statement, "110").get("accountId").asText()).isEqualTo(bobAccount);
        assertThat(rowFor(statement, "30").get("accountId").isNull()).isTrue();

        client.post("/statements/" + statement + "/confirm", Map.of());
        for (var transaction : client.get("/transactions").data()) {
            String expected = transaction.get("amount").asDouble() == 110 ? bobAccount : accountId;
            assertThat(transaction.get("accountId").asText()).isEqualTo(expected);
        }

    }

    @Test
    void aMappingIsRememberedSoALaterStatementWithTheSameLabelArrivesMapped() {
        String bobAccount = client.post("/accounts", Map.of("name", "BOB", "accountType", "BANK", "currency", "INR"))
                .data().get("id").asText();
        String first = uploadPaytm("paytm-1.pdf");
        client.put("/statements/" + first + "/source-accounts",
                Map.of("label", "Ujjivan Small Finance Bank - 82", "accountId", bobAccount));

        List<String> later = new java.util.ArrayList<>(PAYTM_LINES);
        later.set(4, "Paid to Another Shop");
        later.set(5, "UPI Ref No: 999000111222");
        ApiResult upload = client.postMultipart(
                "/statements/upload", Map.of("accountId", accountId), "file", "paytm-2.pdf",
                PdfFixtures.statementPdf("Paytm Statement for", later));
        String second = upload.data().get("id").asText();

        assertThat(rowFor(second, "110").get("accountId").asText()).isEqualTo(bobAccount);
        assertThat(rowFor(second, "30").get("accountId").isNull()).isTrue();
    }

    @Test
    void aMappingToSomeoneElsesAccountOrAnUnknownLabelIsRejected() {
        String statement = uploadPaytm("paytm.pdf");

        ApiResult unknownAccount = client.put("/statements/" + statement + "/source-accounts",
                Map.of("label", "UPI Lite", "accountId", java.util.UUID.randomUUID().toString()));
        assertThat(unknownAccount.status()).isEqualTo(404);

        ApiResult unknownLabel = client.put("/statements/" + statement + "/source-accounts",
                Map.of("label", "No Such Bank - 99", "accountId", accountId));
        assertThat(unknownLabel.status()).isEqualTo(404);
    }

    @Test
    void aStatementWhoseRowsCarryNoReferenceStagesRechecksAndConfirmsWithoutError() {
        // Bank of Baroda NEFT and standing-instruction rows have no UPI reference, so no row of this statement has one -
        // the duplicate lookup then runs with an empty reference list, which once hit the database as a NUL byte.
        ApiResult upload = client.postMultipart(
                "/statements/upload", Map.of("accountId", accountId), "file", "bob-no-reference.pdf",
                PdfFixtures.statementPdf("Statement of transactions in Savings Account 12345678901 in INR", List.of(
                        "https://www.bankofbaroda.bank.in Customer Care",
                        "01-07-2026 Opening Balance 14795.54 Cr",
                        "02-07-2026",
                        "NEFT/CMS123456/ACME CORP",
                        "5556.00 9239.46 Cr",
                        "05-07-2026 ACHDR/EMIDUE/1234567890/111397544160 100.00 9139.46 Cr")));
        assertThat(upload.status()).isEqualTo(200);
        assertThat(upload.data().get("status").asText()).as(upload.data().toString()).isEqualTo("READY_FOR_REVIEW");
        String statement = upload.data().get("id").asText();
        assertThat(rowFor(statement, "5556").get("duplicateStatus").asText()).isEqualTo("NOT_DUPLICATE");

        assertThat(client.post("/statements/" + statement + "/duplicates/recheck", Map.of()).status()).isEqualTo(200);
        assertThat(client.post("/statements/" + statement + "/confirm", Map.of()).status()).isEqualTo(200);
    }

    @Test
    void theSupportedBanksListComesFromTheRegisteredParsers() {
        ApiResult banks = client.get("/statements/supported-banks");

        assertThat(banks.status()).isEqualTo(200);
        assertThat(banks.data().toString()).contains("Bank of Baroda", "Paytm Wallet", "HDFC Bank");
    }

    private String uploadInto(String targetAccountId, String fileName, String... rows) {
        ApiResult upload = client.postMultipart(
                "/statements/upload", Map.of("accountId", targetAccountId), "file", fileName,
                PdfFixtures.statementPdf("HDFC BANK Statement of Account", List.of(rows)));
        assertThat(upload.data().get("status").asText()).isEqualTo("READY_FOR_REVIEW");
        return upload.data().get("id").asText();
    }

    private static final String MOVED_OUT = "14/12/26 MOVED OUT TO OTHER ACCOUNT XFER7001 14/12/26 10000.00 0.00 5000.00";
    private static final String MOVED_IN = "14/12/26 MOVED IN FROM OTHER ACCOUNT XFER7001 14/12/26 0.00 10000.00 20000.00";

    private com.fasterxml.jackson.databind.JsonNode transactionWithAmount(double amount, String transactionAccountId) {
        for (var transaction : client.get("/transactions").data()) {
            if (transaction.get("amount").asDouble() == amount && transaction.get("accountId").asText().equals(transactionAccountId)) {
                return transaction;
            }
        }
        throw new AssertionError("no transaction of " + amount + " in account " + transactionAccountId);
    }

    @Test
    void moneyMovedBetweenTwoOwnAccountsBecomesOneLinkedTransferNotIncomeAndSpending() {
        String savings = client.post("/accounts", Map.of("name", "Savings", "accountType", "BANK", "currency", "INR"))
                .data().get("id").asText();

        // The money-in side is imported first and, alone, looks like income.
        String creditStatement = uploadInto(savings, "in.pdf", MOVED_IN);
        client.post("/statements/" + creditStatement + "/confirm", Map.of());
        assertThat(transactionWithAmount(10000, savings).get("transactionType").asText()).isEqualTo("INCOME");

        // The money-out side of the same payment is not a repeated row: it is the other half of a transfer.
        String debitStatement = uploadInto(accountId, "out.pdf", MOVED_OUT);
        assertThat(duplicateStatusOf(debitStatement, 0)).isEqualTo("NOT_DUPLICATE");
        ApiResult confirm = client.post("/statements/" + debitStatement + "/confirm", Map.of());
        assertThat(confirm.data().get("importedTransactionIds")).hasSize(1);
        assertThat(confirm.data().get("skippedDuplicateCount").asInt()).isZero();

        var out = transactionWithAmount(10000, accountId);
        var in = transactionWithAmount(10000, savings);
        assertThat(out.get("transactionType").asText()).isEqualTo("TRANSFER_OUT");
        assertThat(in.get("transactionType").asText()).isEqualTo("TRANSFER_IN");
        assertThat(out.get("transferGroupId").asText()).isNotBlank().isEqualTo(in.get("transferGroupId").asText());
    }

    @Test
    void theOtherOrderPairsToo() {
        String savings = client.post("/accounts", Map.of("name", "Savings", "accountType", "BANK", "currency", "INR"))
                .data().get("id").asText();

        client.post("/statements/" + uploadInto(accountId, "out.pdf", MOVED_OUT) + "/confirm", Map.of());
        assertThat(transactionWithAmount(10000, accountId).get("transactionType").asText()).isEqualTo("EXPENSE");
        client.post("/statements/" + uploadInto(savings, "in.pdf", MOVED_IN) + "/confirm", Map.of());

        assertThat(transactionWithAmount(10000, accountId).get("transactionType").asText()).isEqualTo("TRANSFER_OUT");
        assertThat(transactionWithAmount(10000, savings).get("transactionType").asText()).isEqualTo("TRANSFER_IN");
    }

    @Test
    void thePairTransfersActionHasNothingToDoWhenEverythingIsAlreadyPaired() {
        client.post("/statements/" + upload("only.pdf", SWIGGY) + "/confirm", Map.of());

        ApiResult result = client.post("/transactions/pair-transfers", Map.of());

        assertThat(result.status()).isEqualTo(200);
        assertThat(result.data().get("paired").asInt()).isZero();
        assertThat(result.data().get("recovered").asInt()).isZero();
    }
}

