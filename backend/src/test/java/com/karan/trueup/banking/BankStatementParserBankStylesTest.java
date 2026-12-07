package com.karan.trueup.banking;

import com.karan.trueup.banking.BankStatementParser.Style;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Statements the way banks really export them, Indian banks in particular. */
class BankStatementParserBankStylesTest {

    private final BankStatementParser parser = new BankStatementParser();

    private static String csv(String... lines) {
        return String.join("\n", lines) + "\n";
    }

    private List<String> problemsFor(String csv, String currency, Style style) {
        try {
            parser.parse(csv, currency, style);
        } catch (InvalidStatementException ex) {
            return ex.getProblems();
        }
        throw new AssertionError("expected the statement to be rejected");
    }

    @Test
    void readsAnIndianBankExport_withAccountDetailsOnTop_andSeparateWithdrawalAndDepositColumns() {
        ParsedStatement statement = parser.parse(csv(
                "HDFC BANK Ltd.,,,,,,",
                "Account No :,50100123456789,,,,,",
                "Statement From : 01/11/2026 To : 30/11/2026,,,,,,",
                ",,,,,,",
                "Date,Narration,Chq./Ref.No.,Value Dt,Withdrawal Amt.,Deposit Amt.,Closing Balance",
                "03/11/26,UPI-RAZORPAY SETTLEMENT-HDFC0000123,N306230512345678,03/11/26,,\"1,23,456.78\",\"2,00,000.00\"",
                "04/11/26,NEFT DR-ICIC0001234-OFFICE RENT NOV,ICICN52026110412,04/11/26,\"45,000.00\",,\"1,55,000.00\"",
                "05/11/26,ACH D- GST PAYMENT,0000000012,05/11/26,1800.5,0.00,\"1,53,199.50\"",
                "********************,,,,,,",
                "STATEMENT SUMMARY :-,,,,,,",
                "Opening Balance,Dr Count,Cr Count,Debits,Credits,Closing Bal,",
                "\"76,543.22\",2,1,\"46,800.50\",\"1,23,456.78\",\"1,53,199.50\","), "INR", Style.BANK_DAY_FIRST);

        assertThat(statement.rows()).hasSize(3);

        ParsedRow settlement = statement.rows().get(0);
        assertThat(settlement.rowNumber()).isEqualTo(1);
        assertThat(settlement.date()).isEqualTo(LocalDate.of(2026, 11, 3));
        assertThat(settlement.description()).isEqualTo("UPI-RAZORPAY SETTLEMENT-HDFC0000123");
        assertThat(settlement.reference()).isEqualTo("N306230512345678");
        assertThat(settlement.amountMinor()).as("1,23,456.78 rupees in, as paise").isEqualTo(12_345_678L);

        assertThat(statement.rows().get(1).amountMinor()).as("a withdrawal is money out").isEqualTo(-4_500_000L);
        assertThat(statement.rows().get(2).amountMinor()).isEqualTo(-180_050L);
    }

    @Test
    void readsAnAmountColumnWithADrCrMarker_andMonthNames() {
        ParsedStatement statement = parser.parse(csv(
                "Txn Date,Value Date,Description,Ref No./Cheque No.,Amount,Dr/Cr,Balance",
                "03-Nov-2026,03-Nov-2026,BY TRANSFER-UPI/CR/123456/PAYTM,TRF123,2500.00,CR,10000.00",
                "04 Nov 2026,04 Nov 2026,TO TRANSFER-IMPS/P2A/AIRTEL,TRF124,799.00,DR,9201.00",
                "5-Nov-26,5-Nov-26,DEBIT CARD ANNUAL FEE,,Rs. 236.00,Dr,8965.00"), "INR", Style.BANK_DAY_FIRST);

        assertThat(statement.rows()).extracting(ParsedRow::amountMinor).containsExactly(250_000L, -79_900L, -23_600L);
        assertThat(statement.rows()).extracting(ParsedRow::date).containsExactly(
                LocalDate.of(2026, 11, 3), LocalDate.of(2026, 11, 4), LocalDate.of(2026, 11, 5));
        assertThat(statement.rows().get(2).reference()).isNull();
    }

    @Test
    void theSameNumbersMeanDifferentDays_inIndiaAndTheUnitedStates() {
        String file = csv("Date,Description,Amount", "03/04/2026,Deposit,10.00");

        assertThat(parser.parse(file, "INR", Style.BANK_DAY_FIRST).rows().get(0).date())
                .isEqualTo(LocalDate.of(2026, 4, 3));
        assertThat(parser.parse(file, "USD", Style.BANK_MONTH_FIRST).rows().get(0).date())
                .isEqualTo(LocalDate.of(2026, 3, 4));
        assertThat(Style.forCountry("IN")).isEqualTo(Style.BANK_DAY_FIRST);
        assertThat(Style.forCountry("GB")).isEqualTo(Style.BANK_DAY_FIRST);
        assertThat(Style.forCountry("US")).isEqualTo(Style.BANK_MONTH_FIRST);
    }

    @Test
    void stillReadsTheOriginalSimpleFormat() {
        ParsedStatement statement = parser.parse(csv(
                "date,description,amount,reference",
                "2026-11-15,STRIPE PAYOUT,96.80,po_demo",
                "2026-11-16,\"ACME, INC\",-12.50,"), "USD", Style.BANK_MONTH_FIRST);

        assertThat(statement.rows()).extracting(ParsedRow::amountMinor).containsExactly(9680L, -1250L);
        assertThat(statement.rows().get(0).reference()).isEqualTo("po_demo");
    }

    @Test
    void bracketsAndTrailingDrMeanMoneyOut_andTimesAreIgnored() {
        ParsedStatement statement = parser.parse(csv(
                "Transaction Date,Particulars,Amount",
                "15/11/2026 14:05:11,POS PURCHASE,(499.00)",
                "16/11/2026,ATM WDL,\"2,000.00 Dr\"",
                "17/11/2026,INTEREST,₹ 12.5 Cr"), "INR", Style.BANK_DAY_FIRST);

        assertThat(statement.rows()).extracting(ParsedRow::amountMinor).containsExactly(-49_900L, -200_000L, 1_250L);
    }

    @Test
    void aRowItCannotFullyRead_isReported_neverSilentlyDropped() {
        List<String> problems = problemsFor(csv(
                "Date,Narration,Withdrawal Amt.,Deposit Amt.",
                "31/02/2026,NOT A REAL DAY,100.00,",
                "05/11/2026,BOTH SIDES,100.00,50.00",
                "06/11/2026,NO AMOUNT AT ALL,,",
                "07/11/2026,ODD COMMAS,\"1,2,3.00\",",
                "08/11/2026,FINE,10.00,"), "INR", Style.BANK_DAY_FIRST);

        assertThat(problems).hasSize(4);
        assertThat(problems.get(0)).contains("Row 1").contains("date");
        assertThat(problems.get(1)).contains("Row 2").contains("both");
        assertThat(problems.get(2)).contains("Row 3").contains("no amount");
        assertThat(problems.get(3)).contains("Row 4").contains("not a plain number");
    }

    @Test
    void aFileWithNoRecognisableTable_isRejectedWithAHelpfulMessage() {
        List<String> problems = problemsFor(csv(
                "Some bank,,",
                "Foo,Bar,Baz",
                "1,2,3"), "INR", Style.BANK_DAY_FIRST);

        assertThat(problems).hasSize(1);
        assertThat(problems.get(0)).contains("header").contains("narration");
    }

    @Test
    void paiseBeyondTwoDecimals_areRefused_butTrailingZerosAreFine() {
        assertThat(parser.parse(csv("Date,Description,Amount", "05/11/2026,Deposit,1500.00"),
                "JPY", Style.BANK_DAY_FIRST).rows().get(0).amountMinor()).isEqualTo(1500L);

        List<String> problems = problemsFor(
                csv("Date,Description,Amount", "05/11/2026,Deposit,10.005"), "INR", Style.BANK_DAY_FIRST);
        assertThat(problems.get(0)).contains("2 decimal places");
    }
}
