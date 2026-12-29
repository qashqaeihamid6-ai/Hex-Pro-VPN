import ir.hamid.xrayvpn.*;
import org.json.JSONObject;
public class TestMain {
    static int pass=0, fail=0;
    static void check(String name, boolean ok){ if(ok){pass++;System.out.println("PASS "+name);} else {fail++;System.out.println("FAIL "+name);} }
    public static void main(String[] a) throws Exception {
        String[] links = {
          "vless://11111111-2222-3333-4444-555555555555@example.com:443?security=reality&pbk=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA&sid=abcd&sni=www.microsoft.com&type=tcp#TestReality",
          "trojan://secretpass@example.com:443?security=tls&sni=example.com#Trojan1",
          "ss://YWVzLTI1Ni1nY206cGFzc3dvcmQ=@example.com:8388#SS1"
        };
        for (String l : links) {
            LinkParser.Parsed p = LinkParser.parse(l);
            check("parse "+p.protocol, p.outbound != null && p.port > 0);
            String cfg = ConfigBuilder.buildVpnConfig(p.outbound);
            check("vpn cfg "+p.protocol, new JSONObject(cfg).has("inbounds"));
        }
        String chain = ConfigBuilder.buildSocksChainConfig(18191);
        JSONObject cj = new JSONObject(chain);
        JSONObject out0 = cj.getJSONArray("outbounds").getJSONObject(0);
        check("socks chain outbound flat settings", "socks".equals(out0.getString("protocol"))
            && out0.getJSONObject("settings").getInt("port")==18191
            && "127.0.0.1".equals(out0.getJSONObject("settings").getString("address")));
        // v2.5 regression: current Xray core removed settings.servers/vnext
        // nesting; every generated outbound must use flat settings.
        check("socks chain no settings.servers", !out0.getJSONObject("settings").has("servers"));
        String[] flatLinks = {
          "vless://11111111-2222-3333-4444-555555555555@example.com:443?security=reality&pbk=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA&sid=abcd&sni=www.microsoft.com&type=tcp#R",
          "vmess://eyJ2IjoiMiIsInBzIjoiViIsImFkZCI6ImV4YW1wbGUuY29tIiwicG9ydCI6NDQzLCJpZCI6IjExMTExMTExLTIyMjItMzMzMy00NDQ0LTU1NTU1NTU1NTU1NSIsImFpZCI6MCwic2N5IjoiYXV0byIsIm5ldCI6InRjcCIsInR5cGUiOiJub25lIiwiaG9zdCI6IiIsInBhdGgiOiIiLCJ0bHMiOiJ0bHMiLCJzbmkiOiJleGFtcGxlLmNvbSJ9",
          "trojan://secretpass@example.com:443?security=tls&sni=example.com#T",
          "ss://YWVzLTI1Ni1nY206cGFzc3dvcmQ=@example.com:8388#S",
          "socks://user:pass@example.com:1080#K"
        };
        for (String l : flatLinks) {
            LinkParser.Parsed fp = LinkParser.parse(l);
            JSONObject fs = fp.outbound.getJSONObject("settings");
            check("flat settings "+fp.protocol, fs.has("address") && fs.has("port")
                && !fs.has("servers") && !fs.has("vnext"));
        }
        LinkParser.Parsed h2 = LinkParser.parse(
          "vless://11111111-2222-3333-4444-555555555555@example.com:443?security=tls&type=h2&path=%2Fh2&host=example.com&sni=example.com#H2");
        JSONObject h2ss = h2.outbound.getJSONObject("streamSettings");
        check("h2 transport migrated to xhttp stream-one",
            "xhttp".equals(h2ss.getString("network")) && !h2ss.has("httpSettings")
            && "stream-one".equals(h2ss.getJSONObject("xhttpSettings").getString("mode")));
        check("fatal config error detected", ScanPlan.isFatalConfigError(
            "config error: infra/conf: failed to build outbound config with tag proxy > "
            + "The feature SOCKS outbound \"settings.servers\" has been removed and migrated"));
        check("network failure not fatal config", !ScanPlan.isFatalConfigError("endpoint scan timeout"));
        check("tun inbound present", cj.getJSONArray("inbounds").getJSONObject(0).getString("protocol").equals("tun"));
        check("flag GB", NetUtil.flagEmoji("GB").length() >= 2);
        check("country fa GB", NetUtil.countryFa("GB").length() > 1);
        check("flag invalid", "🌐".equals(NetUtil.flagEmoji("")));
        // ScanPlan: staged fallback ladder (v2.1 scan/key fix)
        java.util.List<ScanPlan.Stage> masque = ScanPlan.stages("masque","balanced",false,false);
        check("masque stages=5 sni-first v3.1", masque.size()==5);
        check("stage1 sni-first h2 dual", masque.get(0).extraArgs.contains("--masque-sni") && masque.get(0).extraArgs.contains("--h2") && masque.get(0).extraArgs.toString().contains("android.chat.openai.com"));
        check("stage2 plain fallback", !masque.get(1).extraArgs.contains("--masque-sni") && !masque.get(1).extraArgs.contains("--fragment"));
        check("stage3 fragment retuned", masque.get(2).extraArgs.contains("--fragment-size") && masque.get(2).extraArgs.contains("100-200"));
        check("stage5 ironclad", masque.get(4).extraArgs.contains("ironclad")); check("later masque stages skip cached ring", masque.get(1).extraArgs.contains("--no-quick-reconnect") && masque.get(2).extraArgs.contains("--no-quick-reconnect"));
        check("stage budgets grow", masque.get(0).timeoutMs <= masque.get(2).timeoutMs
            && masque.get(2).timeoutMs <= masque.get(4).timeoutMs);
        check("auto masque sni-first stages", ScanPlan.stages("masque","balanced",false,true).size()==3);
        check("warp gfw stage", ScanPlan.stages("warp","balanced",false,false).get(1).extraArgs.contains("gfw"));
        check("register target masque", "masque".equals(ScanPlan.registerTarget("masque")));
        check("register target wg", "wg".equals(ScanPlan.registerTarget("warp")));
        check("identity file preserved name", "aether-masque.toml".equals(ScanPlan.identityFile("masque")));
        check("progress register fa", ScanPlan.progressFa("[*] registering identity") != null);
        check("progress cached fa", ScanPlan.progressFa("verifying cached gateway 1.2.3.4") != null);
        check("explain api blocked", ScanPlan.explainFailure("MASQUE","register failed api.cloudflareclient.com").contains("کلید"));
        check("explain no endpoint", ScanPlan.explainFailure("MASQUE","no usable WARP endpoint found").contains("endpoint"));
        // v2.2 Psiphon engines + auto ladder + log masking
        java.util.List<String> auto = ScanPlan.autoOrder(true);
        check("auto starts masque h2 (LML order)", "masque".equals(auto.get(0)) && "warp".equals(auto.get(1)));
        check("auto has warp-psiphon", auto.contains("warp-psiphon"));
        check("auto has psiphon-warp", auto.contains("psiphon-warp"));
        check("auto xray last", "xray".equals(auto.get(auto.size()-1)));
        check("auto no xray without profile", !ScanPlan.autoOrder(false).contains("xray"));
        check("psiphon needs no identity", !ScanPlan.needsIdentity("psiphon"));
        check("warp-psiphon needs identity", ScanPlan.needsIdentity("warp-psiphon"));
        check("psiphon stages cdn fallback", ScanPlan.stages("psiphon","balanced",false,false)
            .get(1).extraArgs.contains("cdn"));
        check("v3 psiphon cdn sets akamai first", ScanPlan.stages("psiphon","balanced",false,false).get(0).extraArgs.contains(PsiphonConfig.CDN_SETS) && PsiphonConfig.CDN_SETS.startsWith("psiphon-akamai"));
        check("v3 auto psiphon two capped stages", ScanPlan.stages("psiphon","balanced",false,true).size()==2 && ScanPlan.stages("psiphon","balanced",false,true).get(0).timeoutMs==45000);
        check("v3 overlay signature key", PsiphonConfig.overlayJson("psiphon").contains("ServerEntrySignaturePublicKey") && PsiphonConfig.overlayJson("psiphon").contains(PsiphonConfig.SERVER_ENTRY_SIGNATURE_KEY));
        check("v3 overlay fronted meek first", PsiphonConfig.overlayJson("warp-psiphon").contains("InitialLimitTunnelProtocols") && PsiphonConfig.overlayJson("warp-psiphon").contains("FRONTED-MEEK-CDN-OSSH"));
        check("v3.1 sni list auto first", ScanPlan.stages("masque","balanced",false,true).get(0).extraArgs.toString().contains("android.chat.openai.com") && ScanPlan.stages("masque","balanced",false,true).get(0).extraArgs.toString().contains("snapp.ir"));
        check("v3 known-good peers mobile masque", ScanPlan.knownGoodPeerStages("masque").size()==3 && ScanPlan.knownGoodPeerStages("masque").get(0).extraArgs.contains("162.159.198.2:443"));
        check("v3 known-good peers none warp", ScanPlan.knownGoodPeerStages("warp").isEmpty());
        check("v3 masque sni list", PsiphonConfig.MASQUE_SNIS.length==2 && "www.chess.com".equals(PsiphonConfig.MASQUE_SNIS[1]));
        check("psiphon-warp h2 stage", ScanPlan.stages("psiphon-warp","balanced",false,false)
            .get(0).extraArgs.contains("--h2"));
        check("warp-psiphon h2 stage", ScanPlan.stages("warp-psiphon","balanced",false,false)
            .get(0).extraArgs.contains("--h2"));
        check("progress psiphon fa", ScanPlan.progressFa("[*] psiphon connecting") != null);
        check("explain psiphon missing bin", ScanPlan.explainFailure("سایفون",
            "psiphon needs the psiphon-tunnel-core console client, and it was not found")
            .contains("سایفون"));
        String masked = ScanPlan.maskLog("private_key = abcdefghijklmnopqrstuvwxyz0123456789ABCD token: xyz "
            + "uuid 11111111-2222-3333-4444-555555555555 endpoint 162.159.192.1:2408");
        check("mask private key", !masked.contains("abcdefghijklmnopqrstuvwxyz0123456789ABCD"));
        check("mask uuid", !masked.contains("11111111-2222"));
        check("mask keeps endpoint", masked.contains("162.159.192.1:2408"));

        // v2.3 trace acceptance + identity files + failure classification
        NetUtil.Trace warpOn = NetUtil.parseTrace("ip=104.28.1.2\nloc=DE\nwarp=on\n");
        NetUtil.Trace warpOff = NetUtil.parseTrace("ip=185.1.2.3\nloc=IR\nwarp=off\n");
        check("parse trace ip/loc", warpOn != null && "DE".equals(warpOn.loc));
        check("masque accepts warp=on", NetUtil.traceAccepted("masque", warpOn));
        check("masque rejects warp=off", !NetUtil.traceAccepted("masque", warpOff));
        check("warp rejects warp=off", !NetUtil.traceAccepted("warp", warpOff));
        check("psiphon accepts warp=off", NetUtil.traceAccepted("psiphon", warpOff));
        check("psiphon-warp accepts warp=off", NetUtil.traceAccepted("psiphon-warp", warpOff));
        check("xray accepts warp=off", NetUtil.traceAccepted("xray", warpOff));
        check("trace without ip null", NetUtil.parseTrace("warp=on\n") == null);
        check("wg identity is base file", "aether.toml".equals(ScanPlan.identityFile("warp")));
        check("gool identity file", "aether-masque-gool.toml".equals(ScanPlan.identityFile("aether")));
        check("explain core exec death", ScanPlan.explainFailure("MASQUE",
            "core exited exec format error").contains("تشخیص"));
        check("explain bind conflict", ScanPlan.explainFailure("MASQUE",
            "address already in use").contains("پورت"));
        check("masque ironclad dual", masque.get(4).extraArgs.contains("--dual"));

        // v2.6 auto fast fallback + per-network memory + WG budgets
        java.util.List<ScanPlan.Stage> autoMasque = ScanPlan.stages("masque","thorough",false,true);
        check("auto masque fast stage 60s dual no fragment", autoMasque.size()==3 && autoMasque.get(0).timeoutMs==60000 && autoMasque.get(0).extraArgs.contains("--dual") && autoMasque.get(0).extraArgs.contains("--masque-sni") && autoMasque.get(2).extraArgs.contains("--fragment")); check("auto masque turbo h2", autoMasque.get(0).timeoutMs==60000
            && autoMasque.get(0).extraArgs.contains("turbo")
            && autoMasque.get(0).extraArgs.contains("--h2")
            && !autoMasque.get(0).extraArgs.contains("thorough")
            && !autoMasque.get(0).extraArgs.contains("ironclad"));
        check("auto psiphon-warp fast+fragment turbo", ScanPlan.stages("psiphon-warp","thorough",false,true).size()==2 && !ScanPlan.stages("psiphon-warp","thorough",false,true).get(0).extraArgs.contains("--fragment") && ScanPlan.stages("psiphon-warp","thorough",false,true).get(1).extraArgs.contains("--fragment")); check("auto psiphon-warp turbo", ScanPlan.stages("psiphon-warp","thorough",false,true).size()==2
            && ScanPlan.stages("psiphon-warp","thorough",false,true).get(0).extraArgs.contains("turbo"));
        check("auto gool single turbo", ScanPlan.stages("aether","thorough",false,true).size()==1
            && ScanPlan.stages("aether","thorough",false,true).get(0).extraArgs.contains("turbo"));
        check("auto warp thorough capped to balanced", ScanPlan.stages("warp","thorough",false,true).size()==1
            && ScanPlan.stages("warp","thorough",false,true).get(0).extraArgs.contains("balanced"));
        check("manual masque keeps ironclad", ScanPlan.stages("masque","balanced",false,false).size()==5
            && ScanPlan.stages("masque","balanced",false,false).get(4).extraArgs.contains("ironclad"));
        check("manual warp leads verified not thorough", ScanPlan.stages("warp","thorough",false,false)
            .get(0).extraArgs.contains("verified"));
        check("manual warp thorough budget exceeds core 250s", ScanPlan.stages("warp","thorough",false,false)
            .get(1).timeoutMs > 250000);
        check("scan deadline wg thorough", ScanPlan.scanDeadlineMs("warp","thorough")==250000);
        check("scan deadline masque turbo", ScanPlan.scanDeadlineMs("masque","turbo")==45000);
        check("zero candidate scan detected", ScanPlan.isZeroCandidateScan(
            "[-] scan deadline reached with no gateway"));
        check("zero candidate wg detected", ScanPlan.isZeroCandidateScan(
            "[-] no usable WireGuard endpoint found: prober: no clean endpoint found; rescanning shortly"));
        check("candidate found not zero scan", !ScanPlan.isZeroCandidateScan(
            "[+] candidate ok 162.159.199.2:8095 rtt=1.9s"));
        check("deadline with gateway not zero scan", !ScanPlan.isZeroCandidateScan(
            "[-] scan deadline reached"));
        java.util.List<String> memMobile = ScanPlan.autoOrder(false, "psiphon");
        check("remembered psiphon first on mobile", "psiphon".equals(memMobile.get(0))
            && memMobile.contains("masque") && memMobile.size()==6);
        java.util.List<String> memWifi = ScanPlan.autoOrder(true, "masque");
        check("remembered masque first on wifi", "masque".equals(memWifi.get(0))
            && "xray".equals(memWifi.get(memWifi.size()-1)));
        check("remembered warp-psiphon first", "warp-psiphon".equals(
            ScanPlan.autoOrder(false, "warp-psiphon").get(0)));
        check("unknown remembered ignored", "masque".equals(
            ScanPlan.autoOrder(false, "bogus").get(0)));
        check("remembered xray needs profile", "masque".equals(
            ScanPlan.autoOrder(false, "xray").get(0))
            && "xray".equals(ScanPlan.autoOrder(true, "xray").get(0)));
        check("diagnostics header dynamic version",
            "گزارش تشخیص خودکار Hex Pro VPN 2.6".equals(ScanPlan.diagnosticsHeader("2.6")));
        check("diagnostics header no hardcoded 2.3",
            !ScanPlan.diagnosticsHeader("2.6").contains("2.3"));
        check("network label mobile", ScanPlan.networkLabelFa("mobile").contains("موبایل"));
        // v2.6 Psiphon region mapping (all codes in core egress list)
        String egress = "AT AU BE CA CH CZ DE DK ES FR GB IE IN IT JP LT NL NO PL RO RS SE SG US";
        String[][] regions = ScanPlan.psiphonRegions();
        check("regions count auto+8", regions.length==9 && regions[0][0].isEmpty());
        for (String[] r : regions) {
            if (r[0].isEmpty()) continue;
            check("region code supported "+r[0], r[0].length()==2
                && r[0].equals(r[0].toUpperCase()) && egress.contains(r[0])
                && r[1].length()>1);
        }
        check("region US label", "آمریکا".equals(ScanPlan.regionLabelFa("US")));
        check("region CA label", "کانادا".equals(ScanPlan.regionLabelFa("CA")));
        check("region FR label", "فرانسه".equals(ScanPlan.regionLabelFa("FR")));
        check("region SE label", "سوئد".equals(ScanPlan.regionLabelFa("SE")));
        check("region CH label", "سوئیس".equals(ScanPlan.regionLabelFa("CH")));
        check("region applies psiphon modes", ScanPlan.usesPsiphonRegion("psiphon")
            && ScanPlan.usesPsiphonRegion("psiphon-warp")
            && ScanPlan.usesPsiphonRegion("warp-psiphon")
            && !ScanPlan.usesPsiphonRegion("masque")
            && !ScanPlan.usesPsiphonRegion("warp"));

        // v2.6 QR content handling
        QrContent qr1 = QrContent.parse(
            "vless://11111111-2222-3333-4444-555555555555@example.com:443?security=tls&type=ws#QR1");
        check("qr single vless", qr1.kind==QrContent.Kind.LINKS && qr1.links.size()==1);
        QrContent qrMulti = QrContent.parse(
            "trojan://secretpass@example.com:443#T1\n"
            + "ss://YWVzLTI1Ni1nY206cGFzc3dvcmQ=@example.com:8388#S1\n"
            + "socks://user:pass@example.com:1080#K1");
        check("qr multiple links", qrMulti.kind==QrContent.Kind.LINKS && qrMulti.links.size()==3);
        QrContent qrSub = QrContent.parse("https://example.com/sub?token=abc");
        check("qr subscription url", qrSub.kind==QrContent.Kind.SUBSCRIPTION
            && qrSub.subscriptionUrl.startsWith("https://"));
        check("qr invalid text", QrContent.parse("hello world").kind==QrContent.Kind.INVALID);
        check("qr empty invalid", QrContent.parse("  ").kind==QrContent.Kind.INVALID);
        check("qr null invalid", QrContent.parse(null).kind==QrContent.Kind.INVALID);
        check("qr broken link invalid", QrContent.parse("vless://not-a-real-config")
            .kind==QrContent.Kind.INVALID);
        // ZXing encode -> decode roundtrip (same decoder the app bundles)
        String qrPayload = "vless://11111111-2222-3333-4444-555555555555@example.com:443"
            + "?security=reality&pbk=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA&sid=abcd"
            + "&sni=www.microsoft.com&type=tcp#HexQR";
        com.google.zxing.common.BitMatrix matrix = new com.google.zxing.qrcode.QRCodeWriter()
            .encode(qrPayload, com.google.zxing.BarcodeFormat.QR_CODE, 240, 240);
        byte[] lum = new byte[240*240];
        for (int y=0;y<240;y++) for (int x=0;x<240;x++)
            lum[y*240+x] = (byte)(matrix.get(x,y) ? 0 : 255);
        String decoded = new com.google.zxing.qrcode.QRCodeReader().decode(
            new com.google.zxing.BinaryBitmap(new com.google.zxing.common.HybridBinarizer(
                new com.google.zxing.PlanarYUVLuminanceSource(lum,240,240,0,0,240,240,false))))
            .getText();
        check("zxing qr roundtrip", qrPayload.equals(decoded));
        check("qr roundtrip imports as link", QrContent.parse(decoded).kind==QrContent.Kind.LINKS);
        // v2.7 UI restructure: advanced page data sources stay intact
        check("v27 scanFa turbo", "سریع".equals(ScanPlan.scanFa("turbo")));
        check("v27 scanFa balanced default", "متعادل".equals(ScanPlan.scanFa("balanced")));
        check("v27 scanFa thorough", "کامل".equals(ScanPlan.scanFa("thorough")));
        check("v27 scanFa verified", "تأییدشده".equals(ScanPlan.scanFa("verified")));
        String[][] regionsV27 = ScanPlan.psiphonRegions();
        check("v27 regions count 9 auto first", regionsV27.length==9 && regionsV27[0][0].isEmpty());
        check("v27 region label NL", "هلند".equals(ScanPlan.regionLabelFa("NL")));
        check("v27 region label auto", ScanPlan.regionLabelFa("").contains("خودکار"));
        check("v27 diagnostics header 2.7",
            ScanPlan.diagnosticsHeader("2.7").contains("Hex Pro VPN 2.7"));
        // v2.8 speed: mobile auto order, region caps, peer stage
        check("mobile no-memory starts psiphon-warp", "psiphon-warp".equals(
            ScanPlan.autoOrder(false, "", "mobile").get(0)));
        check("wifi no-memory starts masque", "masque".equals(
            ScanPlan.autoOrder(false, "", "wifi").get(0)));
        check("mobile remembered wins", "masque".equals(
            ScanPlan.autoOrder(false, "masque", "mobile").get(0)));
        check("region cap auto psiphon 15s", ScanPlan.regionFirstPassCapMs("psiphon", true)==15000);
        check("region cap auto chained 30s", ScanPlan.regionFirstPassCapMs("psiphon-warp", true)==30000);
        check("region cap manual psiphon 45s", ScanPlan.regionFirstPassCapMs("psiphon", false)==45000);
        check("region cap manual chained 75s", ScanPlan.regionFirstPassCapMs("warp-psiphon", false)==75000);
        check("valid peer v4", ScanPlan.isValidPeer("162.159.199.2:443"));
        check("valid peer v6", ScanPlan.isValidPeer("[2606:4700:103::bc72:63cd]:443"));
        check("invalid peer host", !ScanPlan.isValidPeer("example.com:443"));
        check("invalid peer empty", !ScanPlan.isValidPeer(""));
        check("invalid peer port", !ScanPlan.isValidPeer("1.2.3.4:99999"));
        ScanPlan.Stage peer = ScanPlan.peerStage("psiphon-warp", "[2606:4700:103::bc72:63cd]:443");
        check("peer stage pow args", peer != null && peer.extraArgs.contains("--peer")
            && peer.extraArgs.contains("--dual") && peer.timeoutMs==30000);
        check("peer stage none for psiphon", ScanPlan.peerStage("psiphon", "1.2.3.4:443")==null);
        check("peer stage none bad peer", ScanPlan.peerStage("masque", "junk")==null);
        check("auto psiphon caps shortened", ScanPlan.stages("psiphon","balanced",false,true).get(0).timeoutMs==45000);
        check("diagnostics header 2.8", ScanPlan.diagnosticsHeader("2.8").contains("Hex Pro VPN 2.8"));
        // v2.9 i18n: Persian default passthrough, English table lookup
        I18n.EN = false;
        check("i18n fa passthrough", "موتورها".equals(I18n.t("موتورها")));
        check("i18n fa null", I18n.t(null)==null);
        I18n.EN = true;
        check("i18n en nav engines", "Engines".equals(I18n.t("موتورها")));
        check("i18n en nav speed", "Speed test".equals(I18n.t("تست سرعت")));
        check("i18n en nav guide", "Guide".equals(I18n.t("راهنما")));
        check("i18n en nav profile", "Profile".equals(I18n.t("پروفایل")));
        check("i18n en nav log", "Log".equals(I18n.t("لاگ")));
        check("i18n en auto", "Auto".equals(I18n.t("خودکار")));
        check("i18n en psiphon", "Psiphon".equals(I18n.t("سایفون")));
        check("i18n en fallback unknown", "ناموجود".equals(I18n.t("ناموجود")));
        check("i18n table size >300", I18n.tableSize()>300);
        check("i18n has region de", I18n.has("آلمان"));
        I18n.EN = false;
        check("diagnostics header 2.9", ScanPlan.diagnosticsHeader("2.9").contains("Hex Pro VPN 2.9"));

        // v3.1 Firefox + arman WARP ideas
        check("firefox session token valid", FirefoxAuth.isSessionToken("a".repeat(64)));
        check("firefox session token invalid", !FirefoxAuth.isSessionToken("xyz"));
        byte[][] creds = FirefoxAuth.sessionCredentials("00".repeat(32));
        check("firefox hkdf id 32", creds[0].length==32 && creds[1].length==32);
        String hawk = FirefoxAuth.hawkHeader("POST", FirefoxAuth.FXA_API+"/oauth/token", "{}", creds[0], creds[1], 1700000000L, "nonce123");
        check("firefox hawk header", hawk.startsWith("Hawk id=\"") && hawk.contains("mac=\""));
        check("firefox signin url", FirefoxAuth.signInUrl().contains("oauth_webchannel_v1"));
        check("firefox channel js login", FirefoxAuth.CHANNEL_JS.contains("fxaccounts:login"));
        String srvJson = "{\"data\":[{\"code\":\"US\",\"name\":\"United States\",\"locked\":false,\"cities\":[{\"servers\":[{\"hostname\":\"us.example\",\"port\":2499},{\"hostname\":\"q.example\",\"quarantined\":true}]}]},{\"code\":\"DE\",\"locked\":true,\"cities\":[{\"servers\":[{\"hostname\":\"de.example\"}]}]}]}";
        java.util.List<FirefoxServers.Server> srvs = FirefoxServers.parse(srvJson);
        check("v42 firefox all countries kept incl locked", srvs.size()==3);
        check("v42 locked flag", srvs.get(2).locked && !srvs.get(0).locked);
        check("v42 quarantined flagged not candidate",
                FirefoxServers.candidates(srvs,"","").stream().noneMatch(s->s.quarantined));
        check("v42 auto free before locked",
                "US".equals(FirefoxServers.candidates(srvs,"","").get(0).country));
        check("v42 explicit locked country tried",
                FirefoxServers.candidates(srvs,"DE","").size()==1);
        check("v42 explicit missing country empty",
                FirefoxServers.candidates(srvs,"FR","").isEmpty());
        check("firefox candidates remembered first", FirefoxServers.candidates(srvs,"","us.example:2499").get(0).hostname.equals("us.example"));
        FirefoxAuth.Pass fpass = new FirefoxAuth.Pass();
        java.util.Map<String,String> qh = new java.util.HashMap<>();
        qh.put("x-quota-limit","53687091200"); qh.put("x-quota-remaining","26843545600");
        FirefoxAuth.parseQuota(fpass, qh);
        check("firefox quota parse", fpass.quotaRemaining==26843545600L && FirefoxAuth.quotaText(fpass).contains("25.0"));
        check("sni list android first", "android.chat.openai.com".equals(SniProbe.SNI_LIST[0]));
        check("sni list iran names", SniProbe.sniListArg().contains("digikala.com"));
        check("firefox needs no warp identity", !ScanPlan.needsIdentity("firefox"));
        check("mtu 1280", ConfigBuilder.MTU==1280);
        check("psiphon iran sni documented", PsiphonConfig.CDN_SNI_IRAN[0].equals("snapp.ir"));
        check("v32 stage label guardian", FirefoxAuth.stageLabelFa("guardian").contains("Guardian"));
        check("v32 describe stage+code", FirefoxAuth.describe("guardian",451,"x").startsWith("[firefox:guardian]") && FirefoxAuth.describe("guardian",451,"x").contains("451"));
        check("v32 retry 503 not 451", FirefoxAuth.shouldRetry(503) && !FirefoxAuth.shouldRetry(451) && !FirefoxAuth.shouldRetry(429));
        check("v32 connect status parse", FirefoxProxy.parseStatus("HTTP/1.1 200 Connection Established")==200 && FirefoxProxy.parseStatus("HTTP/1.1 401 Unauthorized")==401 && FirefoxProxy.parseStatus(null)==0);
        check("v32 i18n stage en", I18n.has("مجوز فایرفاکس (Guardian)") && I18n.has("خانواده‌ی سایفون"));
        // v3.3 issue fixes
        check("v33 compat join list", "a,b".equals(Compat.join(",", java.util.Arrays.asList("a","b"))));
        check("v33 compat join array", "a/b".equals(Compat.join("/", new String[]{"a","b"})));
        check("v33 compat b64 roundtrip", "hi".equals(new String(Compat.b64UrlDecode(Compat.b64("hi".getBytes("UTF-8"))), "UTF-8")));
        check("v33 compat waitfor true", Compat.waitFor(new ProcessBuilder("true").start(), 5, java.util.concurrent.TimeUnit.SECONDS));
        check("v33 nonjson describe keeps code", FirefoxAuth.describe("token",406,"non-json").contains("406"));
        check("v33 i18n firefox panel en", I18n.has("هنوز وارد حساب موزیلا نشده‌ای") || I18n.has("هنوز وارد حساب موزیلا نشده ای"));
        // v3.4 Firefox TLS trust (GlobalSign Root E46 missing on old Android)
        java.util.List<java.security.cert.X509Certificate> cas = FirefoxTls.bundledCas();
        check("v34 bundled ca count", cas.size()==2);
        check("v34 root e46 subject", cas.get(0).getSubjectX500Principal().getName().contains("GlobalSign Root E46"));
        check("v34 root e46 fingerprint", FirefoxTls.sha256Hex(cas.get(0)).equals("cbb9c44d84b8043e1050ea31a69f514955d7bfd2e2c6b49301019ad61d9f5058"));
        check("v34 root r46 subject", cas.get(1).getSubjectX500Principal().getName().contains("GlobalSign Root R46"));
        check("v34 root r46 fingerprint", FirefoxTls.sha256Hex(cas.get(1)).equals("4fa3126d8d3a11d1c4855a4f807cbad6cf919d3a5a88b03bea2c6372d93c40c9"));
        check("v34 roots self-signed", cas.get(0).getIssuerX500Principal().equals(cas.get(0).getSubjectX500Principal()) && cas.get(1).getIssuerX500Principal().equals(cas.get(1).getSubjectX500Principal()));
        boolean chainOk = true;
        try { cas.get(1).verify(cas.get(1).getPublicKey()); cas.get(0).verify(cas.get(0).getPublicKey()); }
        catch (Exception e) { chainOk = false; }
        check("v34 ca chain verifies", chainOk);
        check("v34 composite tm issuers", FirefoxTls.compositeTrustManager().getAcceptedIssuers().length > 2);
        check("v34 socket factory", FirefoxTls.socketFactory() != null);
        // v3.4 bug-list round
        LinkParser.Parsed slashQ = LinkParser.parse("vless://11111111-2222-3333-4444-555555555555@example.com:443/?security=tls&type=ws#SlashQ");
        check("v34 link slash-question port", slashQ.port==443);
        LinkParser.Parsed plus = LinkParser.parse("trojan://pa+ss@example.com:443?security=tls#Plus");
        check("v34 password plus kept", plus.outbound.getJSONObject("settings").getString("password").contains("+"));
        LinkParser.Parsed ai = LinkParser.parse("trojan://secret@example.com:443?security=tls&allowInsecure=1#AI");
        check("v34 allowInsecure not emitted", !ai.outbound.toString().contains("allowInsecure"));
        String ffCfg = ConfigBuilder.buildSocksChainConfig(18192, true);
        check("v34 firefox tcp dns", ffCfg.contains("tcp://1.1.1.1") && ffCfg.contains("tcp://8.8.8.8"));
        check("v34 psiphon failure not progress", !ScanPlan.explainFailure("سایفون","timeout").contains("در حال اتصال سایفون"));
        java.util.List<ScanPlan.Stage> autoM = ScanPlan.stages("masque","balanced",false,true);
        boolean timeoutsOk = true; for (ScanPlan.Stage s: autoM) if (s.timeoutMs < 60000) timeoutsOk=false;
        check("v34 auto masque timeouts >=60s", timeoutsOk);
        check("v34 i18n unlimited", I18n.has("نامحدود"));
        check("v34 pingMedian empty -1", NetUtil.pingMedian(1,0)==-1);
        // v4.0 country latency model
        check("v40 band green", CountryLatency.band(99)==0 && CountryLatency.band(149)==0);
        check("v40 band yellow", CountryLatency.band(150)==1 && CountryLatency.band(299)==1);
        check("v40 band red", CountryLatency.band(300)==2);
        check("v40 band gray", CountryLatency.band(-1)==3 && CountryLatency.band(-2)==3);
        CountryLatency.Entry e1=new CountryLatency.Entry("NL"); e1.ms=107;
        CountryLatency.Entry e2=new CountryLatency.Entry("JP"); e2.ms=-1;
        CountryLatency.Entry e3=new CountryLatency.Entry("BG"); e3.ms=99;
        java.util.List<CountryLatency.Entry> cl=java.util.Arrays.asList(e1,e2,e3);
        java.util.Collections.sort(cl, CountryLatency::compare);
        check("v40 sort fastest first failed last", cl.get(0).code.equals("BG") && cl.get(2).code.equals("JP"));
        check("v40 search en", CountryLatency.matches("NL","nether"));
        check("v40 search code", CountryLatency.matches("NL","nl"));
        check("v40 search fa", CountryLatency.matches("NL","هلند"));
        check("v40 auto name", CountryLatency.name("",true).equals("Automatic"));
        check("v40 flag", CountryLatency.flagEmoji("NL").length()>0);
        check("v40 i18n nav", I18n.has("خانه") && I18n.has("ابزارها") && I18n.has("تنظیمات"));
        // v4.1 preview home + Firefox tab i18n
        check("v41 i18n smart", I18n.has("انتخاب هوشمند") && I18n.has("پیشنهادی"));
        check("v41 i18n editor", I18n.has("موتورهای اتصال") && I18n.has("۳ روش") && I18n.has("۲ روش"));
        check("v41 i18n apply", I18n.has("تأیید ") && I18n.has("تأیید انتخاب"));
        check("v41 i18n hero", I18n.has("انتخاب هوشمند مسیر اتصال") && I18n.has("موتور انتخاب‌شده · "));
        check("v41 i18n firefox tab", I18n.has("اتصال با فایرفاکس") && I18n.has("تنظیمات اتصال فایرفاکس") && I18n.has("فایرفاکس"));
        // v4.3 Firefox Google sign-in policy + LML-inspired speed/UI
        check("v43 nav mozilla ok", FirefoxLoginPolicy.navigationAllowed(
            "https://accounts.firefox.com/?context=oauth_webchannel_v1"));
        check("v43 nav google oauth ok", FirefoxLoginPolicy.navigationAllowed(
            "https://accounts.google.com/o/oauth2/v2/auth?client_id=x"));
        check("v43 nav google http blocked", !FirefoxLoginPolicy.navigationAllowed(
            "http://accounts.google.com/o/oauth2/v2/auth"));
        check("v43 nav google lookalike blocked", !FirefoxLoginPolicy.navigationAllowed(
            "https://accounts.google.com.evil.example/o/oauth2"));
        check("v43 nav google subdomain blocked", !FirefoxLoginPolicy.navigationAllowed(
            "https://evil.accounts.google.com/"));
        check("v43 nav mozilla lookalike blocked", !FirefoxLoginPolicy.navigationAllowed(
            "https://accounts.firefox.com.evil.example/"));
        check("v43 nav userinfo trick blocked", !FirefoxLoginPolicy.navigationAllowed(
            "https://accounts.firefox.com@evil.example/"));
        check("v43 nav other provider blocked", !FirefoxLoginPolicy.navigationAllowed(
            "https://appleid.apple.com/auth/authorize"));
        check("v43 bridge only accounts origin",
            FirefoxLoginPolicy.bridgeAllowed("https://accounts.firefox.com/oauth")
            && !FirefoxLoginPolicy.bridgeAllowed("https://accounts.google.com/")
            && !FirefoxLoginPolicy.bridgeAllowed("https://www.mozilla.org/")
            && !FirefoxLoginPolicy.bridgeAllowed(
                "https://accounts.firefox.com@evil.example/"));
        check("v43 google url detect", FirefoxLoginPolicy.isGoogleOAuthUrl(
            "https://accounts.google.com/signin/oauth/error")
            && !FirefoxLoginPolicy.isGoogleOAuthUrl(
                "https://accounts.firefox.com/"));
        check("v43 google block by text", FirefoxLoginPolicy.looksLikeGoogleBlock(
            "https://accounts.google.com/signin/oauth/error",
            "Error 403: disallowed_useragent"));
        check("v43 google block by policy text", FirefoxLoginPolicy.looksLikeGoogleBlock(
            "https://accounts.google.com/o/oauth2/v2/auth",
            "This browser or app may not be secure."));
        check("v43 google normal page not block", !FirefoxLoginPolicy.looksLikeGoogleBlock(
            "https://accounts.google.com/o/oauth2/v2/auth",
            "Choose an account to continue to Mozilla"));
        check("v43 host parse port+case", "accounts.google.com".equals(
            FirefoxLoginPolicy.hostOf("https://Accounts.Google.COM:443/x?y=1")));
        check("v43 remembered sni skips probe",
            !SniProbe.shouldProbe("android.chat.openai.com")
            && SniProbe.shouldProbe("") && SniProbe.shouldProbe(null));
        check("v43 i18n google fallback", I18n.has("گوگل ورود داخل اپ را مسدود کرد")
            && I18n.has("باز کردن ورود موزیلا در مرورگر گوشی")
            && I18n.has("برگشت به ورود با ایمیل همین‌جا"));
        check("v43 i18n three steps", I18n.has(
            "سه قدم تا اتصال: ۱) انتخاب هوشمند را نگه دار ۲) دکمه‌ی شش‌ضلعی را بزن ۳) تمام؛ بهترین مسیر خودش انتخاب می‌شود."));
        System.out.println("RESULT pass="+pass+" fail="+fail);
        if (fail>0) System.exit(1);
    }
}
