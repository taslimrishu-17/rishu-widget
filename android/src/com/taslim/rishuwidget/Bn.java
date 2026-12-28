package com.taslim.rishuwidget;

import java.util.Calendar;

/** Bangla digit / time formatting helpers. */
public final class Bn {
    private static final char[] DIGITS = {'০','১','২','৩','৪','৫','৬','৭','৮','৯'};

    private Bn() {}

    public static String num(long n) {
        String s = Long.toString(n);
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(c >= '0' && c <= '9' ? DIGITS[c - '0'] : c);
        }
        return b.toString();
    }

    /** e.g. "সকাল ৯:৩০", "রাত ১০:০৫" */
    public static String time(long ms) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(ms);
        int h = cal.get(Calendar.HOUR_OF_DAY);
        int m = cal.get(Calendar.MINUTE);
        String part;
        if (h < 4) part = "রাত";
        else if (h < 12) part = "সকাল";
        else if (h < 15) part = "দুপুর";
        else if (h < 18) part = "বিকাল";
        else if (h < 20) part = "সন্ধ্যা";
        else part = "রাত";
        int h12 = h % 12;
        if (h12 == 0) h12 = 12;
        String mm = m < 10 ? "0" + m : Integer.toString(m);
        StringBuilder mb = new StringBuilder();
        for (int i = 0; i < mm.length(); i++) mb.append(DIGITS[mm.charAt(i) - '0']);
        return part + " " + num(h12) + ":" + mb.toString();
    }

    /** e.g. "২৮ ডিসেম্বর, বিকাল ৩:০৫" */
    public static String dateTime(long ms) {
        String[] months = {"জানুয়ারি","ফেব্রুয়ারি","মার্চ","এপ্রিল","মে","জুন",
                "জুলাই","আগস্ট","সেপ্টেম্বর","অক্টোবর","নভেম্বর","ডিসেম্বর"};
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(ms);
        return num(cal.get(Calendar.DAY_OF_MONTH)) + " "
                + months[cal.get(Calendar.MONTH)] + ", " + time(ms);
    }

    /** Interval label, e.g. 90 -> "১ ঘণ্টা ৩০ মিনিট", 1440 -> "২৪ ঘণ্টা". */
    public static String interval(int minutes) {
        if (minutes < 60) return num(minutes) + " মিনিট";
        int h = minutes / 60;
        int m = minutes % 60;
        if (m == 0) return num(h) + " ঘণ্টা";
        return num(h) + " ঘণ্টা " + num(m) + " মিনিট";
    }
}
