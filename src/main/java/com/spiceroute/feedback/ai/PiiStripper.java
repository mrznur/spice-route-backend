package com.spiceroute.feedback.ai;

import java.util.regex.Pattern;

/**
 * Best-effort removal of common personal identifiers before AI processing.
 * Pattern-based redaction is not a guarantee of anonymisation.
 */
final class PiiStripper {
    private PiiStripper() {}

    private static final Pattern URL = Pattern.compile("(?i)\\b(?:https?://|www\\.)[^\\s<>]+");
    private static final Pattern EMAIL = Pattern.compile("[a-zA-Z0-9._%+\\-]+@[a-zA-Z0-9.\\-]+\\.[a-zA-Z]{2,}");
    private static final Pattern PHONE_BD = Pattern.compile("(?:\\+?880[\\s-]?)?0?1[3-9]\\d{8}");
    private static final Pattern PHONE_INTL = Pattern.compile("(?<!\\w)(?=(?:\\D*\\d){9,15}(?!\\d))\\+?\\d[\\d\\s().-]{7,}\\d(?!\\w)");
    private static final Pattern CREDIT_CARD = Pattern.compile("(?<!\\d)(?:\\d[ -]?){13,19}(?!\\d)");
    private static final Pattern IPV4 = Pattern.compile("(?<![\\d.])(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)(?:\\.(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)){3}(?![\\d.])");
    private static final Pattern GOVERNMENT_ID = Pattern.compile("(?i)(?:nid|national\\s+id|passport|birth\\s+registration|জাতীয়\\s+পরিচয়পত্র|জাতীয়\\s+পরিচয়পত্র|পাসপোর্ট|জন্ম\\s+নিবন্ধন)\\s*(?:number|no\\.?|নম্বর)?\\s*[:#-]?\\s*[a-z0-9-]{5,}");
    private static final Pattern DATE_OF_BIRTH = Pattern.compile("(?i)(?:date\\s+of\\s+birth|dob|জন্ম\\s+তারিখ)\\s*[:#-]?\\s*\\d{1,4}[./-]\\d{1,2}[./-]\\d{1,4}");
    private static final Pattern NAME_PHRASE = Pattern.compile(
            "(?:my\\s+name\\s+is|amar\\s+nam|আমার\\s+নাম)\\s+[A-Za-z\\u0980-\\u09FF]{2,}(?:\\s+[A-Za-z\\u0980-\\u09FF]{2,})?",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern ADDRESS_PHRASE = Pattern.compile(
            "(?i)(?:my\\s+address\\s+is|address\\s*[:=]|amar\\s+thikana|আমার\\s+ঠিকানা)\\s*[^,;.!?\\n]{5,100}");
    private static final Pattern SOCIAL_HANDLE = Pattern.compile("(?<![\\w.])@[A-Za-z0-9_]{2,}");

    static String strip(String text) {
        if (text == null || text.isBlank()) return "";
        String result = text;
        result = URL.matcher(result).replaceAll("[url]");
        result = EMAIL.matcher(result).replaceAll("[email]");
        result = GOVERNMENT_ID.matcher(result).replaceAll("[id]");
        result = DATE_OF_BIRTH.matcher(result).replaceAll("[date]");
        result = CREDIT_CARD.matcher(result).replaceAll("[number]");
        result = PHONE_BD.matcher(result).replaceAll("[phone]");
        result = IPV4.matcher(result).replaceAll("[ip]");
        result = PHONE_INTL.matcher(result).replaceAll("[phone]");
        result = NAME_PHRASE.matcher(result).replaceAll("[name]");
        result = ADDRESS_PHRASE.matcher(result).replaceAll("[address]");
        result = SOCIAL_HANDLE.matcher(result).replaceAll("[handle]");
        return result.trim();
    }
}
