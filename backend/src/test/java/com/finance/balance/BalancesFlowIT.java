package com.finance.balance;

import com.fasterxml.jackson.databind.JsonNode;
import com.finance.support.ApiResult;
import com.finance.support.TestData;
import com.finance.support.TestHttpClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Balances end to end: an account's balance entered once, every transaction after it moving it, month by month. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("it")
class BalancesFlowIT {

    private static final String PASSWORD = "correcthorse123";

    @LocalServerPort
    private int port;

    private TestHttpClient client;
    private final LocalDate today = LocalDate.now();

    @BeforeEach
    void setUp() {
        client = signedIn("balances");
    }

    private TestHttpClient signedIn(String label) {
        TestHttpClient c = new TestHttpClient(port);
        c.primeCsrfToken();
        String email = TestData.uniqueEmail(label);
        c.post("/auth/register", Map.of("email", email, "password", PASSWORD, "fullName", "Balance Test"));
        c.post("/auth/login", Map.of("email", email, "password", PASSWORD));
        return c;
    }

    private JsonNode createAccount(TestHttpClient who, String name, String type, Object balance, LocalDate asOf, Object limit) {
        Map<String, Object> body = new HashMap<>(Map.of("name", name, "accountType", type, "currency", "INR"));
        if (balance != null) {
            body.put("currentBalance", balance);
        }
        if (asOf != null) {
            body.put("balanceAsOf", asOf.toString());
        }
        if (limit != null) {
            body.put("creditLimit", limit);
        }
        ApiResult created = who.post("/accounts", body);
        assertThat(created.status()).as(created.body().toString()).isEqualTo(200);
        return created.data();
    }

    private void transact(TestHttpClient who, String accountId, LocalDate date, int amount, String type) {
        assertThat(who.post("/transactions", Map.of(
                "accountId", accountId, "transactionDate", date.toString(), "amount", amount, "currency", "INR",
                "description", "test " + type, "transactionType", type)).status()).isEqualTo(200);
    }

    private JsonNode account(String id) {
        for (JsonNode a : client.get("/accounts").data()) {
            if (a.get("id").asText().equals(id)) {
                return a;
            }
        }
        throw new AssertionError("no account " + id);
    }

    private JsonNode overviewAccount(JsonNode overview, String id) {
        for (JsonNode a : overview.get("accounts")) {
            if (a.get("id").asText().equals(id)) {
                return a;
            }
        }
        throw new AssertionError("no account " + id + " in the overview");
    }

    @Test
    void aBalanceEnteredOnAnEarlierDateIsMovedByEveryLaterTransaction() {
        JsonNode created = createAccount(client, "Salary", "BANK", 10000, today.minusDays(10), null);
        String id = created.get("id").asText();
        assertThat(created.get("hasBalance").asBoolean()).isTrue();
        assertThat(created.get("currentBalance").asDouble()).isEqualTo(10000.0);

        transact(client, id, today.minusDays(5), 500, "EXPENSE");
        transact(client, id, today.minusDays(2), 2000, "INCOME");
        transact(client, id, today.minusDays(12), 9999, "EXPENSE"); // before the anchor: already inside it

        assertThat(account(id).get("currentBalance").asDouble()).isEqualTo(11500.0);
        assertThat(client.get("/accounts/" + id).data().get("currentBalance").asDouble()).isEqualTo(11500.0);
    }

    @Test
    void anAccountWithoutABalanceSaysSoAndIsAskedAbout() {
        String id = createAccount(client, "No balance yet", "BANK", null, null, null).get("id").asText();
        transact(client, id, today, 100, "EXPENSE");

        JsonNode listed = account(id);
        assertThat(listed.get("hasBalance").asBoolean()).isFalse();
        assertThat(listed.get("currentBalance").isNull()).isTrue();

        JsonNode overview = client.get("/balances").data();
        JsonNode view = overviewAccount(overview, id);
        assertThat(view.get("hasBalance").asBoolean()).isFalse();
        assertThat(view.get("closing").isNull()).isTrue();
        assertThat(view.get("moneyOut").asDouble()).as("the month's flows are still shown").isEqualTo(100.0);
        assertThat(overview.get("highlights").toString()).contains("NO_BALANCE");
        assertThat(overview.get("totals").get(0).get("accountsWithoutBalance").asInt()).isEqualTo(1);
    }

    @Test
    void restatingTheBalanceReanchorsEverythingFromThen() {
        String id = createAccount(client, "Salary", "BANK", 10000, today.minusDays(10), null).get("id").asText();
        transact(client, id, today.minusDays(5), 500, "EXPENSE");
        assertThat(account(id).get("currentBalance").asDouble()).isEqualTo(9500.0);

        ApiResult updated = client.put("/accounts/" + id, Map.of("name", "Salary", "currentBalance", 9000));
        assertThat(updated.status()).isEqualTo(200);
        assertThat(updated.data().get("currentBalance").asDouble()).as("the new figure is as of today").isEqualTo(9000.0);
        assertThat(updated.data().get("balanceAsOf").asText()).isEqualTo(today.toString());

        ApiResult renamed = client.put("/accounts/" + id, Map.of("name", "Salary account"));
        assertThat(renamed.data().get("currentBalance").asDouble()).as("a rename leaves the balance alone").isEqualTo(9000.0);
    }

    @Test
    void aCardsBalanceIsWhatIsOwedAndPayingItFromABankLowersBoth() {
        String bank = createAccount(client, "Bank", "BANK", 20000, today.minusDays(10), null).get("id").asText();
        JsonNode card = createAccount(client, "Travel card", "CREDIT_CARD", 4000, today.minusDays(10), 50000);
        String cardId = card.get("id").asText();
        assertThat(card.get("creditLimit").asDouble()).isEqualTo(50000.0);
        assertThat(card.get("availableCredit").asDouble()).isEqualTo(46000.0);

        transact(client, cardId, today, 1200, "EXPENSE"); // today, so it falls in the current month whatever day this runs
        assertThat(account(cardId).get("currentBalance").asDouble()).as("owed: 4000 + 1200").isEqualTo(5200.0);
        assertThat(account(cardId).get("availableCredit").asDouble()).isEqualTo(44800.0);
        assertThat(account(cardId).get("utilizationPercent").asDouble()).isEqualTo(10.4);

        assertThat(client.post("/transactions/transfer", Map.of(
                "fromAccountId", bank, "toAccountId", cardId, "transactionDate", today.toString(), "amount", 3000,
                "currency", "INR", "kind", "CARD_PAYMENT")).status()).isEqualTo(200);
        assertThat(account(cardId).get("currentBalance").asDouble()).as("owed: 5200 - 3000").isEqualTo(2200.0);
        assertThat(account(bank).get("currentBalance").asDouble()).as("20000 - 3000").isEqualTo(17000.0);

        JsonNode view = overviewAccount(client.get("/balances").data(), cardId);
        assertThat(view.get("spent").asDouble()).isEqualTo(1200.0);
        assertThat(view.get("cardPayments").asDouble()).isEqualTo(3000.0);
    }

    @Test
    void theMonthViewIsContinuousAndSpendingExcludesTransfersAndPayments() {
        YearMonth thisMonth = YearMonth.from(today);
        YearMonth lastMonth = thisMonth.minusMonths(1);
        // an anchor in the middle of last month, so both months have flows on either side of it
        LocalDate anchor = lastMonth.atDay(15);
        String bank = createAccount(client, "Bank", "BANK", 10000, anchor, null).get("id").asText();
        transact(client, bank, lastMonth.atDay(10), 400, "EXPENSE");   // before the anchor
        transact(client, bank, lastMonth.atDay(20), 600, "EXPENSE");   // after it
        transact(client, bank, thisMonth.atDay(1), 5000, "INCOME");

        JsonNode last = overviewAccount(client.get("/balances?month=" + lastMonth).data(), bank);
        JsonNode current = overviewAccount(client.get("/balances?month=" + thisMonth).data(), bank);

        assertThat(last.get("closing").asDouble()).as("10000 - 600").isEqualTo(9400.0);
        assertThat(last.get("opening").asDouble()).as("before the 400 was spent: 10000 + 400").isEqualTo(10400.0);
        assertThat(last.get("spent").asDouble()).isEqualTo(1000.0);
        assertThat(current.get("opening").asDouble()).as("last month's closing is this month's opening").isEqualTo(last.get("closing").asDouble());
        assertThat(current.get("closing").asDouble()).isEqualTo(14400.0);
        assertThat(current.get("spent").asDouble()).as("income is not spending").isEqualTo(0.0);
        assertThat(current.get("moneyIn").asDouble()).isEqualTo(5000.0);
        assertThat(current.get("trend")).hasSize(6);
        assertThat(current.get("trend").get(4).get("closing").asDouble()).isEqualTo(last.get("closing").asDouble());
    }

    @Test
    void totalsPerCurrencyAndTheHighlightsAreComputedFromTheFigures() {
        String bank = createAccount(client, "Bank", "BANK", 10000, today.minusDays(3), null).get("id").asText();
        String card = createAccount(client, "Small limit card", "CREDIT_CARD", 4000, today.minusDays(3), 5000).get("id").asText();
        transact(client, card, today.minusDays(1), 2000, "EXPENSE");

        JsonNode overview = client.get("/balances").data();
        JsonNode totals = overview.get("totals").get(0);
        assertThat(totals.get("currency").asText()).isEqualTo("INR");
        assertThat(totals.get("inAccounts").asDouble()).isEqualTo(10000.0);
        assertThat(totals.get("cardOwed").asDouble()).isEqualTo(6000.0);
        assertThat(totals.get("netPosition").asDouble()).isEqualTo(4000.0);
        assertThat(totals.get("totalLimit").asDouble()).isEqualTo(5000.0);
        assertThat(totals.get("utilizationPercent").asDouble()).isEqualTo(120.0);
        assertThat(overview.get("highlights").get(0).get("kind").asText()).as("the most serious first").isEqualTo("CARD_OVER_LIMIT");
        assertThat(overview.get("highlights").get(0).get("severity").asText()).isEqualTo("ALERT");
        assertThat(overview.get("highlights").get(0).get("accountId").asText()).isEqualTo(card);
        assertThat(bank).isNotBlank();
    }

    @Test
    void deletedTransactionsAndDeactivatedAccountsDoNotCount() {
        String id = createAccount(client, "Salary", "BANK", 10000, today.minusDays(10), null).get("id").asText();
        ApiResult expense = client.post("/transactions", Map.of(
                "accountId", id, "transactionDate", today.minusDays(5).toString(), "amount", 500, "currency", "INR",
                "description", "will be deleted", "transactionType", "EXPENSE"));
        assertThat(account(id).get("currentBalance").asDouble()).isEqualTo(9500.0);
        client.delete("/transactions/" + expense.data().get("id").asText());
        assertThat(account(id).get("currentBalance").asDouble()).isEqualTo(10000.0);

        client.delete("/accounts/" + id);
        for (JsonNode a : client.get("/balances").data().get("accounts")) {
            assertThat(a.get("id").asText()).isNotEqualTo(id);
        }
    }

    @Test
    void badBalanceAndLimitInputIsRefused() {
        Map<String, Object> base = new HashMap<>(Map.of("name", "X", "accountType", "BANK", "currency", "INR"));

        Map<String, Object> limitOnABank = new HashMap<>(base);
        limitOnABank.put("creditLimit", 1000);
        assertThat(client.post("/accounts", limitOnABank).status()).as("a bank has no credit limit").isEqualTo(400);

        Map<String, Object> future = new HashMap<>(base);
        future.put("currentBalance", 100);
        future.put("balanceAsOf", today.plusDays(2).toString());
        assertThat(client.post("/accounts", future).status()).as("a balance cannot be as of the future").isEqualTo(400);

        Map<String, Object> dateOnly = new HashMap<>(base);
        dateOnly.put("balanceAsOf", today.toString());
        assertThat(client.post("/accounts", dateOnly).status()).as("a date without a balance").isEqualTo(400);

        Map<String, Object> zeroLimit = new HashMap<>(Map.of("name", "Card", "accountType", "CREDIT_CARD", "currency", "INR"));
        zeroLimit.put("creditLimit", 0);
        assertThat(client.post("/accounts", zeroLimit).status()).isEqualTo(400);

        assertThat(client.get("/balances?month=" + YearMonth.from(today).plusMonths(1)).status()).as("a future month").isEqualTo(400);
        assertThat(client.get("/balances?month=not-a-month").status()).isEqualTo(400);
    }

    @Test
    void creditLimitCanBeAddedLaterAndRemoved() {
        String card = createAccount(client, "Card", "CREDIT_CARD", 1000, null, null).get("id").asText();
        assertThat(account(card).get("creditLimit").isNull()).isTrue();
        assertThat(account(card).get("utilizationPercent").isNull()).isTrue();

        ApiResult withLimit = client.put("/accounts/" + card, Map.of("name", "Card", "creditLimit", 20000));
        assertThat(withLimit.data().get("utilizationPercent").asDouble()).isEqualTo(5.0);
        ApiResult removed = client.put("/accounts/" + card, Map.of("name", "Card", "removeCreditLimit", true));
        assertThat(removed.data().get("creditLimit").isNull()).isTrue();
    }

    @Test
    void eachPersonSeesOnlyTheirOwnAccountsAndTheirOwnTotals() {
        createAccount(client, "Mine", "BANK", 10000, today, null);
        TestHttpClient stranger = signedIn("stranger");
        assertThat(stranger.get("/balances").data().get("accounts")).isEmpty();
        assertThat(stranger.get("/balances").data().get("totals")).isEmpty();
        assertThat(client.get("/balances").data().get("accounts")).hasSize(1);
    }

    @Test
    void balancesNeedASession() {
        TestHttpClient anonymous = new TestHttpClient(port);
        anonymous.primeCsrfToken();
        assertThat(anonymous.get("/balances").status()).isEqualTo(401);
    }
}
