package com.Orka.util;

import java.util.List;

/** The look of Orka's emails. Everything given to it is text: names are typed by people and must not become markup. */
public final class MailPage {
    private static final String FONT = "font-family:'Segoe UI',Roboto,Helvetica,Arial,sans-serif;";

    private MailPage() {
    }

    /** @param code shown large, or null; @param url where the button leads, or null for none */
    public static String html(String title, List<String> paragraphs, String code, String button, String url, String footer) {
        StringBuilder body = new StringBuilder();
        for (String paragraph : paragraphs) {
            if (paragraph != null && !paragraph.isBlank()) {
                body.append("<p style=\"margin:0 0 16px;font-size:15px;line-height:1.5;color:#1b2733\">").append(escape(paragraph)).append("</p>");
            }
        }
        if (code != null) {
            body.append("<p style=\"margin:8px 0 20px;padding:14px 0;text-align:center;font-size:30px;font-weight:700;letter-spacing:8px;color:#1b2733;background:#edf1f5;border-radius:8px\">").append(escape(code)).append("</p>");
        }
        if (url != null) {
            body.append("<p style=\"margin:8px 0 20px\"><a href=\"").append(escape(url)).append("\" style=\"display:inline-block;padding:11px 20px;font-size:15px;font-weight:600;color:#ffffff;background:#0a5fc2;border-radius:6px;text-decoration:none\">").append(escape(button)).append("</a></p>");
        }
        return "<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width\"><title>" + escape(title) + "</title></head>"
                + "<body style=\"margin:0;padding:24px 12px;background:#f3f5f8;" + FONT + "\"><table role=\"presentation\" align=\"center\" width=\"100%\" style=\"max-width:520px;margin:0 auto;background:#ffffff;border:1px solid #d5dde5;border-radius:10px\"><tr><td style=\"padding:26px 28px 12px;" + FONT + "\">"
                + "<p style=\"margin:0 0 20px;font-size:15px;font-weight:700;color:#0a5fc2\">Orka</p>"
                + "<h1 style=\"margin:0 0 14px;font-size:20px;line-height:1.3;color:#1b2733\">" + escape(title) + "</h1>" + body
                + "</td></tr></table><p style=\"max-width:520px;margin:14px auto 0;font-size:12px;line-height:1.5;color:#586776;text-align:center\">" + escape(footer) + "</p></body></html>";
    }

    static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }
}
