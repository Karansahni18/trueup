package com.karan.trueup.banking;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class StatementFingerprintTest {

    private static final String LINUX =
            "date,description,amount,reference\n2023-12-01,AWS EMEA SARL,-12.30,\n";
    private static final String WINDOWS = LINUX.replace("\n", "\r\n");

    private static byte[] utf8(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    /** The same text, with the 3 invisible "this is UTF-8" bytes in front. */
    private static byte[] withMarker(String text) {
        byte[] body = utf8(text);
        byte[] result = new byte[body.length + 3];
        result[0] = (byte) 0xEF;
        result[1] = (byte) 0xBB;
        result[2] = (byte) 0xBF;
        System.arraycopy(body, 0, result, 3, body.length);
        return result;
    }

    private static String fingerprint(byte[] bytes) {
        return BankStatementService.fingerprint(bytes);
    }

    @Test
    void theUtf8MarkerDoesNotChangeTheFingerprint() {
        assertThat(fingerprint(withMarker(LINUX))).isEqualTo(fingerprint(utf8(LINUX)));
    }

    @Test
    void windowsAndLinuxLineEndingsGiveTheSameFingerprint() {
        assertThat(fingerprint(utf8(WINDOWS))).isEqualTo(fingerprint(utf8(LINUX)));
    }

    @Test
    void aMissingFinalNewLineDoesNotChangeTheFingerprint() {
        assertThat(fingerprint(utf8(LINUX.strip()))).isEqualTo(fingerprint(utf8(LINUX)));
    }

    @Test
    void differentContentGivesADifferentFingerprint() {
        assertThat(fingerprint(utf8(LINUX.replace("-12.30", "-12.31")))).isNotEqualTo(fingerprint(utf8(LINUX)));
    }

    @Test
    void theFingerprintIsA64CharacterSha256HexString() {
        assertThat(fingerprint(utf8(LINUX))).matches("[0-9a-f]{64}");
    }
}