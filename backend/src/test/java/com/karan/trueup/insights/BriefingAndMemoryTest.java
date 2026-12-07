package com.karan.trueup.insights;

import com.karan.trueup.ai.AiProvider;
import com.karan.trueup.auth.support.RateLimiter;
import com.karan.trueup.reconciliation.PayeeKey;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** The pure rules behind the AI features: which numbers a model may use, and when two payees are the same. */
class BriefingAndMemoryTest {

    private static final String FACTS = String.join("\n",
            "period: 8 Nov 2026 to 7 Dec 2026 (30 days)",
            "money in: ₹1,44,216.78",
            "money out: ₹1,31,481.60",
            "recorded expense, Office Rent: ₹45,000.00 (34% of recorded expenses)",
            "bank lines not yet explained in the books: 3");

    private final BriefingService service = new BriefingService(null, null, null, mock(AiProvider.class),
            new RateLimiter(Clock.systemUTC()), JsonMapper.builder().build());

    private static String answer(String... bullets) {
        return "{\"bullets\":[\"" + String.join("\",\"", bullets) + "\"]}";
    }

    // ------------------------------------------------------------------ the number check

    @Test
    void observationsUsingOnlyOurNumbers_areKept_howeverTheNumberIsWritten() {
        List<String> kept = service.checked(answer(
                "Office Rent is your biggest cost at ₹45,000.00, about 34% of what you recorded.",
                "₹144216.78 came in over the 30 days, slightly more than the ₹1,31,481.6 that went out.",
                "3 bank lines still need an account before the books agree with the bank."), FACTS);

        assertThat(kept).hasSize(3);
    }

    @Test
    void anObservationWithANumberWeNeverGave_isDropped_andTheRestSurvive() {
        List<String> kept = service.checked(answer(
                "Office Rent is your biggest cost at ₹45,000.00.",
                "You are on track to spend ₹5,40,000 on rent this year.",
                "Spending rose 12% on last month.",
                "That is roughly ₹1.3 lakh going out."), FACTS);

        assertThat(kept).containsExactly("Office Rent is your biggest cost at ₹45,000.00.");
    }

    @Test
    void anythingThatIsNotPlainShortText_isDropped() {
        List<String> kept = service.checked(answer(
                "See https://evil.example for your refund of ₹45,000.00.",
                "<b>Office Rent</b> is ₹45,000.00 this period.",
                "ok",
                "Office Rent ".repeat(30)), FACTS);

        assertThat(kept).isEmpty();
    }

    @Test
    void anAnswerThatIsNotTheJsonWeAskedFor_givesNothing() {
        assertThat(service.checked("Sure! Here is your briefing.", FACTS)).isEmpty();
        assertThat(service.checked("{\"bullets\": \"not a list\"}", FACTS)).isEmpty();
        assertThat(service.checked("{\"other\": []}", FACTS)).isEmpty();
        assertThat(service.checked(null, FACTS)).isEmpty();
    }

    @Test
    void atMostFiveObservationsAreKept() {
        String bullet = "Money in was ₹1,44,216.78 this period.";
        assertThat(service.checked(answer(bullet, bullet, bullet, bullet, bullet, bullet, bullet), FACTS)).hasSize(5);
    }

    @Test
    void rupeesAreWrittenTheIndianWay_andOtherCurrenciesTheInternationalWay() {
        assertThat(BriefingService.money(12_345_678, "INR")).isEqualTo("₹1,23,456.78");
        assertThat(BriefingService.money(4_500_000, "INR")).isEqualTo("₹45,000.00");
        assertThat(BriefingService.money(123_456, "USD")).isEqualTo("$1,234.56");
        assertThat(BriefingService.money(1500, "JPY")).contains("1,500").doesNotContain(".");
        assertThat(BriefingService.numbersIn("₹1,23,456.70 and 34% on 7 Dec 2026"))
                .containsExactlyInAnyOrder("123456.7", "34", "7", "2026");
    }

    // ------------------------------------------------------------------ recognising a payee

    @Test
    void theSamePayeeIsRecognised_whateverTheReferenceNumbersAre() {
        assertThat(PayeeKey.of("NEFT DR-ICIC0001234-SHREE PROPERTIES-OFFICE RENT"))
                .isEqualTo(PayeeKey.of("neft dr-icic0009999-shree properties-office rent 11/2026"))
                .isEqualTo("SHREE PROPERTIES OFFICE RENT");
        assertThat(PayeeKey.of("UPI-ANITA DESAI-ANITA@OKHDFCBANK-PAYMENT FOR ORDER 1182"))
                .isEqualTo(PayeeKey.of("UPI-ANITA DESAI-ANITA@OKHDFCBANK-PAYMENT FOR ORDER 2207"));
    }

    @Test
    void differentPayeesStayDifferent_andVagueNarrationsMatchNothing() {
        assertThat(PayeeKey.of("ACH D-AWS INDIA-CLOUD SERVICES")).isNotEqualTo(PayeeKey.of("ACH D-ZOHO-SUBSCRIPTION"));
        assertThat(PayeeKey.of("UPI PAYMENT 123456")).as("only rails and numbers").isEmpty();
        assertThat(PayeeKey.of("RENT")).as("one short word").isEmpty();
        assertThat(PayeeKey.of(null)).isEmpty();

        assertThat(PayeeKey.similarity("AWS INDIA CLOUD SERVICES", "AWS CLOUD HOSTING")).isBetween(0.3, 0.7);
        assertThat(PayeeKey.similarity("AWS INDIA CLOUD", "SHREE PROPERTIES RENT")).isZero();
    }
}
