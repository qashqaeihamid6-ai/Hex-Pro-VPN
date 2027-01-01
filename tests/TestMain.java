import ir.hamid.xrayvpn.*;
import org.json.JSONObject;
public class TestMain {
    static int pass=0, fail=0;
    static void check(String name, boolean ok){ if(ok){pass++;System.out.println("PASS "+name);} else {fail++;System.out.println("FAIL "+name);} }
    static boolean parseFails(String link){ try { LinkParser.parse(link); return false; }
        catch (Exception e) { return e.getMessage()!=null && !e.getMessage().isEmpty()
            && !(e instanceof NumberFormatException)
            && !(e instanceof IllegalArgumentException); } }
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
        check("v46 legacy aether maps to masque", "masque".equals(ScanPlan.normalizeEngine("aether"))
            && ScanPlan.stages("aether","thorough",false,true).size()==3);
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
            && memMobile.contains("masque") && memMobile.size()==5 && !memMobile.contains("aether"));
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
        check("regions count auto+24 v49", regions.length==25 && regions[0][0].isEmpty());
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
        check("v27 regions count auto first (v49 expanded)", regionsV27.length==25 && regionsV27[0][0].isEmpty());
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
            && peer.extraArgs.contains("--dual") && peer.timeoutMs==15000);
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
            "سه قدم تا اتصال: ۱) انتخاب هوشمند را نگه دار ۲) دکمه‌ی دایره‌ای اتصال را بزن ۳) تمام؛ بهترین مسیر خودش انتخاب می‌شود."));
        // v4.4 Mozilla sign-in routing (region gate fix)
        check("v44 route proxied when engine up",
            FirefoxLoginRoute.decide(true,true,true)==FirefoxLoginRoute.PROXIED);
        check("v44 route needs engine when idle",
            FirefoxLoginRoute.decide(false,false,true)==FirefoxLoginRoute.NEEDS_ENGINE);
        check("v44 route needs engine when proxy dead",
            FirefoxLoginRoute.decide(true,false,true)==FirefoxLoginRoute.NEEDS_ENGINE);
        check("v44 route direct when webview unsupported",
            FirefoxLoginRoute.decide(true,true,false)==FirefoxLoginRoute.DIRECT_UNSUPPORTED);
        check("v44 proxy rule loopback http port",
            FirefoxLoginRoute.proxyRule().equals("127.0.0.1:"+ConfigBuilder.HTTP_PORT));
        // v4.8 Guardian enrollment (v4.7 DE route removed): the
        // account must enroll or fetchPass stays 403.
        check("v48 enroll url",
            "https://vpn.mozilla.org/api/v1/fpn/auth?experiment=alpha"
                .equals(FirefoxAuth.enrollUrl()));
        check("v48 enroll success code",
            FirefoxAuth.parseEnrollResult(
                "https://vpn.mozilla.org/oauth/success?code=abc123")
                .status == FirefoxAuth.ENROLL_OK);
        check("v48 enroll success extra params",
            FirefoxAuth.parseEnrollResult(
                "https://vpn.mozilla.org/oauth/success?state=x&code=abc&y=1")
                .status == FirefoxAuth.ENROLL_OK);
        check("v48 enroll success without code pending",
            FirefoxAuth.parseEnrollResult(
                "https://vpn.mozilla.org/oauth/success")
                .status == FirefoxAuth.ENROLL_PENDING);
        check("v48 enroll success empty code pending",
            FirefoxAuth.parseEnrollResult(
                "https://vpn.mozilla.org/oauth/success?code=")
                .status == FirefoxAuth.ENROLL_PENDING);
        FirefoxAuth.EnrollResult enrollErr = FirefoxAuth.parseEnrollResult(
            "https://vpn.mozilla.org/api/v1/fpn/error?error=not_a_proxy_user");
        check("v48 enroll error param",
            enrollErr.status == FirefoxAuth.ENROLL_ERROR
            && "not_a_proxy_user".equals(enrollErr.error));
        check("v48 enroll error missing param unknown",
            "unknown".equals(FirefoxAuth.parseEnrollResult(
                "https://vpn.mozilla.org/api/v1/fpn/error").error));
        check("v48 enroll error crafted value sanitized",
            "unknown".equals(FirefoxAuth.parseEnrollResult(
                "https://vpn.mozilla.org/api/v1/fpn/error?error="
                + "bad%20value%3Cscript%3E").error));
        check("v48 enroll auth leg pending",
            FirefoxAuth.parseEnrollResult(FirefoxAuth.enrollUrl())
                .status == FirefoxAuth.ENROLL_PENDING);
        check("v48 enroll accounts leg pending",
            FirefoxAuth.parseEnrollResult(
                "https://accounts.firefox.com/oauth/authorization?x=1")
                .status == FirefoxAuth.ENROLL_PENDING);
        check("v48 enroll lookalike host pending",
            FirefoxAuth.parseEnrollResult(
                "https://vpn.mozilla.org.evil.example/oauth/success?code=abc")
                .status == FirefoxAuth.ENROLL_PENDING
            && FirefoxAuth.parseEnrollResult(
                "https://vpn.mozilla.org@evil.example/oauth/success?code=abc")
                .status == FirefoxAuth.ENROLL_PENDING);
        check("v48 enroll plain http pending",
            FirefoxAuth.parseEnrollResult(
                "http://vpn.mozilla.org/oauth/success?code=abc")
                .status == FirefoxAuth.ENROLL_PENDING);
        check("v48 enroll null/empty pending",
            FirefoxAuth.parseEnrollResult(null).status
                == FirefoxAuth.ENROLL_PENDING
            && FirefoxAuth.parseEnrollResult("").status
                == FirefoxAuth.ENROLL_PENDING);
        check("v48 guardian origin exact",
            FirefoxLoginPolicy.isGuardianOrigin(
                "https://vpn.mozilla.org/api/v1/fpn/auth?experiment=alpha")
            && !FirefoxLoginPolicy.isGuardianOrigin(
                "https://accounts.firefox.com/")
            && !FirefoxLoginPolicy.isGuardianOrigin(
                "https://vpn.mozilla.org.evil.example/")
            && FirefoxLoginPolicy.navigationAllowed(
                FirefoxAuth.enrollUrl()));
        check("v48 i18n enroll strings", I18n.has("فعال‌سازی VPN فایرفاکس")
            && I18n.has("VPN فایرفاکس فعال شد ✅")
            && I18n.has("حساب هنوز برای VPN فایرفاکس فعال نشده؛ از تب فایرفاکس فعال‌سازی را بزن"));
        boolean httpInbound=false, httpLoopback=false;
        org.json.JSONArray inb=cj.getJSONArray("inbounds");
        for(int i=0;i<inb.length();i++){ org.json.JSONObject o=inb.getJSONObject(i);
            if("http".equals(o.optString("protocol"))){ httpInbound=true;
                httpLoopback="127.0.0.1".equals(o.optString("listen"))
                    && o.optInt("port")==ConfigBuilder.HTTP_PORT; } }
        check("v44 http inbound present", httpInbound);
        check("v44 http inbound loopback only", httpLoopback);
        check("v44 i18n region gate", I18n.has("ساخت حساب موزیلا از ایران مسدود است")
            && I18n.has("اتصال هوشمند و ادامه‌ی ورود")
            && I18n.has("ادامه بدون اتصال"));

        // ===== v4.5 workstream A: core/data =====
        // LinkParser validation (port/host/id/oversize/base64)
        check("v45 port 0 rejected", parseFails(
            "vless://11111111-2222-3333-4444-555555555555@example.com:0?security=tls#P0"));
        check("v45 port 99999 rejected", parseFails(
            "vless://11111111-2222-3333-4444-555555555555@example.com:99999?security=tls#P9"));
        check("v45 port text rejected displayable", parseFails(
            "trojan://secret@example.com:abc#PT"));
        check("v45 empty vless id rejected", parseFails(
            "vless://@example.com:443?security=tls#E"));
        check("v45 empty trojan password rejected", parseFails(
            "trojan://@example.com:443#E"));
        check("v45 host with space rejected", parseFails(
            "vless://11111111-2222-3333-4444-555555555555@exa%20mple.com:443?security=tls#H"));
        check("v45 empty host rejected", parseFails(
            "vless://11111111-2222-3333-4444-555555555555@:443?security=tls#H"));
        check("v45 vmess garbage b64 rejected", parseFails("vmess://@@@"));
        check("v45 vmess empty id rejected", parseFails(
            "vmess://eyJ2IjoiMiIsImFkZCI6ImV4YW1wbGUuY29tIiwicG9ydCI6NDQzLCJpZCI6IiJ9"));
        check("v45 oversize link rejected", parseFails(
            "vless://11111111-2222-3333-4444-555555555555@example.com:443?security=tls#"
            + "x".repeat(LinkParser.MAX_LINK_LEN)));
        check("v45 null link rejected", parseFails(null));
        check("v45 ss bad method rejected", parseFails(
            "ss://YmFkIG1ldGhvZDpwYXNz@example.com:8388#S"));
        check("v45 valid link still parses", !parseFails(
            "vless://11111111-2222-3333-4444-555555555555@example.com:443?security=tls#OK"));
        // ConfigBuilder: QUIC blackhole, sniffing, SOCKS auth, stats
        JSONObject v45 = new JSONObject(ConfigBuilder.buildVpnConfig(
            LinkParser.parse(links[0]).outbound));
        org.json.JSONArray rules45 = v45.getJSONObject("routing").getJSONArray("rules");
        int quicIdx=-1, allIdx=-1;
        for (int i=0;i<rules45.length();i++){ org.json.JSONObject r=rules45.getJSONObject(i);
            if ("udp".equals(r.optString("network")) && "443".equals(r.optString("port"))
                    && "block".equals(r.optString("outboundTag"))) quicIdx=i;
            if ("tcp,udp".equals(r.optString("network"))) allIdx=i; }
        check("v45 quic udp443 blackhole before catch-all", quicIdx>=0 && allIdx>quicIdx);
        org.json.JSONObject socksIn=null, httpIn=null;
        org.json.JSONArray inb45=v45.getJSONArray("inbounds");
        for (int i=0;i<inb45.length();i++){ org.json.JSONObject o=inb45.getJSONObject(i);
            if ("socks".equals(o.optString("protocol"))) socksIn=o;
            if ("http".equals(o.optString("protocol"))) httpIn=o; }
        check("v45 socks inbound password auth", socksIn!=null
            && "password".equals(socksIn.getJSONObject("settings").getString("auth"))
            && socksIn.getJSONObject("settings").getJSONArray("accounts")
                .getJSONObject(0).getString("user").equals(ChainAuth.user())
            && socksIn.getJSONObject("settings").getJSONArray("accounts")
                .getJSONObject(0).getString("pass").equals(ChainAuth.pass()));
        check("v45 http inbound loopback noauth (webview)", httpIn!=null
            && "127.0.0.1".equals(httpIn.optString("listen"))
            && !httpIn.has("settings"));
        check("v45 sniffing routeOnly off", socksIn!=null
            && !socksIn.getJSONObject("sniffing").getBoolean("routeOnly")
            && socksIn.getJSONObject("sniffing").getJSONArray("destOverride")
                .toString().contains("tls"));
        check("v45 stats system policy kept, no user levels, no api inbound",
            v45.has("stats")
            && v45.getJSONObject("policy").getJSONObject("system")
                .getBoolean("statsOutboundUplink")
            && !v45.getJSONObject("policy").has("levels")
            && !v45.toString().contains("dokodemo-door"));
        String chainAuth = ConfigBuilder.buildSocksChainConfig(18191, true, "u1", "p1");
        JSONObject chainOut = new JSONObject(chainAuth)
            .getJSONArray("outbounds").getJSONObject(0);
        check("v45 chain outbound accounts user/pass",
            "u1".equals(chainOut.getJSONObject("settings").getString("user"))
            && "p1".equals(chainOut.getJSONObject("settings").getString("pass")));
        check("v45 chain noauth when no creds", !new JSONObject(
            ConfigBuilder.buildSocksChainConfig(18191))
            .getJSONArray("outbounds").getJSONObject(0)
            .getJSONObject("settings").has("user"));
        long[] delta = ConfigBuilder.proxyTrafficDelta(
            "proxy,uplink,100;proxy,downlink,250;direct,uplink,7;garbage;");
        check("v45 traffic stats parse proxy delta", delta[0]==100 && delta[1]==250);
        check("v45 traffic stats empty", ConfigBuilder.proxyTrafficDelta("")[0]==0
            && ConfigBuilder.parseTrafficStats(null).isEmpty());
        // ChainAuth
        check("v45 chainauth stable + strong", ChainAuth.user().equals(ChainAuth.user())
            && ChainAuth.pass().length()>=32 && ChainAuth.user().length()<255);
        String oldPass = ChainAuth.pass(); ChainAuth.rotate();
        check("v45 chainauth rotate changes pass", !oldPass.equals(ChainAuth.pass()));
        // ScanPlan.maskLog P0-1: Bearer/Basic/Hawk/authorization line
        check("v45 mask authorization bearer", !ScanPlan.maskLog(
            "Authorization: Bearer abc123secrettoken").contains("abc123secrettoken"));
        check("v45 mask authorization basic", !ScanPlan.maskLog(
            "authorization: Basic dXNlcjpwYXNzd29yZA==").contains("dXNlcjpwYXNzd29yZA"));
        String hawkMasked = ScanPlan.maskLog(
            "Authorization: Hawk id=\"idsecret\", ts=\"1700000000\", nonce=\"n1\", mac=\"macsecret\"");
        check("v45 mask authorization hawk full line",
            !hawkMasked.contains("idsecret") && !hawkMasked.contains("macsecret"));
        check("v45 mask bare bearer", !ScanPlan.maskLog(
            "retry with Bearer tok-xyz-123 now").contains("tok-xyz-123"));
        check("v45 mask bare hawk", !ScanPlan.maskLog(
            "Hawk id=\"a\", mac=\"bsecret\"").contains("bsecret"));
        check("v45 mask proxy-authorization", !ScanPlan.maskLog(
            "Proxy-Authorization: Basic c2VjcmV0").contains("c2VjcmV0"));
        check("v45 mask cookie", !ScanPlan.maskLog(
            "Cookie: session=cookiesecret; theme=dark").contains("cookiesecret"));
        check("v45 mask json token", !ScanPlan.maskLog(
            "{\"access_token\": \"jsonsecret\", \"ok\": 1}").contains("jsonsecret"));
        check("v45 mask url userinfo", !ScanPlan.maskLog(
            "dial socks://user:urlpass@127.0.0.1:1080 failed").contains("urlpass"));
        check("v45 mask keeps endpoint", ScanPlan.maskLog(
            "endpoint 162.159.192.1:2408 ready").contains("162.159.192.1:2408"));
        // NetUtil trace classification + download length sanity
        check("v45 trace socks refused = socks failure",
            NetUtil.TRACE_SOCKS_FAILURE.equals(NetUtil.classifyTraceFailure(
                new java.net.ConnectException("Connection refused"), 10808)));
        check("v45 trace direct refused = not socks",
            !NetUtil.TRACE_SOCKS_FAILURE.equals(NetUtil.classifyTraceFailure(
                new java.net.ConnectException("Connection refused"), 0)));
        check("v45 trace unknown host = host blocked",
            NetUtil.TRACE_HOST_BLOCKED.equals(NetUtil.classifyTraceFailure(
                new java.net.UnknownHostException("www.cloudflare.com"), 10808)));
        check("v45 trace timeout = tunnel",
            NetUtil.TRACE_TUNNEL_FAILURE.equals(NetUtil.classifyTraceFailure(
                new java.net.SocketTimeoutException("timed out"), 10808)));
        check("v45 download length sane exact",
            NetUtil.downloadLengthSane(10000000L, 10000000));
        check("v45 download length sane chunked",
            NetUtil.downloadLengthSane(-1L, 10000000));
        check("v45 download length insane tiny page",
            !NetUtil.downloadLengthSane(512L, 10000000));
        check("v45 download length insane huge",
            !NetUtil.downloadLengthSane(999999999L, 10000000));
        // ProfileBackup pure parts (JVM key, no AndroidKeyStore)
        javax.crypto.KeyGenerator kg45 = javax.crypto.KeyGenerator.getInstance("AES");
        kg45.init(256);
        javax.crypto.SecretKey key45 = kg45.generateKey();
        java.util.List<Profile> profs45 = java.util.Arrays.asList(
            new Profile("A", "vless://id@example.com:443#x", 42),
            new Profile("B", "trojan://pw@example.com:443#y", -1));
        byte[] blob45 = ProfileBackup.encryptWithKey(key45,
            ProfileBackup.profilesToJson(profs45));
        java.util.List<Profile> back45 = ProfileBackup.profilesFromJson(
            ProfileBackup.decryptWithKey(key45, blob45));
        check("v45 backup roundtrip", back45.size()==2
            && back45.get(0).link.contains("vless://")
            && back45.get(0).ping==42);
        boolean tamperFails=false;
        byte[] tampered = blob45.clone(); tampered[tampered.length-1] ^= 1;
        try { ProfileBackup.decryptWithKey(key45, tampered); }
        catch (Exception e) { tamperFails=true; }
        check("v45 backup tamper rejected", tamperFails);
        boolean magicFails=false;
        try { ProfileBackup.unpack("not-a-backup".getBytes("UTF-8")); }
        catch (Exception e) { magicFails=true; }
        check("v45 backup bad magic rejected", magicFails);
        check("v45 backup blob hides links",
            !new String(blob45, "ISO-8859-1").contains("vless://"));

        // v4.6 WARP fast + theme pure logic
        check("v46 assigned endpoint parse", "162.159.198.2:443".equals(
            WarpFast.parseAssignedLine("assigned_endpoint = \"162.159.198.2\"")));
        check("v46 assigned injection rejected",
            WarpFast.parseAssignedLine("assigned_endpoint = \"x; rm -rf\"")==null);
        check("v46 peer candidates assigned first dedup",
            WarpFast.peerCandidates("162.159.198.2:443", null).get(0).equals("162.159.198.2:443")
            && WarpFast.peerCandidates("162.159.198.2:443", null).stream()
                .filter(p->p.equals("162.159.198.2:443")).count()==1);
        check("v46 h2 backoff steps", WarpFast.h2BackoffMs(1)==1000
            && WarpFast.h2BackoffMs(2)==10000 && WarpFast.h2BackoffMs(5)>=600000);
        check("v46 peer-first auto short", !ScanPlan.peerFirstStages("masque", null, null, java.util.Arrays.asList("h2","h3"), true).isEmpty()
            && ScanPlan.peerFirstStages("masque", null, null, java.util.Arrays.asList("h2","h3"), true).get(0).timeoutMs<=8000);
        // v6.0: light navy is the default palette.
        Theme.light=true; Theme.mode="light"; Theme.amoled=false;
        Theme.accent="navy";
        check("v60 theme light default palette",
            Theme.isLight() && Theme.bg()==0xFFEEF1F7
            && Theme.card()==0xFFFFFFFF && Theme.txt()==0xFF1B2A4A
            && Theme.violet()==0xFF1B2A4A);
        Theme.light=false; Theme.mode="dark";
        check("v60 theme dark navy palette",
            Theme.bg()==0xFF0C1424 && Theme.card()==0xFF16233C
            && Theme.txt()==0xFFF2F5FB);
        Theme.light=true; Theme.mode="light";

        // ---- v4.9 Psiphon protocol preference + Beast workers ----
        check("v49 proto auto no limit override",
            PsiphonConfig.protocolsFor("auto","psiphon").isEmpty()
            && !PsiphonConfig.overlayJson("psiphon","auto",0)
                .contains("\"LimitTunnelProtocols\"")
            && PsiphonConfig.overlayJson("psiphon","auto",0)
                .contains("InitialLimitTunnelProtocols"));
        check("v49 proto fronted group",
            PsiphonConfig.protocolsFor("fronted","psiphon")
                .contains("FRONTED-MEEK-CDN-OSSH")
            && PsiphonConfig.protocolsFor("fronted","psiphon").size()==6);
        check("v49 proto fronted tcp-only in chain",
            PsiphonConfig.protocolsFor("fronted","psiphon-warp").size()==4
            && PsiphonConfig.protocolsFor("fronted","psiphon-warp")
                .stream().noneMatch(x->x.contains("QUIC")));
        check("v49 proto quic direct ok",
            PsiphonConfig.protocolsFor("quic","psiphon").size()==3
            && PsiphonConfig.protocolsFor("quic","warp-psiphon").size()==3
            && !PsiphonConfig.fellBack("quic","psiphon"));
        check("v49 proto quic chain falls back honestly",
            PsiphonConfig.fellBack("quic","psiphon-warp")
            && PsiphonConfig.protocolsFor("quic","psiphon-warp")
                .contains("FRONTED-MEEK-CDN-OSSH"));
        check("v49 proto single",
            PsiphonConfig.protocolsFor("proto:TLS-OSSH","psiphon")
                .equals(java.util.Collections.singletonList("TLS-OSSH"))
            && "TLS-OSSH".equals(
                PsiphonConfig.prefLabelFa("proto:TLS-OSSH")));
        check("v49 proto single quic chain fallback",
            PsiphonConfig.fellBack("proto:QUIC-OSSH","psiphon-warp"));
        check("v49 proto unknown -> auto",
            "auto".equals(PsiphonConfig.normalizePref("bogus"))
            && "auto".equals(PsiphonConfig.normalizePref(null))
            && "auto".equals(PsiphonConfig.normalizePref("proto:INPROXY-WEBRTC-OSSH")));
        check("v49 proto all = core list",
            PsiphonConfig.protocolsFor("all","psiphon").size()==14
            && PsiphonConfig.ALL_PROTOCOLS.length==14);
        check("v49 overlay manual limit+initial",
            PsiphonConfig.overlayJson("psiphon","direct",0)
                .contains("\"LimitTunnelProtocols\":[\"TLS-OSSH\"")
            && PsiphonConfig.overlayJson("psiphon","direct",0)
                .contains("\"InitialLimitTunnelProtocols\":[\"TLS-OSSH\",\"OSSH\",\"SSH\"]"));
        check("v49 overlay valid json",
            new JSONObject(PsiphonConfig.overlayJson(
                "psiphon-warp","fronted",16))
                .getInt("ConnectionWorkerPoolSize")==16);
        check("v49 workers clamp",
            PsiphonConfig.normalizeWorkers(0)==0
            && PsiphonConfig.normalizeWorkers(-5)==0
            && PsiphonConfig.normalizeWorkers(8)==8
            && PsiphonConfig.normalizeWorkers(999)==32
            && !PsiphonConfig.overlayJson("psiphon","auto",0)
                .contains("ConnectionWorkerPoolSize"));
        // ---- v4.9 regions expanded ----
        check("v49 regions full egress list",
            ScanPlan.psiphonRegions().length==25
            && ScanPlan.isKnownRegion("SG")
            && ScanPlan.isKnownRegion("AT")
            && ScanPlan.isKnownRegion("")
            && !ScanPlan.isKnownRegion("IR")
            && !ScanPlan.isKnownRegion("XX"));
        check("v49 region labels present",
            java.util.Arrays.stream(ScanPlan.psiphonRegions())
                .allMatch(r->r[1]!=null && !r[1].isEmpty()));
        // ---- v4.9 battery cadences ----
        check("v49 watchdog backoff",
            ScanPlan.watchdogSleepMs(0)==60000
            && ScanPlan.watchdogSleepMs(1)==10000
            && ScanPlan.watchdogSleepMs(2)==20000
            && ScanPlan.watchdogSleepMs(3)==40000
            && ScanPlan.watchdogSleepMs(9)==60000);
        check("v49 ticker cadence",
            ScanPlan.tickerDelayMs(true,false,false)==500
            && ScanPlan.tickerDelayMs(false,true,false)==2000
            && ScanPlan.tickerDelayMs(false,false,true)==2000
            && ScanPlan.tickerDelayMs(false,false,false)==5000);
        // ---- v4.9 theme amoled + accent ----
        check("v49 theme normalize",
            "amoled".equals(Theme.normalizeMode("amoled"))
            && "light".equals(Theme.normalizeMode("bogus"))
            && "teal".equals(Theme.normalizeAccent("teal"))
            && "navy".equals(Theme.normalizeAccent(null))
            && "navy".equals(Theme.normalizeAccent("violet")));
        Theme.mode="amoled"; Theme.amoled=true; Theme.light=false;
        check("v49 amoled true black",
            Theme.bg()==0xFF000000 && Theme.bgTop()==0xFF000000
            && Theme.card()!=0xFF000000);
        Theme.mode="dark"; Theme.amoled=false;
        check("v49 accent swatches distinct",
            Theme.accentSwatch("navy")==0xFF1B2A4A
            && Theme.accentSwatch("navy")!=Theme.accentSwatch("teal")
            && Theme.accentSwatch("blue")!=Theme.accentSwatch("rose"));
        for (String ac : Theme.ACCENTS) {
            Theme.accent=ac; Theme.light=false; Theme.amoled=false;
            check("v49 accent "+ac+" contrast dark",
                Theme.contrast(Theme.violet(), Theme.bg())>4.5);
            Theme.light=true;
            check("v49 accent "+ac+" contrast light",
                Theme.contrast(Theme.violet(), Theme.bg())>4.5);
        }
        Theme.accent="navy"; Theme.light=false; Theme.mode="dark";
        check("v49 contrast sanity",
            Theme.contrast(0xFFFFFFFF,0xFF000000)>20.9
            && Theme.contrast(0xFF000000,0xFF000000)==1.0);
        // ---- v4.9 hide IP ----
        check("v49 mask ipv4",
            !NetUtil.maskIp("185.10.20.30").contains("185")
            && NetUtil.maskIp("185.10.20.30").contains("."));
        check("v49 mask ipv6 + junk + empty",
            !NetUtil.maskIp("2606:4700::1").contains("2606")
            && NetUtil.maskIp("").isEmpty()
            && NetUtil.maskIp(null).isEmpty()
            && !NetUtil.maskIp("not-an-ip").contains("not"));
        check("v49 display ip toggle",
            "1.2.3.4".equals(NetUtil.displayIp("1.2.3.4",false))
            && !NetUtil.displayIp("1.2.3.4",true).contains("1.2"));
        // ---- v4.9 connection history ----
        ConnHistory.Entry hist1=new ConnHistory.Entry(
            1000,"psiphon","DE",120,5000,1000,42);
        ConnHistory.Entry hist2=new ConnHistory.Entry(
            2000,"masque","NL",60,3000,500,-1);
        String histRaw=ConnHistory.prepend(
            ConnHistory.prepend("",hist1),hist2);
        java.util.List<ConnHistory.Entry> hist=ConnHistory.decode(histRaw);
        check("v49 history roundtrip newest first",
            hist.size()==2 && "masque".equals(hist.get(0).engine)
            && hist.get(1).durationSec==120
            && hist.get(1).pingMs==42);
        check("v49 history totals",
            ConnHistory.totalDown(hist)==8000
            && ConnHistory.totalUp(hist)==1500
            && ConnHistory.totalDurationSec(hist)==180);
        check("v49 history corrupt lines skipped",
            ConnHistory.decode("garbage\n"+histRaw+"\n1|2|3").size()==2
            && ConnHistory.decode(null).isEmpty()
            && ConnHistory.decode("").isEmpty());
        check("v49 history cap",
            ConnHistory.decode(ConnHistory.encode(
                java.util.Collections.nCopies(50,hist1))).size()
                ==ConnHistory.MAX_ENTRIES);
        check("v49 history no ip field",
            !histRaw.contains("185."));
        float[] fracs=ConnHistory.chartFractions(hist,14);
        check("v49 history chart oldest first scaled",
            fracs.length==2 && fracs[0]==1.0f && fracs[1]==0.5f
            && ConnHistory.chartFractions(null,14).length==0);
        // ---- v4.9 i18n coverage for new strings ----
        String[] v49fa={"پروتکل تونل سایفون","حالت Beast (کارگرهای موازی سایفون)",
            "AMOLED (مشکی خالص)","رنگ تأکیدی","حریم خصوصی",
            "مخفی‌کردن IP خروجی","آیکن مخفی (یادداشت‌ها)",
            "تاریخچه‌ی اتصال","IP خروجی","پاک‌کردن تاریخچه"};
        boolean i18nOk=true;
        for (String k: v49fa) if (!I18n.has(k)) i18nOk=false;
        check("v49 i18n entries", i18nOk);
        // ---- v5.0 subscriptions ----
        check("v51 defaults four https zeus",
            Subscriptions.defaults().size()==4
            && Subscriptions.defaults().get(0).contains("morpheusadam")
            && Subscriptions.defaults().get(1).contains("jsdelivr")
            && Subscriptions.defaults().get(2).contains("teresa-98.workers.dev")
            && Subscriptions.defaults().get(3).contains("teresa-98.workers.dev")
            && !Subscriptions.defaults().toString().contains("ShatakVPN"));
        // v5.1 migration: untouched Shatak replaced, custom kept.
        java.util.List<String> oldDefaults=java.util.Arrays.asList(
            Subscriptions.DEFAULTS[0],Subscriptions.DEFAULTS[1],
            Subscriptions.OLD_SHATAK);
        java.util.List<String> mig=Subscriptions.migrateV51(oldDefaults);
        check("v51 migrate shatak to zeus",
            mig.size()==4 && !mig.contains(Subscriptions.OLD_SHATAK)
            && mig.contains(Subscriptions.DEFAULTS[2])
            && mig.contains(Subscriptions.DEFAULTS[3]));
        java.util.List<String> custom=java.util.Arrays.asList(
            "https://mine.example.com/sub.txt");
        check("v51 migrate custom untouched",
            Subscriptions.migrateV51(custom).equals(custom)
            && Subscriptions.migrateV51(null).isEmpty());
        check("v50 url validation",
            Subscriptions.isValidUrl("https://example.com/sub.txt")
            && !Subscriptions.isValidUrl("http://example.com/sub.txt")
            && !Subscriptions.isValidUrl("https://nodot/sub")
            && !Subscriptions.isValidUrl("")
            && !Subscriptions.isValidUrl(null)
            && !Subscriptions.isValidUrl("vless://x@example.com:443"));
        check("v50 clean dedupe cap",
            Subscriptions.clean(java.util.Arrays.asList(
                "https://a.example.com/1","https://a.example.com/1",
                "http://bad.example.com"," https://b.example.com/2 "))
                .size()==2);
        check("v50 label owner repo",
            Subscriptions.label(Subscriptions.DEFAULTS[0])
                .contains("morpheusadam/v2ray-config"));
        String subBody="# comment\n"
            +"vless://11111111-2222-3333-4444-555555555555@example.com:443?security=tls#SubA\n"
            +"vless://11111111-2222-3333-4444-555555555555@example.com:443?security=tls#SubA\n"
            +"trojan://secretpass@example.com:443?security=tls#SubB\n"
            +"garbage line\n";
        check("v50 extract links dedupe comments",
            Subscriptions.extractLinks(subBody).size()==2
            && Subscriptions.extractLinks("").isEmpty()
            && Subscriptions.extractLinks(null).isEmpty());
        String b64body=java.util.Base64.getEncoder().encodeToString(
            subBody.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        check("v50 extract base64 body",
            Subscriptions.extractLinks(b64body).size()==2);
        Profile manual=new Profile("Mine",
            "vless://99999999-8888-7777-6666-555555555555@mine.example.com:443?security=tls#Mine",50);
        Profile oldSub=new Profile("SubA",
            "vless://11111111-2222-3333-4444-555555555555@example.com:443?security=tls#SubA",123);
        oldSub.source=Subscriptions.DEFAULTS[0];
        Profile failedSub=new Profile("KeepMe",
            "trojan://secretpass@keep.example.com:443?security=tls#KeepMe",77);
        failedSub.source=Subscriptions.DEFAULTS[2];
        Profile removedSub=new Profile("Gone",
            "trojan://secretpass@gone.example.com:443?security=tls#Gone",88);
        removedSub.source="https://removed.example.com/sub.txt";
        java.util.Map<String,String> fetched=new java.util.HashMap<>();
        fetched.put(Subscriptions.DEFAULTS[0],subBody);
        fetched.put(Subscriptions.DEFAULTS[1],subBody); // mirror
        // DEFAULTS[2] absent = fetch failed, keep its profiles.
        Subscriptions.Merge mg=Subscriptions.merge(
            java.util.Arrays.asList(manual,oldSub,failedSub,removedSub),
            Subscriptions.defaults(),fetched);
        check("v50 merge manual+mirror dedupe+failed kept+removed dropped",
            mg.profiles.size()==4 && mg.keptFromFailed==1
            && mg.profiles.contains(manual)
            && mg.profiles.contains(failedSub)
            && !mg.profiles.contains(removedSub));
        Profile refreshedA=null;
        for (Profile pp: mg.profiles) if ("SubA".equals(pp.name)) refreshedA=pp;
        check("v50 merge keeps measured ping + source",
            refreshedA!=null && refreshedA.ping==123
            && Subscriptions.DEFAULTS[0].equals(refreshedA.source));
        check("v50 best link lowest ping",
            manual.link.equals(Subscriptions.bestLink(mg.profiles))
            && Subscriptions.bestLink(null)==null);
        check("v50 select best rules",
            Subscriptions.shouldSelectBest(mg.profiles,"")
            && Subscriptions.shouldSelectBest(mg.profiles,oldSub.link)
            && !Subscriptions.shouldSelectBest(mg.profiles,manual.link)
            && Subscriptions.shouldSelectBest(mg.profiles,"vanished")
            && !Subscriptions.shouldSelectBest(null,""));
        // v5.1 sort by ping + delete no-ping sub configs only.
        Profile sp1=new Profile("S1","vless://11111111-2222-3333-4444-555555555555@s1.example.com:443?security=tls#S1",300);
        sp1.source=Subscriptions.DEFAULTS[2];
        Profile sp2=new Profile("S2","vless://11111111-2222-3333-4444-555555555555@s2.example.com:443?security=tls#S2",100);
        sp2.source=Subscriptions.DEFAULTS[2];
        Profile spDead=new Profile("Dead","vless://11111111-2222-3333-4444-555555555555@dead.example.com:443?security=tls#Dead",-2);
        spDead.source=Subscriptions.DEFAULTS[3];
        Profile spUntested=new Profile("New","vless://11111111-2222-3333-4444-555555555555@new.example.com:443?security=tls#New",-1);
        spUntested.source=Subscriptions.DEFAULTS[3];
        Profile manualDead=new Profile("MineDead","vless://99999999-8888-7777-6666-555555555555@md.example.com:443?security=tls#MineDead",-2);
        Subscriptions.Pruned pr=Subscriptions.sortAndPrune(
            java.util.Arrays.asList(sp1,manualDead,spDead,sp2,spUntested));
        check("v51 sort prune sub only",
            pr.deletedNoPing==1 && pr.profiles.size()==4
            && pr.profiles.get(0)==manualDead
            && pr.profiles.get(1)==sp2 && pr.profiles.get(2)==sp1
            && pr.profiles.get(3)==spUntested
            && Subscriptions.sortAndPrune(null).profiles.isEmpty());
        // ---- v6.0 navy header text ----
        Theme.light=true; Theme.mode="light"; Theme.amoled=false;
        check("v60 light header navy on gray-blue",
            Theme.heroTxt()==0xFF1B2A4A
            && Theme.contrast(Theme.heroTxt(),Theme.bg())>7
            && Theme.contrast(Theme.heroMuted(),Theme.bg())>4.5
            && Theme.contrast(Theme.heroTeal(),Theme.bg())>4.5
            && Theme.contrast(Theme.heroBlue(),Theme.bg())>4.5);
        Theme.light=false; Theme.mode="dark";
        check("v60 dark header pale on navy",
            Theme.heroTxt()==0xFFF2F5FB
            && Theme.contrast(Theme.heroTxt(),Theme.bg())>7
            && Theme.heroTeal()==0xFF35E9BB);
        String[] v50fa={"دانلینک","آپلینک","لینک‌های اشتراک Xray",
            "به‌روزرسانی اشتراک‌ها","افزودن لینک اشتراک",
            "حذف این اشتراک","ذخیره و به‌روزرسانی"};
        boolean i18n50=true;
        for (String k: v50fa) if (!I18n.has(k)) i18n50=false;
        check("v50 i18n entries", i18n50);
        // ---- v5.2 Firefox control-plane routing / no hang ----
        check("v52 firefox route socks first then direct",
            java.util.Arrays.equals(FirefoxAuth.routeOrder(10808),
                new int[]{10808,0})
            && java.util.Arrays.equals(FirefoxAuth.routeOrder(0),
                new int[]{0}));
        check("v52 firefox strict timeouts bounded",
            FirefoxAuth.connectTimeoutMs(10808)<=6000
            && FirefoxAuth.readTimeoutMs(10808)<=10000
            && FirefoxAuth.connectTimeoutMs(0)<=6000
            && FirefoxAuth.readTimeoutMs(0)<=8000
            && FirefoxAuth.MAX_CONTROL_ATTEMPTS<=3
            && FirefoxAuth.worstCaseControlMs(10808)<=45000
            && FirefoxAuth.worstCaseControlMs(0)<=30000);
        check("v52 pass decision anti-deadlock",
            // Refresh in flight on another thread: use current
            // pass at once (never block), fail fast if none.
            FirefoxAuth.passDecision(true,false,true,true)
                ==FirefoxAuth.PASS_USE_CURRENT
            && FirefoxAuth.passDecision(true,false,false,true)
                ==FirefoxAuth.PASS_FAIL_FAST
            // Refreshing thread itself / idle: refresh if expired.
            && FirefoxAuth.passDecision(true,true,true,true)
                ==FirefoxAuth.PASS_REFRESH
            && FirefoxAuth.passDecision(false,false,true,true)
                ==FirefoxAuth.PASS_REFRESH
            && FirefoxAuth.passDecision(false,false,true,false)
                ==FirefoxAuth.PASS_USE_CURRENT);
        check("v52 i18n pass refreshing",
            I18n.has("مجوز فایرفاکس در حال تازه‌سازی است"));
        // ---- v5.2 subscription fetch policy / migration ----
        check("v52 sub fetch routes tunnel first",
            java.util.Arrays.equals(Subscriptions.fetchRoutes(true),
                new boolean[]{true,false})
            && java.util.Arrays.equals(Subscriptions.fetchRoutes(false),
                new boolean[]{false})
            && Subscriptions.FETCH_CONNECT_MS<=8000
            && Subscriptions.FETCH_READ_MS<=12000
            && Subscriptions.FETCH_BUDGET_MS<=60000
            && Subscriptions.PING_BUDGET_MS<=60000);
        // Migration must not resurrect deliberately removed
        // morpheusadam defaults when Shatak was kept.
        java.util.List<String> keptShatakOnly=java.util.Arrays.asList(
            Subscriptions.OLD_SHATAK,
            "https://mine.example.com/sub.txt");
        java.util.List<String> mig2=
            Subscriptions.migrateV51(keptShatakOnly);
        check("v52 migrate adds zeus only",
            mig2.size()==3 && !mig2.contains(Subscriptions.OLD_SHATAK)
            && mig2.contains(Subscriptions.DEFAULTS[2])
            && mig2.contains(Subscriptions.DEFAULTS[3])
            && !mig2.contains(Subscriptions.DEFAULTS[0])
            && mig2.contains("https://mine.example.com/sub.txt"));
        // ---- v6.0 navy palette / contrast / power ring ----
        Theme.accent="navy";
        for (String md : Theme.MODES) {
            Theme.mode=md; Theme.light="light".equals(md);
            Theme.amoled="amoled".equals(md);
            check("v60 "+md+" text contrast",
                Theme.contrast(Theme.txt(),Theme.bg())>7
                && Theme.contrast(Theme.txt(),Theme.card())>7
                && Theme.contrast(Theme.muted(),Theme.card())>4.5);
            check("v60 "+md+" accent + button contrast",
                Theme.contrast(Theme.violet(),Theme.bg())>4.5
                && Theme.contrast(0xFFFFFFFF,Theme.violetDeep())>4.5
                && Theme.contrast(0xFFFFFFFF,Theme.btnEnd())>4.5);
            check("v60 "+md+" power ring/glyph contrast",
                Theme.contrast(Theme.powerGlyph(0),Theme.powerFace())>4.5
                && Theme.contrast(Theme.powerGlyph(1),Theme.powerFace())>3
                && Theme.contrast(Theme.powerGlyph(2),Theme.powerFace())>3
                && Theme.powerRing(0)!=Theme.powerRing(1)
                && Theme.powerRing(1)!=Theme.powerRing(2));
            check("v60 "+md+" gauge/chart visible",
                Theme.contrast(Theme.gaugeArc(),Theme.card())>3
                && Theme.contrast(Theme.chartBar(),Theme.card())>3
                && Theme.chartBar()!=Theme.chartBarAlt());
        }
        Theme.mode="light"; Theme.light=true; Theme.amoled=false;
        check("v60 light navy identity",
            Theme.NAVY==0xFF1B2A4A && Theme.primary()==Theme.NAVY
            && Theme.powerRing(0)==Theme.NAVY
            && Theme.powerFace()==0xFFFFFFFF
            && Theme.card()==0xFFFFFFFF && Theme.bg()==0xFFEEF1F7
            && Theme.selected()!=Theme.card());
        Theme.mode="amoled"; Theme.light=false; Theme.amoled=true;
        check("v60 amoled navy cards on true black",
            Theme.bg()==0xFF000000 && Theme.card()==0xFF0A0F1A
            && Theme.contrast(Theme.txt(),Theme.card())>7);
        Theme.mode="light"; Theme.light=true; Theme.amoled=false;
        check("v60 i18n timer + navy accent",
            I18n.has("زمان اتصال") && I18n.has("سرمه‌ای"));
        System.out.println("RESULT pass="+pass+" fail="+fail);
        if (fail>0) System.exit(1);
    }
}
