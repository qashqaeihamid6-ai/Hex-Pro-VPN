package ir.hamid.xrayvpn;

import java.util.ArrayList;
import java.util.List;

/**
 * What a scanned QR code contains, classified for import: one or more
 * Xray share links (vless/vmess/trojan/ss/socks), a subscription URL,
 * or invalid content. Pure logic, unit-tested; the camera screen and
 * the paste/clipboard import both feed through here/LinkParser.
 */
public final class QrContent {

    public enum Kind { LINKS, SUBSCRIPTION, INVALID }

    public final Kind kind;
    public final List<String> links;      // for LINKS
    public final String subscriptionUrl;  // for SUBSCRIPTION

    private QrContent(Kind kind, List<String> links, String url) {
        this.kind = kind;
        this.links = links;
        this.subscriptionUrl = url;
    }

    public static QrContent parse(String raw) {
        List<String> links = new ArrayList<>();
        if (raw == null) return new QrContent(Kind.INVALID, links, "");
        String text = raw.trim();
        if (text.isEmpty()) return new QrContent(Kind.INVALID, links, "");
        String[] tokens = text.split("\\s+");
        // A lone http(s) URL is a subscription link.
        if (tokens.length == 1 && (tokens[0].startsWith("http://")
                || tokens[0].startsWith("https://"))) {
            return new QrContent(Kind.SUBSCRIPTION, links, tokens[0]);
        }
        for (String token : tokens) {
            String link = token.trim();
            if (!LinkParser.isShareLink(link)) continue;
            try {
                LinkParser.parse(link); // only import parseable configs
                links.add(link);
            } catch (Exception ignored) {
            }
        }
        if (!links.isEmpty()) return new QrContent(Kind.LINKS, links, "");
        return new QrContent(Kind.INVALID, links, "");
    }
}
