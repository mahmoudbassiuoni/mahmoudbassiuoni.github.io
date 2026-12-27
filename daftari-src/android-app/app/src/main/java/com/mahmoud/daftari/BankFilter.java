package com.mahmoud.daftari;

import java.util.regex.Pattern;

/**
 * Decides whether a notification is a money movement. No Android imports, so the rules can be tested alone.
 * why() answers "" for "record it", or the reason it was left out.
 */
final class BankFilter {
    private BankFilter() { }

    static final String D = "[0-9\u0660-\u0669]";
    static final Pattern CUR = Pattern.compile("(EGP|E\\.G\\.P|(?<![A-Za-z])L\\.?E(?![A-Za-z])|جني[هة]|ج\\.\\s?م|جم(?!\\p{L})|pounds?)"
            // «بمبلغ 200» with no currency written (not a foreign one)
            + "|(?:مبلغ|amount(?: of)?)\\s*:?\\s*[0-9\u0660-\u0669][0-9\u0660-\u0669.,]*+(?!\\s*(?:USD|\\$|دولار|SAR|AED|ريال|درهم|يورو|EUR))", Pattern.CASE_INSENSITIVE);
    static final Pattern DIG = Pattern.compile(D);
    static final Pattern MOVE = Pattern.compile("(خصم|سحب|اضاف[ةه]|اضيف|ايداع|تحويل|حولت|شراء|مشتريات|سداد|دفع|استلام|استلمت|استقبال|استقبلت|ارسلت|وصلك|استرداد|debit|credit|transfer|withdraw|purchase|transaction|received|sent|payment|paid|deposit|refund|added|charged|spent)", Pattern.CASE_INSENSITIVE);
    // wording of something that already happened (not an offer, not a code to approve it)
    static final Pattern DONE = Pattern.compile("((?<![سهح]ي)تم(?:ت)?\\s+(?:عملية\\s+)?(?:خصم|سحب|اضاف|ايداع|تحويل|شراء|سداد|دفع|استلام|استقبال|رد|ارسال\\s+مبلغ)|(?:خصم|سحب|اضافة|ايداع|تحويل)\\s+مبلغ|استلمت|استقبلت|حولت|دفعت|سحبت"
            + "|debited|credited|successful|has been (?:sent|received|transferred|paid|charged|added|deducted)|you(?:'ve| have)? (?:received|sent|paid|transferred)|was (?:charged|used)|withdrawn)", Pattern.CASE_INSENSITIVE);
    static final Pattern PROMO = Pattern.compile("(%|عرض|عروض|اشترك|اربح|هدية|كوبون|offer|promo|discount|\\bwin\\b)", Pattern.CASE_INSENSITIVE);
    static final Pattern SMS = Pattern.compile("(mms|messag|\\bsms|truecaller)", Pattern.CASE_INSENSITIVE);
    static final Pattern SENDER = Pattern.compile("(bank|banque|ahly|nbe|cib|misr|qnb|agri|insta|wallet|cash|fawry|valu|telda|khazna|axis|alex|aaib|hsbc|faisal|adib|adcb|emirates|enbd|mashreq|saib|baraka|aibank|midbank|attijari|bdc|\\bbm\\b|\\bscb\\b|hdb|nbk|meeza|we ?pay|ميزة|البنك|بنك|محفظ|كاش|فوري|انستا|إنستا)", Pattern.CASE_INSENSITIVE);
    // a warning under a real message («لا تشارك رقمك السري مع أي حد»)
    static final Pattern WARN = Pattern.compile("(?:لا\\s*(?:تشارك|تقم بمشاركة|تفصح|تعط)|ما\\s*تشاركش|متشاركش|لن\\s*(?:نطلب|يطلب)|do\\s*not share|don['’]?t share|never share|will never ask)[^.!؟\\n]*", Pattern.CASE_INSENSITIVE);
    static final Pattern OTP_SURE = Pattern.compile("(\\bOTP\\b|one.?time (?:pass|code|pin)|verification code|(?:رمز|كود)\\s+(?:ال)?(?:تحقق|تاكيد|تفعيل|امان)|(?:الرقم|الرمز) السري (?:المتغير|المؤقت|لمرة)|لمرة واحدة)", Pattern.CASE_INSENSITIVE);
    static final Pattern OTP_MAYBE = Pattern.compile("(OTP|one.?time|verification|password|passcode|your code|code is|كود|رمز|كلمة ?(المرور|السر)|التحقق|لا ?تشارك|do not share)", Pattern.CASE_INSENSITIVE);

    static String norm(String t) {
        return t.replaceAll("[\u200B-\u200F\u202A-\u202E\u2066-\u2069\u0640\u064B-\u065F]", "").replaceAll("[أإآ]", "ا");
    }

    static boolean otp(String text) {
        String t = norm(text);
        if (OTP_SURE.matcher(WARN.matcher(t).replaceAll(" ")).find()) return true;
        return OTP_MAYBE.matcher(t).find() && !DONE.matcher(t).find();
    }

    static String why(String pkg, String title, String text) {
        if (text == null || text.length() < 12 || text.length() > 1200) return "len";
        if (otp(text)) return "otp";
        String t = norm(text);
        if (!DIG.matcher(t).find()) return "nodigit";
        if (!CUR.matcher(t).find()) return "nocur";
        if (!MOVE.matcher(t).find()) return "nomove";
        if (PROMO.matcher(t).find() && !DONE.matcher(t).find()) return "promo";
        if (SMS.matcher(pkg).find() && !SENDER.matcher(title == null ? "" : title).find()) return "sender";
        return "";
    }

    /** Left out, but close enough to money that the user should be able to see it and record it by hand. */
    static boolean worthShowing(String why, String pkg, String title, String text) {
        String t = text == null ? "" : norm(text);
        if (why.equals("promo")) return true;
        if (why.equals("sender")) return true;
        boolean bank = !SMS.matcher(pkg).find() || SENDER.matcher(title == null ? "" : title).find();
        if (why.equals("nocur")) return bank && MOVE.matcher(t).find();
        if (why.equals("nomove")) return bank;
        return false;
    }

    /** Long numbers (accounts, cards, phones) are cut to their last four digits before anything is kept. */
    static String mask(String text) {
        return text.replaceAll("[0-9\u0660-\u0669]{5,}([0-9\u0660-\u0669]{4})", "••••$1");
    }
}
