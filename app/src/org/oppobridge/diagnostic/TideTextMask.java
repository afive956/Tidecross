package org.oppobridge.diagnostic;

import java.util.regex.Pattern;

/** Pure-Java masking helpers for the opt-in content archive; testable on a host JVM. */
final class TideTextMask {
    private static final Pattern OTP_HINT = Pattern.compile(
            "验证码|校验码|动态码|安全码|OTP|verification code|security code|passcode",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern OTP = Pattern.compile("(?<!\\d)\\d{4,8}(?!\\d)");
    private static final Pattern ID_NUMBER = Pattern.compile(
            "(?<![0-9A-Za-z])\\d{17}[0-9Xx](?![0-9A-Za-z])");
    private static final Pattern CARD_NUMBER = Pattern.compile("(?<!\\d)\\d{16,19}(?!\\d)");
    private static final Pattern MOBILE_NUMBER = Pattern.compile("(?<!\\d)1[3-9]\\d{9}(?!\\d)");
    private static final String MASK = "••••••";

    private TideTextMask() {
    }

    /** Mask common sensitive shapes before persistence; returns a new string. */
    static String redact(String input) {
        if (input == null || input.isEmpty()) return "";
        String value = ID_NUMBER.matcher(input).replaceAll(MASK);
        value = CARD_NUMBER.matcher(value).replaceAll(MASK);
        value = MOBILE_NUMBER.matcher(value).replaceAll(MASK);
        if (OTP_HINT.matcher(value).find()) {
            value = OTP.matcher(value).replaceAll(MASK);
        }
        return value;
    }

    static String truncate(String value, int max) {
        if (value == null) return "";
        if (value.length() <= max) return value;
        return value.substring(0, max) + "…";
    }
}
