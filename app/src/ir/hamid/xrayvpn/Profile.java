package ir.hamid.xrayvpn;

public class Profile {
    public String name;
    public String link;
    public long ping; // ms, -1 unknown, -2 failed
    /** v5.0: subscription URL this profile came from; "" = manual. */
    public String source = "";

    public Profile(String name, String link, long ping) {
        this.name = name;
        this.link = link;
        this.ping = ping;
    }
}
