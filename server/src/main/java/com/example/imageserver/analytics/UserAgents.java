package com.example.imageserver.analytics;

import java.util.regex.Pattern;

/**
 * Turns a User-Agent header into coarse categories (browser, operating system, device type) and
 * recognizes bots. Deliberately simple: the dashboard only needs the big picture, and the full
 * User-Agent is never stored.
 */
final class UserAgents {

    private UserAgents() {
    }

    record Client(String browser, String os, String device) {
    }

    /** Crawlers, link previews, monitoring and HTTP libraries: these are not visitors. */
    private static final Pattern BOT = Pattern.compile(
            "bot|crawl|spider|slurp|scrape|facebookexternalhit|embedly|preview|headless|lighthouse"
                    + "|pingdom|uptime|monitor|curl|wget|python|java/|okhttp|go-http|httpclient|axios"
                    + "|node-fetch|postman|insomnia",
            Pattern.CASE_INSENSITIVE);

    static boolean isBot(String userAgent) {
        return userAgent == null || userAgent.isBlank() || BOT.matcher(userAgent).find();
    }

    static Client parse(String ua) {
        return new Client(browser(ua), os(ua), device(ua));
    }

    // Order matters: Edge and Opera also say "Chrome", Chrome also says "Safari".
    private static String browser(String ua) {
        if (ua.contains("Edg/") || ua.contains("EdgA/") || ua.contains("EdgiOS/")) return "Edge";
        if (ua.contains("OPR/") || ua.contains("Opera")) return "Opera";
        if (ua.contains("SamsungBrowser/")) return "Samsung Internet";
        if (ua.contains("Firefox/") || ua.contains("FxiOS/")) return "Firefox";
        if (ua.contains("Chrome/") || ua.contains("CriOS/")) return "Chrome";
        if (ua.contains("Safari/")) return "Safari";
        return "Other";
    }

    private static String os(String ua) {
        if (ua.contains("iPhone") || ua.contains("iPad") || ua.contains("iPod")) return "iOS";
        if (ua.contains("Android")) return "Android";
        if (ua.contains("CrOS")) return "ChromeOS";
        if (ua.contains("Windows")) return "Windows";
        if (ua.contains("Mac OS X") || ua.contains("Macintosh")) return "macOS";
        if (ua.contains("Linux")) return "Linux";
        return "Other";
    }

    private static String device(String ua) {
        if (ua.contains("iPad") || ua.contains("Tablet") || (ua.contains("Android") && !ua.contains("Mobile"))) {
            return "Tablet";
        }
        if (ua.contains("Mobi") || ua.contains("iPhone") || ua.contains("iPod")) return "Mobile";
        return "Desktop";
    }
}
