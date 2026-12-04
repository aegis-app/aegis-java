package aegis.test;

import aegis.a2s.A2sClient;
import aegis.a2s.A2sConvert;
import aegis.a2s.A2sStream;
import aegis.a2s.WarningTracker;
import aegis.core.Event;
import aegis.core.Json;
import aegis.core.Location;
import aegis.core.Severity;
import aegis.news.NewsFeed;
import aegis.parse.EewParser;
import aegis.parse.QuakeParser;
import aegis.parse.TsunamiParser;
import aegis.radar.Radar;
import aegis.weather.JmaForecast;
import aegis.weather.OpenMeteo;
import aegis.weather.WeatherTables;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static aegis.test.TestKit.check;
import static aegis.test.TestKit.contains;
import static aegis.test.TestKit.notContains;

// ========================================
// 🧪 A2sTest — A2S 変換・パーサ・SSE・天気・ニュース・レーダーの単体テスト
// ========================================
// 📌 JUnit 不要・ネットワーク不要。実行: java -cp out aegis.test.A2sTest
public final class A2sTest {
    private A2sTest() {}

    private static final Location TAKASAKI = new Location("高崎", 36.3219, 139.0023, "100000", "南部", "高崎市");
    private static final Location OMIYA = new Location("大宮", 35.9064, 139.6239, "110000", "南部", "さいたま市");
    private static final List<Location> LOCS = List.of(TAKASAKI, OMIYA);

    public static void main(String[] args) throws Exception {
        testValidation();
        testQuakeConvertAndParse();
        testQuakeMerge();
        testEew();
        testTsunami();
        testWarning();
        testTyphoon();
        testAdvisoryKinds();
        testNoSilentDiscard();
        testClientUrls();
        testStream();
        testJmaForecast();
        testOpenMeteo();
        testNews();
        testRadar();
        System.out.println("A2sTest: " + TestKit.passed + " checks passed");
    }

    private static Map<String, Object> obj(String json) {
        return Json.obj(Json.parse(json));
    }

    // ----------------------------------------
    // 🔍 A2S イベントの検証
    // ----------------------------------------
    private static final String QUAKE_JSON = """
{"key":"551:20261128090000","kind":"quake","time":"2026/11/28 09:00:00","updatedAt":"2026-11-28T09:01:00+09:00",
"telegramId":"20261128090000","announcedTime":"2026/11/28 09:01:00",
"issueType":"DetailScale","issueCorrect":"None",
"hypocenter":"テスト地方","magnitude":5.5,"depthKm":10,"lat":36.0,"lon":139.0,
"maxScale":45,"tsunamiKind":"None",
"points":[{"pref":"群馬県","name":"高崎市","scale":40,"isArea":false},
{"pref":"群馬県","name":"前橋市","scale":45,"isArea":false}],
"prefScales":[{"pref":"群馬県","scale":45}]}
""";

    private static final String EEW_JSON = """
{"key":"eew:20261128090000:2","baseKey":"eew:20261128090000","kind":"eew",
"time":"2026/11/28 09:00:10","originTime":"2026/11/28 09:00:00",
"hypocenter":"テスト沖","estMagnitude":6.0,"estScale":45,"depthKm":20,"lat":36.0,"lon":140.0,
"isWarn":true,"cancel":false,"isFinal":false,"isAssumption":false,"serial":2,
"eventId":"20261128090000",
"areaScales":[{"pref":"群馬県","name":"群馬県南部","scale":45,"scaleTo":99}],
"areaArrivals":[{"pref":"群馬県","arrivalTime":"2026/11/28 09:01:00"}]}
""";

    private static final String TSUNAMI_JSON = """
{"key":"552:20261128090500","kind":"tsunami","time":"2026/11/28 09:05:00",
"grade":"Warning","cancelled":false,
"areas":[{"name":"宮城県沿岸","grade":"Warning","maxHeightLabel":"3m","maxHeightValue":3.0,
"arrivalLabel":"2026/11/28 09:30","firstHeightCondition":""}]}
""";

    private static void testValidation() {
        check(A2sConvert.isA2sEvent(obj(QUAKE_JSON)), "validate quake ok");
        check(A2sConvert.isA2sEvent(obj(EEW_JSON)), "validate eew ok");
        check(A2sConvert.isA2sEvent(obj(TSUNAMI_JSON)), "validate tsunami ok");
        check(!A2sConvert.isA2sEvent(obj("{\"key\":\"x\",\"kind\":\"quake\",\"time\":\"t\"}")), "validate quake missing fields");
        check(!A2sConvert.isA2sEvent(obj("{\"key\":\"x\",\"kind\":\"unknown\"}")), "validate unknown kind");
        check(!A2sConvert.isA2sEvent(obj("{\"kind\":\"quake\"}")), "validate missing key");
        check(!A2sConvert.isA2sEvent(Map.of()), "validate empty map");
        check(!A2sConvert.isA2sEvent(null), "validate null");
        check(A2sConvert.convertEvent(obj("{\"key\":\"x\",\"kind\":\"unknown\"}"), LOCS).isEmpty(), "convert invalid -> empty");
    }

    // ----------------------------------------
    // 🌏 地震の変換と解析
    // ----------------------------------------
    private static void testQuakeConvertAndParse() {
        List<Event> evs = A2sConvert.convertEvent(obj(QUAKE_JSON), LOCS);
        check(evs.size() == 1, "quake convert 1 event");
        Event ev = evs.get(0);
        check(ev.eventId.equals("20261128090000"), "quake eventId is telegramId");
        check(ev.title.equals("地震 最大震度5弱 テスト地方"), "quake title");
        check(ev.severity == Severity.CRITICAL, "quake severity CRITICAL");
        check(ev.maxScale == 45, "quake maxScale");
        contains(ev.body, "深さ約10km", "quake depth");
        contains(ev.body, "津波の心配はありません", "quake tsunami none");
        contains(ev.body, "高崎市の震度 4（実測", "quake city measured scale");
        contains(ev.body, "大宮: 実測なし", "quake unmeasured location noted");
        contains(ev.body, "群馬県内の最大震度 5弱", "quake pref max");
        contains(ev.body, "観測点情報（実測）: 全2地点", "quake observation points");
        contains(ev.body, "発表: 2026/11/28 09:01:00（確定・震度詳細情報）", "quake issue note");
        check(ev.source.equals("A.A.S（P2P地震情報・気象庁）"), "quake source label");

        // 🌏 深さ 0 = ごく浅い、深さ欠落 = 不明
        String shallow = QUAKE_JSON.replace("\"depthKm\":10", "\"depthKm\":0");
        contains(A2sConvert.convertEvent(obj(shallow), LOCS).get(0).body, "深さごく浅い", "quake depth 0 shallow");
        String noDepth = QUAKE_JSON.replace("\"depthKm\":10,", "");
        contains(A2sConvert.convertEvent(obj(noDepth), LOCS).get(0).body, "深さ不明", "quake depth missing unknown");
        // 🌏 津波の未知値は「心配なし」にしない
        String checking = QUAKE_JSON.replace("\"tsunamiKind\":\"None\"", "\"tsunamiKind\":\"Checking\"");
        contains(A2sConvert.convertEvent(obj(checking), LOCS).get(0).body, "調査中", "quake tsunami checking safe side");
        // 🌏 国外地震の原表記とコメント原文
        String foreign = QUAKE_JSON.replace("\"tsunamiKind\":\"None\"",
        "\"tsunamiKind\":\"None\",\"originTime\":\"Nov 28, 2026 00:00 UTC\",\"tsunamiText\":\"津波の心配はありません\"");
        Event fev = A2sConvert.convertEvent(obj(foreign), LOCS).get(0);
        contains(fev.body, "発生（原表記）: Nov 28, 2026 00:00 UTC", "quake foreign originTime");
        contains(fev.body, "津波コメント: 津波の心配はありません", "quake tsunamiText");

        // 📍 観測点ノートと市区町村照合の単体検証
        check(QuakeParser.observationPointsNote(List.of()).equals("観測点情報なし（観測点別の実測値は未発表）"), "observation note empty");
        check(QuakeParser.cityMatchesAddr("さいたま市", "さいたま市大宮区"), "city match prefix");
        check(QuakeParser.cityMatchesAddr("高崎市", "高崎市"), "city match exact");
        check(!QuakeParser.cityMatchesAddr("高崎市", "前橋市"), "city mismatch");
        check(QuakeParser.typeRank("DetailScale") == 4 && QuakeParser.typeRank("ScalePrompt") == 1, "quake type rank");
        check(QuakeParser.issueLabel("DetailScale", "None").equals("確定"), "issue label final");
        check(QuakeParser.issueLabel("DetailScale", "訂正").equals("訂正"), "issue label correction");
        check(QuakeParser.issueLabel("ScalePrompt", "").equals("速報"), "issue label prompt");
    }

    // ----------------------------------------
    // 🌏 地震のマージ（段階発表の統合）
    // ----------------------------------------
    private static String quakeItem(String id, String issueTime, String type, int depth, int maxScale, String eqTime) {
        return "{\"id\":\"" + id + "\",\"time\":\"" + issueTime + "\","
            + "\"issue\":{\"time\":\"" + issueTime + "\",\"type\":\"" + type + "\",\"correct\":\"None\"},"
            + "\"earthquake\":{\"time\":\"" + eqTime + "\",\"maxScale\":" + maxScale + ",\"domesticTsunami\":\"None\","
            + "\"hypocenter\":{\"name\":\"テスト地方\",\"magnitude\":5.0,\"depth\":" + depth + ",\"latitude\":36.0,\"longitude\":139.0}},"
            + "\"points\":[{\"pref\":\"群馬県\",\"addr\":\"前橋市\",\"scale\":" + maxScale + ",\"isArea\":false}]}";
    }

    private static void testQuakeMerge() {
        String eqTime = "2026/11/20 21:46:00";
        // 📝 実例ベース: 震度速報（深さ -1 のセンチネル）→ 震源報・詳細報（深さ 0 = ごく浅い）
        Object data = Json.parse("[" + quakeItem("a", "2026/11/20 21:47:00", "ScalePrompt", -1, 40, eqTime) + ","
            + quakeItem("b", "2026/11/20 21:49:00", "DetailScale", 0, 40, eqTime) + "]");
        List<Event> evs = QuakeParser.parse(data, LOCS);
        check(evs.size() == 1, "merge groups into one");
        contains(evs.get(0).body, "全2報を統合", "merge count note");
        contains(evs.get(0).body, "深さごく浅い", "merge depth 0 wins over sentinel -1");
        notContains(evs.get(0).body, "深さ約0km", "merge never says depth 0km");
        check(evs.get(0).eventId.equals("b"), "merge primary is DetailScale telegram");
        // 📝 速報単独では深さ不明＋推定情報の注記
        Object promptOnly = Json.parse("[" + quakeItem("a", "2026/11/20 21:47:00", "ScalePrompt", -1, 40, eqTime) + "]");
        Event pev = QuakeParser.parse(promptOnly, LOCS).get(0);
        contains(pev.body, "深さ不明", "prompt only depth unknown");
        contains(pev.body, "推定情報: 震度速報の段階では", "prompt estimation note");
        // 📝 別の発生時刻は別グループ
        Object two = Json.parse("[" + quakeItem("a", "2026/11/20 21:47:00", "DetailScale", 10, 40, eqTime) + ","
            + quakeItem("c", "2026/11/20 22:47:00", "DetailScale", 10, 30, "2026/11/20 22:46:00") + "]");
        check(QuakeParser.parse(two, LOCS).size() == 2, "different origin times stay separate");
    }

    // ----------------------------------------
    // 🚨 EEW
    // ----------------------------------------
    private static void testEew() {
        List<Event> evs = A2sConvert.convertEvent(obj(EEW_JSON), LOCS);
        check(evs.size() == 1, "eew convert 1 event");
        Event ev = evs.get(0);
        check(ev.title.equals("緊急地震速報（警報） テスト沖"), "eew warn title");
        check(ev.isWarn && ev.serial == 2, "eew warn flag and serial");
        contains(ev.body, "推定震源: テスト沖", "eew body estimation header");
        // 🕐 発生・発表の両方を本文に出す (共通仕様・段階 5 で追加)
        contains(ev.body, "発生: 2026/11/28 09:00:00", "eew origin time in body");
        contains(ev.body, "発表: 2026/11/28 09:00:10", "eew announced time in body");
        contains(ev.body, "第2報", "eew serial in body");
        contains(ev.body, "地域別予想震度（推定）: 群馬県南部 5弱程度以上", "eew area scale with scaleTo 99");
        contains(ev.body, "高崎: 予想震度5弱（推定）", "eew location forecast");
        contains(ev.body, "高崎の主要動到達予想 9:01", "eew arrival note");
        check(ev.eventId.startsWith("eew-2026/11/28 09:00:00@360,1400"), "eew coord identity key");
        check(ev.actionGuide.equals("強い揺れに備え、頭を守り安全な場所へ移動する"), "eew guide strong");
        check(ev.source.equals("A.A.S（緊急地震速報（警報））"), "eew source warn");

        // 📝 予報（isWarn=false）
        String forecast = EEW_JSON.replace("\"isWarn\":true", "\"isWarn\":false");
        Event fev = A2sConvert.convertEvent(obj(forecast), LOCS).get(0);
        check(fev.title.startsWith("緊急地震速報（予報）"), "eew forecast title");
        check(fev.source.equals("A.A.S（緊急地震速報（予報））"), "eew source forecast");
        // 📝 最終報・仮定震源
        String fin = EEW_JSON.replace("\"isFinal\":false", "\"isFinal\":true").replace("\"isAssumption\":false", "\"isAssumption\":true");
        Event finev = A2sConvert.convertEvent(obj(fin), LOCS).get(0);
        contains(finev.body, "最終報", "eew final note");
        contains(finev.body, "仮定震源要素による推定", "eew assumption note");
        check(finev.isFinal && finev.isAssumption, "eew final/assumption flags");
        // 📝 取消報: 別ID（-cancel）・重要度 MEDIUM・ガイドなし
        String cancel = EEW_JSON.replace("\"cancel\":false", "\"cancel\":true");
        Event cev = A2sConvert.convertEvent(obj(cancel), LOCS).get(0);
        check(cev.title.startsWith("緊急地震速報（取消）"), "eew cancel title");
        check(cev.eventId.endsWith("-cancel"), "eew cancel separate id");
        check(cev.severity == Severity.MEDIUM, "eew cancel severity MEDIUM");
        check(cev.actionGuide.isEmpty(), "eew cancel no guide");

        // 🧪 行動ガイドの境界
        check(EewParser.actionGuide(45, false).contains("強い揺れ"), "guide scale 45");
        check(EewParser.actionGuide(40, false).contains("やや強い"), "guide scale 40");
        check(EewParser.actionGuide(30, false).equals("揺れに注意する"), "guide scale 30");
        check(EewParser.actionGuide(-1, true).contains("強い揺れ"), "guide unknown warn");
        check(EewParser.actionGuide(-1, false).equals("揺れに注意する"), "guide unknown forecast");
        // 🧪 座標キー・都道府県名・距離
        check(EewParser.coordKey(Json.obj(Json.parse("{\"latitude\":36.32,\"longitude\":139.00}"))).equals("@363,1390"), "coord key rounding");
        check(EewParser.coordKey(Json.obj(Json.parse("{\"latitude\":-200,\"longitude\":-200}"))).isEmpty(), "coord key out of range");
        check(EewParser.prefNameForCode("100000").equals("群馬県"), "pref name gunma");
        check(EewParser.prefNameForCode("011000").equals("北海道"), "pref name hokkaido subcode");
        check(EewParser.prefNameForCode("999999").isEmpty(), "pref name unknown");
        double d = EewParser.haversineKm(36.3219, 139.0023, 35.9064, 139.6239);
        check(d > 60 && d < 80, "haversine takasaki-omiya ~72km");
        // 🧪 推定最大震度のフォールバック（areas の最大値）
        Map<String, Object> item = obj("{\"earthquake\":{},\"areas\":[{\"scale\":30},{\"scale\":45}]}");
        check(EewParser.estScale(item, Json.obj(item.get("earthquake"))) == 45, "estScale falls back to areas max");
    }

    // ----------------------------------------
    // 🌊 津波
    // ----------------------------------------
    private static void testTsunami() {
        List<Event> evs = A2sConvert.convertEvent(obj(TSUNAMI_JSON), LOCS);
        check(evs.size() == 1, "tsunami convert 1 event");
        Event ev = evs.get(0);
        check(ev.eventId.equals("20261128090500"), "tsunami eventId strips 552 prefix");
        check(ev.title.startsWith("津波警報（"), "tsunami warning title");
        check(ev.severity == Severity.CRITICAL, "tsunami warning CRITICAL");
        contains(ev.body, "宮城県沿岸（予想 3m）（第1波到達予想 09:30）", "tsunami area detail");
        // 📝 グレード別の重要度
        String major = TSUNAMI_JSON.replace("\"grade\":\"Warning\"", "\"grade\":\"MajorWarning\"")
            .replace("\"grade\":\"Warning\",\"maxHeightLabel\"", "\"grade\":\"MajorWarning\",\"maxHeightLabel\"");
        check(A2sConvert.convertEvent(obj(major), LOCS).get(0).title.startsWith("大津波警報"), "tsunami major title");
        String watch = TSUNAMI_JSON.replace("\"grade\":\"Warning\"", "\"grade\":\"Watch\"")
            .replace("\"grade\":\"Warning\",\"maxHeightLabel\"", "\"grade\":\"Watch\",\"maxHeightLabel\"");
        check(A2sConvert.convertEvent(obj(watch), LOCS).get(0).severity == Severity.HIGH, "tsunami watch HIGH");
        // 📝 解除
        String cancelled = TSUNAMI_JSON.replace("\"cancelled\":false", "\"cancelled\":true");
        Event cev = A2sConvert.convertEvent(obj(cancelled), LOCS).get(0);
        check(cev.title.startsWith("津波警報・注意報 解除"), "tsunami cancelled title");
        check(cev.severity == Severity.MEDIUM, "tsunami cancelled MEDIUM");
        // 🧪 地域テキスト: グレード別グループ化と「ほかN区域」
        Map<String, Object> item = obj("{\"areas\":["
            + "{\"name\":\"A沿岸\",\"grade\":\"Warning\"},{\"name\":\"B沿岸\",\"grade\":\"Warning\"},"
            + "{\"name\":\"C沿岸\",\"grade\":\"Warning\"},{\"name\":\"D沿岸\",\"grade\":\"Warning\"},"
            + "{\"name\":\"E沿岸\",\"grade\":\"Warning\"},{\"name\":\"F沿岸\",\"grade\":\"Watch\"}]}");
        String txt = TsunamiParser.areaText(item);
        contains(txt, "津波警報: A沿岸、B沿岸、C沿岸、D沿岸 ほか1区域", "tsunami area grouping cap");
        contains(txt, "津波注意報: F沿岸", "tsunami area watch group");
        check(TsunamiParser.areaText(obj("{\"areas\":[]}")).equals("全国"), "tsunami area empty -> 全国");
        // 📌 grade の閉じた語彙 5 値のラベル (Bot の正典文言)。
        // Unknown は「津波予報」ではなく中立な「津波情報」
        Map<String, String> gradeCanon = Map.of(
                "MajorWarning", "大津波警報", "Warning", "津波警報", "Watch", "津波注意報",
                "Forecast", "津波予報", "Unknown", "津波情報");
        for (Map.Entry<String, String> e : gradeCanon.entrySet()) {
            check(aegis.parse.TsunamiLabels.gradeLabel(e.getKey()).equals(e.getValue()),
                    "grade label " + e.getKey());
        }
        check(aegis.parse.TsunamiLabels.gradeLabel("SomethingNew").equals("津波情報"), "grade label fallback");
        Map<String, Object> fcItem = obj("{\"areas\":[{\"name\":\"G沿岸\",\"grade\":\"Forecast\"},"
                + "{\"name\":\"H沿岸\",\"grade\":\"Unknown\"}]}");
        String fcTxt = TsunamiParser.areaText(fcItem);
        contains(fcTxt, "津波予報: G沿岸", "tsunami area forecast group");
        contains(fcTxt, "津波情報: H沿岸", "tsunami area unknown group is not forecast");
        // 📌 tsunamiKind の閉じた語彙 7 値の文言 (Bot の文の形)
        Map<String, String> kindCanon = Map.of(
                "None", "津波の心配はありません",
                "NonEffective", "若干の海面変動が予想されますが、津波被害の心配はありません",
                "Forecast", "若干の海面変動の可能性があります",
                "Advisory", "津波注意報が発表されています",
                "Warning", "津波警報が発表されています",
                "Checking", "調査中",
                "Unknown", "調査中");
        for (Map.Entry<String, String> e : kindCanon.entrySet()) {
            check(aegis.parse.TsunamiLabels.kindLabel(e.getKey(), false).equals(e.getValue()),
                    "kind label " + e.getKey());
        }
        check(aegis.parse.TsunamiLabels.kindLabel("Unknown", true).equals("情報なし"), "kind label foreign unknown");
        check(aegis.parse.TsunamiLabels.kindLabel("SomethingNew", false).equals("調査中"), "kind label fallback");
    }

    // ----------------------------------------
    // ⚠️ 警報・注意報（世代管理を含む）
    // ----------------------------------------
    private static String warningJson(String office, String areaCode, String areaName, String warnings, boolean released) {
        return "{\"key\":\"warning:" + office + ":" + areaCode + "\",\"kind\":\"warning\","
            + "\"officeCode\":\"" + office + "\",\"areaCode\":\"" + areaCode + "\",\"areaName\":\"" + areaName + "\","
            + "\"maxSeverity\":3,\"headline\":\"見出し文\",\"reportDatetime\":\"2026/11/28 09:00\","
            + "\"time\":\"2026/11/28 09:00:00\",\"released\":" + released + ",\"warnings\":[" + warnings + "]}";
    }

    private static void testWarning() {
        // 📝 テスト専用の官署コードで世代管理の干渉を避ける
        Location testLoc = new Location("テスト地", 36.0, 139.0, "999990", "南部", "テスト市");
        List<Location> locs = List.of(testLoc);
        String w = "{\"code\":\"03\",\"name\":\"大雨警報\",\"status\":\"発表\",\"severity\":3}";
        List<Event> evs = A2sConvert.convertEvent(obj(warningJson("999990", "999910", "南部", w, false)), locs);
        check(evs.size() == 1, "warning convert 1 event");
        Event ev = evs.get(0);
        check(ev.title.equals("気象 大雨警報（テスト地）"), "warning title");
        check(ev.severity == Severity.HIGH, "warning severity from a2s 3 -> HIGH");
        check(ev.eventId.equals("warn-999990-03-g0"), "warning eventId generation 0");
        contains(ev.body, "テスト地周辺に大雨警報が発表されています。見出し文", "warning body headline");
        check(ev.actionGuide.contains("川や崖に近づかない"), "warning guide rain");
        // 📝 継続中は同じ世代（同じ eventId）で再通知されない形になる
        List<Event> again = A2sConvert.convertEvent(obj(warningJson("999990", "999910", "南部", w, false)), locs);
        check(again.get(0).eventId.equals("warn-999990-03-g0"), "warning same generation while active");
        // 📝 解除イベントは通知せず世代だけ進める → 再発表は g1 で別イベントになる
        check(A2sConvert.convertEvent(obj(warningJson("999990", "999910", "南部", "", true)), locs).isEmpty(), "warning release no event");
        List<Event> repub = A2sConvert.convertEvent(obj(warningJson("999990", "999910", "南部", w, false)), locs);
        check(repub.get(0).eventId.equals("warn-999990-03-g1"), "warning republication generation 1");
        // 📝 status が解除のエントリは発表中として数えない
        String rel = "{\"code\":\"03\",\"name\":\"大雨警報\",\"status\":\"解除\",\"severity\":3}";
        check(A2sConvert.convertEvent(obj(warningJson("999990", "999910", "南部", rel, false)), locs).isEmpty(), "warning released status excluded");
        // 📝 特別警報は CRITICAL、注意報は MEDIUM
        String special = "{\"code\":\"33\",\"name\":\"大雨特別警報\",\"status\":\"発表\",\"severity\":4}";
        check(A2sConvert.convertEvent(obj(warningJson("999990", "999910", "南部", special, false)), locs).get(0).severity == Severity.CRITICAL, "warning special CRITICAL");
        String advisory = "{\"code\":\"10\",\"name\":\"大雨注意報\",\"status\":\"発表\",\"severity\":2}";
        check(A2sConvert.convertEvent(obj(warningJson("999990", "999910", "南部", advisory, false)), locs).get(0).severity == Severity.MEDIUM, "warning advisory MEDIUM");
        // 📝 区域名が一致しない地点には出さない／未解決表記なら官署全域に出す
        String otherArea = warningJson("999990", "999920", "北部", w, false);
        check(A2sConvert.convertEvent(obj(otherArea), locs).isEmpty(), "warning other area excluded");
        String unresolved = warningJson("999990", "999920", "区域 999920", w, false);
        check(A2sConvert.convertEvent(obj(unresolved), locs).size() == 1, "warning unresolved area falls back to office-wide");
        // 📝 官署が違う地点には出さない
        check(A2sConvert.convertEvent(obj(warningJson("888880", "888810", "南部", w, false)), locs).isEmpty(), "warning other office excluded");
        // 🧪 重要度の写像（severity なしはコード・名称から）
        check(A2sConvert.warningSeverity(obj("{\"code\":\"33\",\"name\":\"大雨特別警報\"}")) == Severity.CRITICAL, "warning severity by code special");
        check(A2sConvert.warningSeverity(obj("{\"code\":\"05\",\"name\":\"暴風警報\"}")) == Severity.HIGH, "warning severity by name warning");
        check(A2sConvert.warningSeverity(obj("{\"code\":\"14\",\"name\":\"雷注意報\"}")) == Severity.MEDIUM, "warning severity by name advisory");
        check(A2sConvert.warningGuide("暴風警報").contains("飛来物"), "warning guide wind");
        check(A2sConvert.warningGuide("大雪警報").contains("路面凍結"), "warning guide snow");
        check(A2sConvert.warningGuide("雷注意報").isEmpty(), "warning guide none");
        // 🧪 世代管理そのもの
        Map<String, Integer> g0 = WarningTracker.advanceGenerations("test|area", Set.of("03", "05"));
        check(g0.get("03") == 0 && g0.get("05") == 0, "tracker initial generations");
        Map<String, Integer> g1 = WarningTracker.advanceGenerations("test|area", Set.of("03"));
        check(g1.get("03") == 0, "tracker surviving code keeps generation");
        Map<String, Integer> g2 = WarningTracker.advanceGenerations("test|area", Set.of("03", "05"));
        check(g2.get("05") == 1, "tracker reappeared code generation +1");
    }

    // ----------------------------------------
    // 🌀 台風
    // ----------------------------------------
    private static void testTyphoon() {
        String json = "{\"key\":\"typhoon:15\",\"kind\":\"typhoon\",\"time\":\"2026/11/28 09:00\","
            + "\"lines\":[\"台風第15号\",\"中心気圧 990hPa\"]}";
        List<Event> evs = A2sConvert.convertEvent(obj(json), LOCS);
        check(evs.size() == 1, "typhoon convert 1 event");
        Event ev = evs.get(0);
        check(ev.eventId.equals("a2s-typhoon:15"), "typhoon eventId from key");
        contains(ev.body, "台風第15号\n中心気圧 990hPa", "typhoon lines joined");
        contains(ev.body, "詳細は気象庁の台風情報を確認してください。", "typhoon footer");
        check(ev.severity == Severity.HIGH, "typhoon severity HIGH");
        check(A2sConvert.typhoonToEvent(obj("{\"key\":\"typhoon:99\",\"lines\":[]}")) == null, "typhoon empty lines -> null");
    }

    // ----------------------------------------
    // 📋 警報系10種別 (段階 4) — ハブ types.ts の形に沿ったフィクスチャ
    // ----------------------------------------
    private static final String FLOOD_JSON = """
{"key":"flood:水戸地方気象台:小貝川:小貝川","kind":"flood","source":"jma-xml","sources":["jma-xml"],
"receivedAt":"2026-11-28T09:00:00Z","updatedAt":"2026-11-28T09:00:00Z",
"office":"水戸地方気象台","river":"小貝川","rivers":["小貝川"],"area":"小貝川",
"category":"氾濫警戒情報","categoryCode":"30","severity":3,"cancelled":false,
"reportDatetime":"2026-11-28T09:00:00+09:00","time":"2026-11-28T09:00:00+09:00",
"title":"小貝川氾濫警戒情報","headline":"小貝川では、氾濫警戒水位に到達し、今後、水位はさらに上昇する見込みです。",
"text":"本文テキスト",
"stations":[{"name":"明野","waterLevel":"3.20","condition":"上昇"}]}
""";

    private static final String SEDIMENT_JSON = """
{"key":"sediment:群馬県:高崎市","kind":"sediment","source":"jma-xml","sources":["jma-xml"],
"receivedAt":"2026-11-28T09:00:00Z","updatedAt":"2026-11-28T09:00:00Z",
"prefName":"群馬県","cityName":"高崎市","cityCode":"1020200",
"reportDatetime":"2026-11-28T09:00:00+09:00","time":"2026-11-28T09:00:00+09:00",
"headline":"土砂災害警戒情報が発表されました。","released":false}
""";

    private static final String TORNADO_JSON = """
{"key":"tornado:前橋地方気象台:2026-11-28T09:00:00+09:00","kind":"tornado","source":"jma-xml","sources":["jma-xml"],
"receivedAt":"2026-11-28T09:00:00Z","updatedAt":"2026-11-28T09:00:00Z",
"office":"前橋地方気象台","areas":["群馬県南部"],
"reportDatetime":"2026-11-28T09:00:00+09:00","time":"2026-11-28T09:00:00+09:00",
"validUntil":"2026-11-28T10:00:00+09:00","headline":"竜巻注意情報が発表されました。","text":"本文テキスト","witnessed":true}
""";

    private static final String RECORD_RAIN_JSON = """
{"key":"record-rain:金沢地方気象台:2026-11-28T09:00:00+09:00","kind":"record-rain","source":"jma-xml","sources":["jma-xml"],
"receivedAt":"2026-11-28T09:00:00Z","updatedAt":"2026-11-28T09:00:00Z",
"office":"金沢地方気象台","areas":["石川県能登"],"station":"珠洲市付近","rainfallMm":100,"rainfallLabel":"約１００ミリ","rainfallType":"analysis",
"reportDatetime":"2026-11-28T09:00:00+09:00","time":"2026-11-28T09:00:00+09:00",
"headline":"珠洲市付近で約１００ミリ","text":"本文テキスト"}
""";

    private static final String LINEAR_RAIN_JSON = """
{"key":"linear-rain:福岡管区気象台:2026-11-28T09:00:00+09:00","kind":"linear-rain","source":"jma-xml","sources":["jma-xml"],
"receivedAt":"2026-11-28T09:00:00Z","updatedAt":"2026-11-28T09:00:00Z",
"office":"福岡管区気象台","title":"顕著な大雨に関する福岡県気象情報","areas":["福岡県"],
"reportDatetime":"2026-11-28T09:00:00+09:00","time":"2026-11-28T09:00:00+09:00",
"headline":"線状降水帯が発生しています。","text":"本文テキスト"}
""";

    private static final String VOLCANO_JSON = """
{"key":"volcano:桜島:噴火警報・予報:2026-11-28T09:00:00+09:00","kind":"volcano","source":"jma-xml","sources":["jma-xml"],
"receivedAt":"2026-11-28T09:00:00Z","updatedAt":"2026-11-28T09:00:00Z",
"volcanoName":"桜島","volcanoCode":"506","lat":31.59,"lon":130.65,
"category":"噴火警報・予報","level":3,"levelName":"入山規制","areas":["鹿児島市"],
"reportDatetime":"2026-11-28T09:00:00+09:00","time":"2026-11-28T09:00:00+09:00",
"title":"桜島噴火警報","headline":"噴火警戒レベルを3に引き上げました。","text":"本文テキスト",
"plume":null,"eruption":{"time":"2026-11-28T08:50:00+09:00","craterName":"南岳山頂火口"},"ashfall":null}
""";

    private static final String RIVER_JSON = """
{"key":"river:level:1234567890123","kind":"river","source":"kawabou","sources":["kawabou"],
"receivedAt":"2026-11-28T09:00:00Z","updatedAt":"2026-11-28T09:00:00Z",
"metric":"level","stationCode":"1234567890123","stationName":"明野","riverName":"小貝川","systemName":"利根川水系",
"lat":null,"lon":null,"value":3.2,"rain10m":null,"observedAt":"2026/11/28 09:00","time":"2026/11/28 09:00",
"levelState":"避難判断水位超過","stateSeverity":3,
"thresholds":{"standby":2.0,"caution":2.5,"refuge":3.0,"danger":3.5,"flood":null}}
""";

    private static final String DAM_JSON = """
{"key":"dam:1234567890456","kind":"dam","source":"kawabou","sources":["kawabou"],
"receivedAt":"2026-11-28T09:00:00Z","updatedAt":"2026-11-28T09:00:00Z",
"damCode":"1234567890456","name":"テストダム","riverName":"小貝川","systemName":"利根川水系",
"lat":null,"lon":null,"storageLevel":50.5,"storageRate":72.0,"inflow":12.0,"outflow":8.5,
"discharging":true,"observedAt":"2026/11/28 09:00","time":"2026/11/28 09:00"}
""";

    private static final String HEAT_JSON = """
{"key":"heat:100000","kind":"heat","source":"wbgt","sources":["wbgt"],
"receivedAt":"2026-11-28T09:00:00Z","updatedAt":"2026-11-28T09:00:00Z",
"areaCode":"100000","areaName":"群馬県","prefName":"群馬県","level":1,"levelName":"熱中症警戒アラート",
"target1":{"date":"2026/08/15","flag":1},"target2":{"date":"2026/08/16","flag":0},
"maxWbgt":31.5,"maxWbgtStation":"前橋","stations":[{"name":"前橋","wbgt":31.5},{"name":"高崎","wbgt":30.0}],
"reportDate":"2026/08/15","reportTime":"17:00","reportDatetime":"2026-08-15T17:00:00+09:00",
"time":"2026-08-15T17:00:00+09:00","released":false}
""";

    private static final String EVACUATION_JSON = """
{"key":"evacuation:12:市原市","kind":"evacuation","source":"evac-portal","sources":["evac-portal"],
"receivedAt":"2026-11-28T09:00:00Z","updatedAt":"2026-11-28T09:00:00Z",
"prefCode":"12","prefName":"千葉県","cityCode":"","cityName":"市原市","status":"issued","maxLevel":4,
"headline":"令和8年台風第25号","announcedAt":"2026/11/05 08:00","time":"2026/11/05 08:00",
"districts":[{"name":"青柳地区","category":"避難指示","level":4,"status":"issued","issuedAt":"2026/11/05 08:00","households":120,"people":300}],
"totalHouseholds":120,"totalPeople":300,"official":true,"sourceUrl":"https://example.invalid/evac"}
""";

    private static final String QUAKE_ADVISORY_JSON = """
{"key":"quake-advisory:気象庁:2026-11-28T09:00:00+09:00","kind":"quake-advisory","source":"jma-xml","sources":["jma-xml"],
"category":"nankai-temporary","keyword":"巨大地震注意","office":"気象庁","title":"南海トラフ地震臨時情報（巨大地震注意）",
"headline":"南海トラフ地震臨時情報が発表されました。","text":"本文テキスト",
"reportDatetime":"2026-11-28T09:00:00+09:00","time":"2026-11-28T09:00:00+09:00"}
""";

    private static final String WEATHER_INFO_JSON = """
{"key":"weather-info:前橋地方気象台:2026-11-28T09:00:00+09:00","kind":"weather-info","source":"jma-xml","sources":["jma-xml"],
"office":"前橋地方気象台","title":"大雨に関する群馬県気象情報","category":"大雨","areas":["群馬県"],
"reportDatetime":"2026-11-28T09:00:00+09:00","time":"2026-11-28T09:00:00+09:00",
"headline":"大雨に関する情報です。","text":"本文テキスト"}
""";

    private static final String POWER_OUTAGE_JSON = """
{"key":"power-outage:tepco-pg:13","kind":"power-outage","source":"power-outage","sources":["power-outage"],
"utilityId":"tepco-pg","utilityName":"東京電力パワーグリッド","prefCode":"13","prefName":"東京都","status":"ongoing",
"municipalities":[{"name":"新宿区","households":1200,"householdsLabel":"約1,200軒","lessThan":false,"districts":[{"name":"西新宿","households":200,"householdsLabel":"約200軒","lessThan":false}]}],
"totalHouseholds":1200,"totalHouseholdsLabel":"約1,200軒","reportedAt":"2026-11-28T09:00:00+09:00","time":"2026-11-28T09:00:00+09:00",
"sourceUrl":"https://example.invalid/outage","transition":"occurred"}
""";

    private static final String TELECOM_OUTAGE_JSON = """
{"key":"telecom-outage:docomo:kanto:20261128","kind":"telecom-outage","source":"telecom-outage","sources":["telecom-outage"],
"carrier":"docomo","carrierName":"NTTドコモ","status":"degraded",
"areas":[{"name":"東京都","status":"down"},{"name":"神奈川県","status":"degraded"}],
"startedAt":"2026-11-28T08:30:00+09:00","endedAt":null,"detail":"一部のエリアで通信サービスがご利用しづらい状況が発生しています。",
"reportedAt":null,"time":"2026-11-28T08:30:00+09:00","sourceUrl":"https://www.docomo.ne.jp/info/status/"}
""";

    // 🛣️ 道路規制情報 (MLIT 一覧由来。aegis-lib-road-closure の実キャプチャ
    // 期待値 (2026-12-03 取得) にハブの封筒を付けた形)
    private static final String ROAD_CLOSURE_JSON = """
{"key":"road-closure:国土交通省:国道16号:町田市相原町７２２番地先～町田市相原町７２０番地先間","kind":"road-closure","source":"mlit-road","sources":["mlit-road"],
"provider":"mlit","administrator":"国土交通省","roadName":"国道16号","routeCode":null,"direction":null,
"section":"町田市相原町７２２番地先～町田市相原町７２０番地先間","sectionStart":"町田市相原町７２２番地先","sectionEnd":"町田市相原町７２０番地先間",
"category":"planned-work","causeText":"水道工事","status":"active",
"startedAt":"2026-11-16T00:00:00+09:00","liftPlannedAt":"2027-01-25T00:00:00+09:00","announcedAt":null,
"prefecture":"東京都","roadClass":"national","winter":false,"lengthKm":0.04,"note":"2026/12/03 09:00～18:00",
"title":"国道16号 町田市相原町７２２番地先～町田市相原町７２０番地先間 通行止（水道工事）","time":"2026-11-16T00:00:00+09:00",
"sourceUrl":"https://www.road-info-prvs.mlit.go.jp/roadinfo/pc/pcTukokiseiList_83_1.html"}
""";

    // 🛣️ 道路規制情報 (NEXCO東日本 RSS 由来。同上)
    private static final String ROAD_CLOSURE_NEXCO_JSON = """
{"key":"road-closure:NEXCO東日本:道央自動車道:長万部IC～豊浦IC","kind":"road-closure","source":"mlit-road","sources":["mlit-road"],
"provider":"nexco-east-rss","administrator":"NEXCO東日本","roadName":"道央自動車道","routeCode":"E5","direction":"両方向",
"section":"長万部IC～豊浦IC","sectionStart":"長万部IC","sectionEnd":"豊浦IC",
"category":"emergency-work","causeText":"緊急","status":"active",
"startedAt":null,"liftPlannedAt":null,"announcedAt":"2026-12-02T17:28:44+09:00",
"prefecture":null,"roadClass":"expressway","winter":false,"lengthKm":null,"note":null,
"title":"【E5】道央自動車道 長万部IC⇔豊浦IC（両方向）緊急夜間通行止めのお知らせ","time":"2026-12-02T17:28:44+09:00",
"sourceUrl":"https://www.e-nexco.co.jp/pressroom/press_release/"}
""";

    private static final String TELECOM_RECOVERED_JSON = """
{"key":"telecom-outage:rakuten:12345","kind":"telecom-outage","source":"telecom-outage","sources":["telecom-outage"],
"carrier":"rakuten","carrierName":"楽天モバイル","status":"recovered",
"areas":[{"name":"東京都の一部"},{"name":"神奈川県の一部"}],
"startedAt":"2026-11-28T08:30:00+09:00","endedAt":"2026-11-28T10:15:00+09:00","detail":"通信サービスがご利用いただけない状況が発生していました。",
"reportedAt":"2026-11-28T10:20:00+09:00","time":"2026-11-28T08:30:00+09:00","sourceUrl":"https://network.mobile.rakuten.co.jp/info/failure/"}
""";

    private static void testAdvisoryKinds() {
        // 🌊 洪水予報
        List<Event> flood = A2sConvert.convertEvent(obj(FLOOD_JSON), LOCS);
        check(flood.size() == 1, "flood convert 1 event");
        Event fev = flood.get(0);
        check(fev.kind.equals("flood"), "flood internal kind");
        check(fev.title.equals("小貝川氾濫警戒情報"), "flood title");
        check(fev.severity == Severity.HIGH, "flood severity 3 -> HIGH");
        check(fev.colorHex.equals("#ef6c00"), "flood color severity 3");
        contains(fev.body, "発表時刻: 2026-11-28T09:00:00+09:00", "flood report time labelled 発表時刻");
        notContains(fev.body, "発生時刻", "flood never says 発生時刻");
        contains(fev.body, "対象観測所の現況: 明野 / 水位 3.20m / 上昇", "flood station line");
        check(fev.source.equals("A.A.S（気象庁 指定河川洪水予報）"), "flood source");
        check(fev.eventId.equals("a2s-flood:水戸地方気象台:小貝川:小貝川"), "flood eventId from key");
        String floodCancel = FLOOD_JSON.replace("\"cancelled\":false", "\"cancelled\":true");
        Event fcev = A2sConvert.convertEvent(obj(floodCancel), LOCS).get(0);
        check(fcev.title.endsWith("（解除）") && fcev.colorHex.equals("#43a047"), "flood cancelled title/color");

        // 🏔️ 土砂災害警戒情報
        Event sev = A2sConvert.convertEvent(obj(SEDIMENT_JSON), LOCS).get(0);
        check(sev.title.equals("土砂災害警戒情報 群馬県 高崎市"), "sediment title");
        check(sev.severity == Severity.HIGH && sev.colorHex.equals("#d32f2f"), "sediment severity/color");
        contains(sev.body, "発表時刻:", "sediment report time label");
        String sedRel = SEDIMENT_JSON.replace("\"released\":false", "\"released\":true");
        check(A2sConvert.convertEvent(obj(sedRel), LOCS).get(0).title.endsWith("（解除）"), "sediment released title");

        // 🌪️ 竜巻注意情報 (目撃情報あり)
        Event tev = A2sConvert.convertEvent(obj(TORNADO_JSON), LOCS).get(0);
        check(tev.title.equals("竜巻注意情報（目撃情報あり）"), "tornado witnessed title");
        check(tev.colorHex.equals("#e64a19"), "tornado color");
        contains(tev.body, "有効期限: 2026-11-28T10:00:00+09:00", "tornado valid until");

        // 🌧️ 記録的短時間大雨情報 (解析雨量の区別)
        Event rev = A2sConvert.convertEvent(obj(RECORD_RAIN_JSON), LOCS).get(0);
        check(rev.title.equals("記録的短時間大雨情報"), "record-rain title");
        contains(rev.body, "雨量（1時間）: 約１００ミリ（解析雨量）", "record-rain analysis label");
        String rrObs = RECORD_RAIN_JSON.replace("\"rainfallType\":\"analysis\"", "\"rainfallType\":\"observed\"");
        contains(A2sConvert.convertEvent(obj(rrObs), LOCS).get(0).body, "（観測）", "record-rain observed label");

        // 🌧️ 線状降水帯
        Event lev = A2sConvert.convertEvent(obj(LINEAR_RAIN_JSON), LOCS).get(0);
        check(lev.title.equals("顕著な大雨に関する福岡県気象情報"), "linear-rain title from telegram");
        check(lev.colorHex.equals("#5e35b1"), "linear-rain color");

        // 🌋 火山
        Event vev = A2sConvert.convertEvent(obj(VOLCANO_JSON), LOCS).get(0);
        check(vev.title.equals("桜島 噴火警報・予報"), "volcano title");
        check(vev.severity == Severity.HIGH && vev.colorHex.equals("#ef6c00"), "volcano level3 severity/color");
        contains(vev.body, "噴火警戒レベル: レベル3（入山規制）", "volcano level label");
        contains(vev.body, "噴火時刻: 2026-11-28T08:50:00+09:00 ／ 火口: 南岳山頂火口", "volcano eruption detail");
        String eruptionAlert = VOLCANO_JSON.replace("\"category\":\"噴火警報・予報\"", "\"category\":\"噴火速報\"");
        Event vaev = A2sConvert.convertEvent(obj(eruptionAlert), LOCS).get(0);
        check(vaev.severity == Severity.CRITICAL && vaev.colorHex.equals("#d32f2f"), "volcano eruption flash CRITICAL/red");

        // 🏞️ 河川 (観測時刻と明示し、発生時刻とは書かない)
        Event riev = A2sConvert.convertEvent(obj(RIVER_JSON), LOCS).get(0);
        check(riev.title.equals("小貝川 明野（避難判断水位超過）"), "river title");
        check(riev.severity == Severity.HIGH && riev.colorHex.equals("#e64a19"), "river severity/color state 3");
        contains(riev.body, "観測時刻: 2026/11/28 09:00", "river observed time label");
        notContains(riev.body, "発生時刻", "river never says 発生時刻");
        contains(riev.body, "現在水位: 3.2m", "river current level");
        contains(riev.body, "基準水位: 水防団待機 2m / 氾濫注意 2.5m / 避難判断 3m / 氾濫危険 3.5m", "river thresholds");
        contains(riev.body, "値は速報値（未精査）です。", "river provisional note");
        check(riev.source.equals("A.A.S（国土交通省 川の防災情報）"), "river source");

        // 🏞️ ダム (放流開始)
        Event dev = A2sConvert.convertEvent(obj(DAM_JSON), LOCS).get(0);
        check(dev.title.equals("テストダム（小貝川） 放流開始"), "dam title discharging");
        check(dev.colorHex.equals("#ef6c00"), "dam color discharging");
        contains(dev.body, "貯水率: 72%", "dam storage rate");
        contains(dev.body, "観測時刻: 2026/11/28 09:00", "dam observed time label");
        String damStop = DAM_JSON.replace("\"discharging\":true", "\"discharging\":false");
        Event dsev = A2sConvert.convertEvent(obj(damStop), LOCS).get(0);
        check(dsev.title.endsWith("放流停止") && dsev.colorHex.equals("#42a5f5"), "dam stopped title/color");

        // 🌡️ 熱中症
        Event hev = A2sConvert.convertEvent(obj(HEAT_JSON), LOCS).get(0);
        check(hev.title.equals("熱中症警戒アラート 群馬県"), "heat title");
        check(hev.severity == Severity.MEDIUM && hev.colorHex.equals("#ef6c00"), "heat level1 severity/color");
        contains(hev.body, "日最高WBGT: 31.5（前橋）", "heat max wbgt");
        contains(hev.body, "対象日: 当日（2026/08/15）", "heat target day");
        contains(hev.body, "発表時刻:", "heat report time label");

        // 🏃 避難情報 (公式ポータル)
        Event eev = A2sConvert.convertEvent(obj(EVACUATION_JSON), LOCS).get(0);
        check(eev.title.equals("避難情報 千葉県市原市"), "evacuation title");
        check(eev.severity == Severity.CRITICAL && eev.colorHex.equals("#8e24aa"), "evacuation L4 CRITICAL/purple");
        contains(eev.body, "警戒レベル: レベル4 避難指示", "evacuation level label");
        contains(eev.body, "青柳地区（避難指示）", "evacuation district line");
        contains(eev.body, "対象: 120世帯・300人", "evacuation totals");
        check(eev.source.equals("A.A.S（千葉県防災ポータル）"), "evacuation official source");
        notContains(eev.body, "非公式ソース", "evacuation official has no unofficial note");
        // 🏃 避難情報 (非公式フォールバックは媒体名で区別する)
        String evacYahoo = EVACUATION_JSON.replace("\"official\":true", "\"official\":false")
                .replace("\"source\":\"evac-portal\"", "\"source\":\"evac-yahoo\"");
        Event yev = A2sConvert.convertEvent(obj(evacYahoo), LOCS).get(0);
        check(yev.source.equals("A.A.S（Yahoo!天気・災害）"), "evacuation unofficial source names medium");
        contains(yev.body, "⚠️ 非公式ソース（Yahoo!天気・災害）", "evacuation unofficial note in body");
        // 🏃 避難情報 解除 (灰色)
        String evacLifted = EVACUATION_JSON.replace("\"status\":\"issued\"", "\"status\":\"lifted\"")
                .replace("\"maxLevel\":4", "\"maxLevel\":null");
        Event lev2 = A2sConvert.convertEvent(obj(evacLifted), LOCS).get(0);
        check(lev2.title.equals("避難情報 解除 千葉県市原市") && lev2.colorHex.equals("#78909c"), "evacuation lifted title/color");
        // 🏃 地区は10件で打ち切り「ほかN地区」
        StringBuilder districts = new StringBuilder();
        for (int i = 1; i <= 12; i++) {
            if (i > 1) districts.append(",");
            districts.append("{\"name\":\"地区").append(i).append("\",\"category\":\"避難指示\",\"level\":4,\"status\":\"issued\",\"issuedAt\":null,\"households\":null,\"people\":null}");
        }
        String evacMany = EVACUATION_JSON.replace(
                "{\"name\":\"青柳地区\",\"category\":\"避難指示\",\"level\":4,\"status\":\"issued\",\"issuedAt\":\"2026/11/05 08:00\",\"households\":120,\"people\":300}",
                districts.toString());
        contains(A2sConvert.convertEvent(obj(evacMany), LOCS).get(0).body, "ほか2地区", "evacuation district cap 10 + rest");

        // quake-advisory
        Event qaev = A2sConvert.convertEvent(obj(QUAKE_ADVISORY_JSON), LOCS).get(0);
        check(qaev.kind.equals("quake-advisory"), "quake-advisory internal kind");
        check(qaev.title.equals("南海トラフ地震臨時情報（巨大地震注意）"), "quake-advisory title");
        check(qaev.severity == Severity.HIGH && qaev.colorHex.equals("#ef6c00"), "quake-advisory 注意 severity/color");
        contains(qaev.body, "分類: 南海トラフ地震臨時情報", "quake-advisory category label");
        contains(qaev.body, "キーワード: 巨大地震注意", "quake-advisory keyword");
        contains(qaev.body, "発表時刻: 2026-11-28T09:00:00+09:00", "quake-advisory report time");
        String qaAlert = QUAKE_ADVISORY_JSON.replace("巨大地震注意", "巨大地震警戒");
        check(A2sConvert.convertEvent(obj(qaAlert), LOCS).get(0).severity == Severity.CRITICAL, "quake-advisory 警戒 CRITICAL");
        // weather-info
        Event wiev = A2sConvert.convertEvent(obj(WEATHER_INFO_JSON), LOCS).get(0);
        check(wiev.title.equals("大雨に関する群馬県気象情報"), "weather-info title");
        contains(wiev.body, "分類: 大雨", "weather-info category");
        contains(wiev.body, "対象地域: 群馬県", "weather-info areas");
        // power-outage
        Event poev = A2sConvert.convertEvent(obj(POWER_OUTAGE_JSON), LOCS).get(0);
        check(poev.title.contains("東京都"), "power-outage title pref");
        contains(poev.body, "合計: 約1,200軒", "power-outage total label");
        contains(poev.body, "新宿区 約1,200軒", "power-outage municipality");
        contains(poev.body, "西新宿 約200軒", "power-outage district pass-through");
        contains(poev.body, "遷移: 新規発生", "power-outage transition label");
        String poRec = POWER_OUTAGE_JSON.replace("\"status\":\"ongoing\"", "\"status\":\"recovered\"");
        check(A2sConvert.convertEvent(obj(poRec), LOCS).get(0).title.startsWith("停電復旧"), "power-outage recovered title");
        // telecom-outage (docomo: エリアごとの状態あり、reportedAt は null)
        Event toev = A2sConvert.convertEvent(obj(TELECOM_OUTAGE_JSON), LOCS).get(0);
        check(toev.kind.equals("telecom-outage"), "telecom-outage internal kind");
        check(toev.title.equals("通信障害 NTTドコモ（利用しづらい）"), "telecom-outage title carrier + status label");
        check(toev.severity == Severity.MEDIUM && toev.colorHex.equals("#ef6c00"), "telecom-outage degraded severity/color");
        contains(toev.body, "事業者: NTTドコモ", "telecom-outage carrier name");
        contains(toev.body, "状態: 利用しづらい", "telecom-outage status label not raw English");
        notContains(toev.body, "degraded", "telecom-outage never renders raw degraded");
        contains(toev.body, "影響エリア（2件）: 東京都（利用不可）、神奈川県（利用しづらい）", "telecom-outage docomo per-area status");
        contains(toev.body, "概要: 一部のエリアで通信サービスがご利用しづらい状況が発生しています。", "telecom-outage detail");
        contains(toev.body, "発生時刻: 2026-11-28T08:30:00+09:00", "telecom-outage startedAt labelled 発生時刻");
        notContains(toev.body, "掲載時刻", "telecom-outage null reportedAt omitted");
        contains(toev.body, "出典: https://www.docomo.ne.jp/info/status/", "telecom-outage source url");
        check(toev.source.equals("A.A.S（通信事業者 通信障害情報）"), "telecom-outage source");
        check(toev.eventId.equals("a2s-telecom-outage:docomo:kanto:20261128"), "telecom-outage eventId from key");
        check(toev.occurredAt.equals("2026-11-28T08:30:00+09:00"), "telecom-outage occurredAt is hub time");
        // telecom-outage down (代表状態が利用不可なら HIGH/赤)
        String toDown = TELECOM_OUTAGE_JSON.replace("\"status\":\"degraded\",\n\"areas\"", "\"status\":\"down\",\n\"areas\"");
        Event tdev = A2sConvert.convertEvent(obj(toDown), LOCS).get(0);
        check(tdev.severity == Severity.HIGH && tdev.colorHex.equals("#d32f2f"), "telecom-outage down severity/color");
        contains(tdev.body, "状態: 利用不可", "telecom-outage down label");
        // telecom-outage recovered (配信専用。エリアに状態なし、復旧・掲載時刻あり)
        Event trev = A2sConvert.convertEvent(obj(TELECOM_RECOVERED_JSON), LOCS).get(0);
        check(trev.title.equals("通信障害復旧 楽天モバイル"), "telecom-outage recovered title");
        check(trev.severity == Severity.MEDIUM && trev.colorHex.equals("#43a047"), "telecom-outage recovered severity/color");
        contains(trev.body, "状態: 復旧", "telecom-outage recovered label");
        contains(trev.body, "影響エリア（2件）: 東京都の一部、神奈川県の一部", "telecom-outage areas without status");
        contains(trev.body, "復旧時刻: 2026-11-28T10:15:00+09:00", "telecom-outage endedAt labelled 復旧時刻");
        contains(trev.body, "掲載時刻: 2026-11-28T10:20:00+09:00", "telecom-outage reportedAt labelled 掲載時刻");
        // telecom-outage 未知の状態値は素通し (transition と同じ流儀)
        String toUnknown = TELECOM_OUTAGE_JSON.replace("\"status\":\"degraded\",\n\"areas\"", "\"status\":\"partial\",\n\"areas\"");
        contains(A2sConvert.convertEvent(obj(toUnknown), LOCS).get(0).body, "状態: partial", "telecom-outage unknown status passes through");
        // road-closure (MLIT 由来: 都道府県・区間・原因・規制期間あり)
        Event rcev = A2sConvert.convertEvent(obj(ROAD_CLOSURE_JSON), LOCS).get(0);
        check(rcev.kind.equals("road-closure"), "road-closure internal kind");
        check(rcev.title.equals("国道16号 町田市相原町７２２番地先～町田市相原町７２０番地先間 通行止（水道工事）"), "road-closure title from hub");
        check(rcev.severity == Severity.HIGH && rcev.colorHex.equals("#e64a19"), "road-closure active severity/color");
        contains(rcev.body, "都道府県: 東京都", "road-closure prefecture");
        contains(rcev.body, "路線: 国道16号", "road-closure road name");
        contains(rcev.body, "区間: 町田市相原町７２２番地先～町田市相原町７２０番地先間", "road-closure section");
        contains(rcev.body, "原因: 工事・作業（水道工事）", "road-closure cause category label + source text");
        contains(rcev.body, "状態: 通行止め", "road-closure active status label");
        notContains(rcev.body, "planned-work", "road-closure never renders raw category");
        contains(rcev.body, "道路種別: 国道", "road-closure road class label");
        contains(rcev.body, "管理者: 国土交通省", "road-closure administrator");
        contains(rcev.body, "規制開始時刻: 2026-11-16T00:00:00+09:00", "road-closure startedAt labelled 規制開始時刻");
        contains(rcev.body, "解除予定時刻: 2027-01-25T00:00:00+09:00", "road-closure liftPlannedAt labelled 解除予定時刻");
        notContains(rcev.body, "発表時刻", "road-closure MLIT has no announcedAt");
        notContains(rcev.body, "方向", "road-closure MLIT has no direction");
        contains(rcev.body, "規制延長: 0.04km", "road-closure length");
        contains(rcev.body, "備考: 2026/12/03 09:00～18:00", "road-closure note");
        contains(rcev.body, "出典: https://www.road-info-prvs.mlit.go.jp/roadinfo/pc/pcTukokiseiList_83_1.html", "road-closure source url");
        check(rcev.source.equals("A.A.S（国土交通省 道路情報提供システム・NEXCO東日本）"), "road-closure source");
        check(rcev.eventId.equals("a2s-road-closure:国土交通省:国道16号:町田市相原町７２２番地先～町田市相原町７２０番地先間"), "road-closure eventId from key");
        check(rcev.occurredAt.equals("2026-11-16T00:00:00+09:00"), "road-closure occurredAt is hub time");
        // road-closure (NEXCO RSS 由来: 路線番号・方向・発表時刻あり、都道府県なし)
        Event rnev = A2sConvert.convertEvent(obj(ROAD_CLOSURE_NEXCO_JSON), LOCS).get(0);
        check(rnev.title.equals("【E5】道央自動車道 長万部IC⇔豊浦IC（両方向）緊急夜間通行止めのお知らせ"), "road-closure nexco title");
        contains(rnev.body, "路線: 道央自動車道（E5）", "road-closure route code alongside road name");
        contains(rnev.body, "方向: 両方向", "road-closure direction");
        contains(rnev.body, "原因: 緊急工事（緊急）", "road-closure nexco cause");
        contains(rnev.body, "道路種別: 高速道路", "road-closure expressway class label");
        contains(rnev.body, "発表時刻: 2026-12-02T17:28:44+09:00", "road-closure announcedAt labelled 発表時刻");
        notContains(rnev.body, "都道府県", "road-closure nexco has no prefecture");
        notContains(rnev.body, "規制開始時刻", "road-closure nexco has no startedAt");
        notContains(rnev.body, "規制延長", "road-closure nexco has no length");
        // road-closure 解除 (status=lifted は最後に有効だった内容のまま届く)
        String rcLifted = ROAD_CLOSURE_JSON.replace("\"status\":\"active\"", "\"status\":\"lifted\"");
        Event rlev = A2sConvert.convertEvent(obj(rcLifted), LOCS).get(0);
        check(rlev.title.endsWith("（解除）"), "road-closure lifted title marked 解除");
        check(rlev.severity == Severity.MEDIUM && rlev.colorHex.equals("#43a047"), "road-closure lifted severity/color");
        contains(rlev.body, "状態: 解除", "road-closure lifted status label");
        // road-closure 冬期通行止めはその旨を出す
        String rcWinter = ROAD_CLOSURE_JSON.replace("\"winter\":false", "\"winter\":true");
        contains(A2sConvert.convertEvent(obj(rcWinter), LOCS).get(0).body, "冬期通行規制（冬期通行止め）です。", "road-closure winter flag rendered");
        // road-closure 未知の原因分類は素通し (他の語彙と同じ流儀)
        String rcUnknown = ROAD_CLOSURE_JSON.replace("\"category\":\"planned-work\"", "\"category\":\"mystery\"");
        contains(A2sConvert.convertEvent(obj(rcUnknown), LOCS).get(0).body, "原因: mystery（水道工事）", "road-closure unknown category passes through");
        // telecom-outage エリアは10件で打ち切り「ほかN件」
        StringBuilder areas = new StringBuilder();
        for (int i = 1; i <= 12; i++) {
            if (i > 1) areas.append(",");
            areas.append("{\"name\":\"エリア").append(i).append("\"}");
        }
        String toMany = TELECOM_RECOVERED_JSON.replace(
                "{\"name\":\"東京都の一部\"},{\"name\":\"神奈川県の一部\"}", areas.toString());
        contains(A2sConvert.convertEvent(obj(toMany), LOCS).get(0).body, "ほか2件", "telecom-outage area cap 10 + rest");
        // extensions: EEW lgForecast, quake lg, tsunami observations
        String eewLg = EEW_JSON.replace("\"areaScales\":[{\"pref\":\"群馬県\",\"name\":\"群馬県南部\",\"scale\":45,\"scaleTo\":99}]",
                "\"lgForecast\":{\"from\":2,\"to\":3},\"areaScales\":[{\"pref\":\"群馬県\",\"name\":\"群馬県南部\",\"scale\":45,\"scaleTo\":99,\"lgFrom\":2,\"lgTo\":3}]");
        Event lgEew = A2sConvert.convertEvent(obj(eewLg), LOCS).get(0);
        contains(lgEew.body, "予想長周期地震動階級: 階級2〜階級3", "eew lgForecast plain classes");
        contains(lgEew.body, "群馬県南部 階級2〜階級3", "eew area lg");
        String quakeLg = QUAKE_JSON.replace("\"prefScales\"",
                "\"lg\":{\"maxLgInt\":3,\"category\":2,\"areas\":[{\"pref\":\"群馬県\",\"name\":\"群馬県南部\",\"maxLgInt\":3}],\"stations\":[{\"name\":\"高崎市\",\"lgInt\":3}]},\"prefScales\"");
        contains(A2sConvert.convertEvent(obj(quakeLg), LOCS).get(0).body, "長周期地震動階級: 最大階級3", "quake observed lg");
        contains(A2sConvert.convertEvent(obj(quakeLg), LOCS).get(0).body, "カテゴリ2", "quake lg category");
        contains(A2sConvert.convertEvent(obj(quakeLg), LOCS).get(0).body, "高崎市 階級3", "quake lg station");
        String tsunamiObs = TSUNAMI_JSON.replace("\"areas\":[",
                "\"observations\":[{\"station\":\"石巻\",\"observedAt\":\"2026/11/28 09:20\",\"height\":0.5,\"heightLabel\":\"0.5m\",\"offshore\":false},{\"station\":\"沖合GPS\",\"observedAt\":\"2026/11/28 09:15\",\"height\":0.3,\"heightLabel\":\"0.3m\",\"offshore\":true}],\"areas\":[");
        Event tobs = A2sConvert.convertEvent(obj(tsunamiObs), LOCS).get(0);
        contains(tobs.body, "津波観測値: 石巻 0.5m", "tsunami observation coastal");
        contains(tobs.body, "沖合GPS（沖合） 0.3m", "tsunami observation offshore");

        // 🏷️ ラベル・色表の正典チェック
        check(aegis.parse.AdvisoryLabels.KIND_LABELS.size() == 20, "kind labels cover all 20");
        check(aegis.parse.AdvisoryLabels.kindLabel("road-closure").equals("道路規制情報"), "road-closure kind label");
        check(aegis.parse.AdvisoryLabels.roadClosureCategoryLabel("weather-disaster").equals("気象・災害"), "road-closure category label");
        check(aegis.parse.AdvisoryLabels.roadClosureClassLabel("prefectural").equals("都道府県道"), "road-closure class label");
        check(aegis.parse.AdvisoryLabels.evacuationColor("issued", 5).equals("#212121"), "evac color L5 black");
        check(aegis.parse.AdvisoryLabels.evacuationColor("issued", 3).equals("#d32f2f"), "evac color L3 red");
        check(aegis.parse.AdvisoryLabels.evacuationColor("issued", null).equals("#ef6c00"), "evac color no-level orange");
        check(aegis.parse.AdvisoryLabels.floodColor(5, false).equals("#8e24aa"), "flood color severity 5");
        check(aegis.parse.AdvisoryLabels.riverColor(-1).equals("#757575"), "river color missing");
        check(aegis.parse.AdvisoryLabels.heatColor(3).equals("#8e24aa"), "heat color level 3");
        check(A2sClient.ADVISORY_FETCH_LIMITS.size() == 12
                && A2sClient.ADVISORY_FETCH_LIMITS.containsKey("telecom-outage")
                && !A2sClient.ADVISORY_FETCH_LIMITS.containsKey("river")
                && !A2sClient.ADVISORY_FETCH_LIMITS.containsKey("dam")
                && !A2sClient.ADVISORY_FETCH_LIMITS.containsKey("road-closure"), "river/dam/road-closure excluded from REST polling (SSE only)");
    }

    // ----------------------------------------
    // 🚫 無言破棄の禁止: 全20種別を1件ずつ流してどれも落ちないこと
    // ----------------------------------------
    private static void testNoSilentDiscard() {
        List<String> fixtures = List.of(QUAKE_JSON, EEW_JSON, TSUNAMI_JSON,
                warningJson("100000", "100010", "南部", "{\"code\":\"03\",\"name\":\"大雨警報\",\"status\":\"発表\",\"severity\":3}", false),
                "{\"key\":\"typhoon:15\",\"kind\":\"typhoon\",\"time\":\"2026/11/28 09:00\",\"lines\":[\"台風第15号\"]}",
                FLOOD_JSON, SEDIMENT_JSON, TORNADO_JSON, RECORD_RAIN_JSON, LINEAR_RAIN_JSON,
                VOLCANO_JSON, RIVER_JSON, DAM_JSON, HEAT_JSON, EVACUATION_JSON,
                QUAKE_ADVISORY_JSON, WEATHER_INFO_JSON, POWER_OUTAGE_JSON, TELECOM_OUTAGE_JSON,
                ROAD_CLOSURE_JSON);
        check(fixtures.size() == 20, "no-discard fixtures cover 20 kinds");
        check(A2sConvert.EVENT_KINDS.size() == 20, "EVENT_KINDS has 20 entries");
        for (String json : fixtures) {
            Map<String, Object> e = obj(json);
            String kind = String.valueOf(e.get("kind"));
            check(A2sConvert.isA2sEvent(e), "no-discard validates " + kind);
            check(!A2sConvert.convertEvent(e, LOCS).isEmpty(), "no-discard converts " + kind);
        }
        // 📡 SSE フレームでも新種別が素通りしない (再生でないフレームは変換される)
        A2sStream stream = new A2sStream("http://127.0.0.1:1", "token", LOCS, evs -> {});
        check(!stream.handleFrame(new A2sStream.SseParser.Frame("flood", FLOOD_JSON), false), "stream accepts flood frame");
        A2sStream stream2 = new A2sStream("http://127.0.0.1:1", "token", LOCS, evs -> {});
        check(stream2.handleEventJson(Json.parse(FLOOD_JSON), false).size() == 1, "stream converts flood event");
        A2sStream stream3 = new A2sStream("http://127.0.0.1:1", "token", LOCS, evs -> {});
        check(!stream3.handleFrame(new A2sStream.SseParser.Frame("road-closure", ROAD_CLOSURE_JSON), false), "stream accepts road-closure frame");
        A2sStream stream4 = new A2sStream("http://127.0.0.1:1", "token", LOCS, evs -> {});
        check(stream4.handleEventJson(Json.parse(ROAD_CLOSURE_JSON), false).size() == 1, "stream converts road-closure event");
        // 🏞️ 河川・ダムの空集合・欠測でもエラーにしない (川の防災情報は
        // 本番で取り込み無効のため、空・欠落が通常状態)
        String riverMissing = RIVER_JSON.replace("\"value\":3.2", "\"value\":null");
        Event rmev = A2sConvert.convertEvent(obj(riverMissing), LOCS).get(0);
        contains(rmev.body, "現在水位: 欠測", "river missing value renders 欠測");
        String riverEmptyThresholds = RIVER_JSON.replace(
                "\"thresholds\":{\"standby\":2.0,\"caution\":2.5,\"refuge\":3.0,\"danger\":3.5,\"flood\":null}",
                "\"thresholds\":{\"standby\":null,\"caution\":null,\"refuge\":null,\"danger\":null,\"flood\":null}");
        Event rte = A2sConvert.convertEvent(obj(riverEmptyThresholds), LOCS).get(0);
        notContains(rte.body, "基準水位", "river all-null thresholds omitted");
        String damMissing = DAM_JSON.replace("\"storageRate\":72.0", "\"storageRate\":null")
                .replace("\"outflow\":8.5", "\"outflow\":null");
        Event dmev = A2sConvert.convertEvent(obj(damMissing), LOCS).get(0);
        contains(dmev.body, "貯水率: 欠測", "dam missing rate renders 欠測");
        contains(dmev.body, "全放流量: 欠測", "dam missing outflow renders 欠測");
        check(A2sClient.parseEventsResponse(Json.parse("{\"events\":[]}")).isEmpty(), "empty events response ok");
    }

    // ----------------------------------------
    // 🌐 REST クライアントの URL と応答解析
    // ----------------------------------------
    private static void testClientUrls() {
        check(A2sClient.eventsUrl("http://h:8730/", "quake", null, 0).equals("http://h:8730/v1/events?kind=quake"), "eventsUrl kind");
        check(A2sClient.eventsUrl("http://h:8730", null, "2026-11-28T00:00:00Z", 50)
            .equals("http://h:8730/v1/events?since=2026-11-28T00:00:00Z&limit=50"), "eventsUrl since+limit");
        check(A2sClient.eventsUrl("http://h:8730", null, null, 0).equals("http://h:8730/v1/events"), "eventsUrl bare");
        check(A2sClient.statusUrl("http://h:8730/").equals("http://h:8730/v1/status"), "statusUrl");
        Object resp = Json.parse("{\"events\":[" + QUAKE_JSON + ",{\"key\":\"bad\",\"kind\":\"quake\"}]}");
        check(A2sClient.parseEventsResponse(resp).size() == 1, "parseEventsResponse filters invalid");
        check(A2sClient.parseEventsResponse(Json.parse("{}")).isEmpty(), "parseEventsResponse empty");
    }

    // ----------------------------------------
    // 📡 SSE（パーサ・再生ガード・重複判定・再接続）
    // ----------------------------------------
    private static void testStream() {
        A2sStream.SseParser p = new A2sStream.SseParser();
        List<A2sStream.SseParser.Frame> frames = p.push("event: quake\ndata: {\"a\":1}\n\n");
        check(frames.size() == 1 && frames.get(0).type().equals("quake"), "sse basic frame");
        check(frames.get(0).data().equals("{\"a\":1}"), "sse frame data");
        check(p.push(": heartbeat\n\n").isEmpty(), "sse comment ignored");
        List<A2sStream.SseParser.Frame> multi = p.push("data: line1\ndata: line2\n\n");
        check(multi.size() == 1 && multi.get(0).data().equals("line1\nline2"), "sse multi data lines");
        check(multi.get(0).type().equals("message"), "sse default type message");
        // 📝 チャンク分割されても組み立てられる
        A2sStream.SseParser p2 = new A2sStream.SseParser();
        check(p2.push("event: ee").isEmpty(), "sse partial no frame");
        List<A2sStream.SseParser.Frame> joined = p2.push("w\ndata: x\n\n");
        check(joined.size() == 1 && joined.get(0).type().equals("eew"), "sse chunked assembly");

        check(A2sStream.reconnectDelayMs(0) == 5000, "reconnect delay 0");
        check(A2sStream.reconnectDelayMs(1) == 10000, "reconnect delay 1");
        check(A2sStream.reconnectDelayMs(2) == 30000, "reconnect delay 2");
        check(A2sStream.reconnectDelayMs(99) == 60000, "reconnect delay capped");

        List<Event> received = new ArrayList<>();
        A2sStream stream = new A2sStream("http://127.0.0.1:1", "token", LOCS, received::addAll);
        check(stream.markIfNew("k1", "u1"), "markIfNew first");
        check(!stream.markIfNew("k1", "u1"), "markIfNew same content dup");
        check(stream.markIfNew("k1", "u2"), "markIfNew updated content");
        check(!stream.markIfNew("", "u1"), "markIfNew empty key");
        // 📝 再生イベントは状態へマージするだけで通知しない
        Object quakeObj = Json.parse(QUAKE_JSON);
        check(stream.handleEventJson(quakeObj, true).isEmpty(), "stream replay not notified");
        check(stream.handleEventJson(quakeObj, false).isEmpty(), "stream replayed content deduped after ready");
        // 📝 新しい更新は変換されて返る
        String upd = QUAKE_JSON.replace("\"maxScale\":45", "\"maxScale\":50")
                .replace("09:01:00+09:00", "09:02:00+09:00");
        check(stream.handleEventJson(Json.parse(upd), false).size() == 1, "stream new update converted");
        // 📝 不正なイベントは握って空
        check(stream.handleEventJson(Json.parse("{\"kind\":\"quake\"}"), false).isEmpty(), "stream invalid swallowed");
        // 📝 フレーム処理: ready で再生終了、対象外種別は素通り
        boolean replay = stream.handleFrame(new A2sStream.SseParser.Frame("ready", ""), true);
        check(!replay, "stream ready ends replay");
        check(stream.handleFrame(new A2sStream.SseParser.Frame("master", "{}"), false) == false, "stream ignores other types");
        check(stream.noteFailureAndDelay() == 5000, "stream failure delay 1st");
        check(stream.noteFailureAndDelay() == 10000, "stream failure delay 2nd");
        stream.noteConnected();
        check(stream.noteFailureAndDelay() == 5000, "stream failure delay resets after connect");
    }

    // ----------------------------------------
    // 🌦️ 気象庁予報
    // ----------------------------------------
    private static final String FORECAST_JSON = """
[{"publishingOffice":"前橋地方気象台","reportDatetime":"2026-11-28T05:00:00+09:00","timeSeries":[
{"timeDefines":["2026-11-28T05:00:00+09:00","2026-11-29T00:00:00+09:00"],"areas":[
{"area":{"name":"南部","code":"100010"},"weathers":["晴れ","曇り"],"winds":["北西の風","南の風"]},
{"area":{"name":"北部","code":"100020"},"weathers":["曇り","雨"],"winds":["北の風","北の風"]}]},
{"timeDefines":["2026-11-28T06:00:00+09:00","2026-11-28T12:00:00+09:00","2026-11-28T18:00:00+09:00","2026-11-29T00:00:00+09:00"],"areas":[
{"area":{"name":"南部","code":"100010"},"pops":["10","20","30","40"]}]},
{"timeDefines":["2026-11-28T09:00:00+09:00","2026-11-29T09:00:00+09:00"],"areas":[
{"area":{"name":"前橋","code":"100010"},"temps":["5","15","6","16"]}]}
]}]
""";

    private static void testJmaForecast() {
        Object data = Json.parse(FORECAST_JSON);
        check(JmaForecast.forecastAreaCode(data, "南部").equals("100010"), "forecast area code");
        check(JmaForecast.forecastAreaCode(data, "存在しない").isEmpty(), "forecast area code missing");
        // 🕐 parseForecast は降水確率の経過枠フィルタと気温の日付振り分けに基準時刻を
        // 使うため、固定日時フィクスチャ（2026-11-28）の検証は実行日で結果が変わる。
        // 基準時刻をフィクスチャ当日の 13:00 に固定する（この時刻では 6〜12時枠が
        // 経過済みで落ち、12〜18時枠が残る。時刻依存テストの固定時刻化。DESIGN.md 判断記録9）
        LocalDateTime forecastNow = LocalDateTime.of(2026, 11, 28, 13, 0);
        Event ev = JmaForecast.parseForecast(data, TAKASAKI, forecastNow);
        check(ev!= null, "forecast parsed");
        contains(ev.body, "高崎: 今日 晴れ", "forecast today weather");
        contains(ev.body, "明日 曇り", "forecast tomorrow weather");
        contains(ev.body, "降水確率:", "forecast pops present");
        contains(ev.body, "12〜18時20%", "forecast pops keeps unexpired slot");
        notContains(ev.body, "6〜12時10%", "forecast pops drops expired slot");
        contains(ev.body, "気温（前橋）: 今日 5〜15℃ / 明日 6〜16℃", "forecast temps by date");
        contains(ev.body, "出典: 概況・降水確率・気温は気象庁", "forecast source role note");
        check(ev.source.equals("気象庁（前橋地方気象台）"), "forecast source office");
        // 📝 区域が一致しない地点は先頭区域＋注記
        Location nowhere = new Location("未知", 0, 0, "100000", "西部");
        Event fev = JmaForecast.parseForecast(data, nowhere, forecastNow);
        contains(fev.body, "注: 指定区域（西部）と一致しないため", "forecast fallback note");
        // 🕐 降水確率の時刻フィルタ: 2026-11-28 13:00 時点では 06〜12時枠（終了12時）は経過済み
        String pops = JmaForecast.popsText(data, "100010", LocalDateTime.of(2026, 11, 28, 13, 0));
        notContains(pops, "6〜12時", "pops expired slot filtered");
        contains(pops, "12〜18時20%", "pops current slot kept");
        // 🧪 tempsByDate: 同数形式（午前=最低）
        List<Object> temps = List.of("5", "15", "6", "16");
        List<Object> defs = List.of("2026-11-28T00:00:00+09:00", "2026-11-28T12:00:00+09:00",
        "2026-11-29T00:00:00+09:00", "2026-11-29T12:00:00+09:00");
        String byDate = JmaForecast.tempsByDate(temps, defs, LocalDate.of(2026, 11, 28));
        check(byDate.equals("今日 5〜15℃ / 明日 6〜16℃"), "tempsByDate same-count form");
        check(JmaForecast.tempsByDate(temps, List.of(), LocalDate.of(2026, 11, 28)).isEmpty(), "tempsByDate no defines");
        // 🧪 区域コードキャッシュ: 空はキャッシュしない
        check(!JmaForecast.cacheAreaCode("test|empty", ""), "area code empty not cached");
        check(JmaForecast.cacheAreaCode("test|ok", "123"), "area code cached");
        check(JmaForecast.cachedAreaCode("test|ok").equals("123"), "area code read back");
        // 🧪 警報コード表
        check(JmaForecast.WARNING_CODES.get("33").equals("大雨特別警報"), "warning code table special");
        check(JmaForecast.WARNING_CODES.get("03").equals("大雨警報"), "warning code table rain");
        // 🧪 popsRows
        List<WeatherTables.PopRow> rows = JmaForecast.popsRows(data, "100010", LocalDateTime.of(2026, 11, 28, 5, 0));
        check(rows.size() == 4 && rows.get(0).label().equals("6〜12時"), "popsRows basic");
    }

    // ----------------------------------------
    // 🌤️ Open-Meteo
    // ----------------------------------------
    private static final String METEO_JSON = """
{"current":{"time":"2026-11-28T10:00","temperature_2m":12.0,"weather_code":61,"wind_speed_10m":10.0},
"daily":{"time":["2026-11-28","2026-11-29"],
"weather_code_jma_seamless":[61,3],
"temperature_2m_max_jma_seamless":[15.0,14.0],
"temperature_2m_min_jma_seamless":[5.0,6.0],
"precipitation_probability_max_ecmwf_ifs025":[90,20],
"precipitation_sum_jma_seamless":[12.5,0.0]}}
""";

    private static void testOpenMeteo() {
        Object data = Json.parse(METEO_JSON);
        Event ev = OpenMeteo.parseCurrent(data, TAKASAKI);
        contains(ev.body, "高崎: 現在 雨 12℃", "meteo current");
        contains(ev.body, "今日 5〜15℃", "meteo today range");
        contains(ev.body, "降水確率 最大90%", "meteo pop from ecmwf suffix");
        contains(ev.body, "降水量 今日 12.5mm", "meteo precip");
        contains(ev.body, "週間: 11/28 🌧 5〜15℃ / 11/29 ☁ 6〜14℃", "meteo weekly line");
        check(ev.actionGuide.contains("大きめの傘"), "meteo umbrella guide at pop 90");
        check(ev.source.equals(OpenMeteo.SOURCE_LABEL), "meteo source label");
        // 📝 接尾辞なしキー（無印キー）しか無い応答は明示的な失敗とする:
        // 別モデルの値かもしれない無印キーを黙って流用せず ModelDataException を投げる
        Object plain = Json.parse("{\"current\":{\"time\":\"t\",\"temperature_2m\":20.0,\"weather_code\":0,\"wind_speed_10m\":3.0},"
            + "\"daily\":{\"time\":[\"2026-11-28\"],\"weather_code\":[0],\"temperature_2m_max\":[22.0],\"temperature_2m_min\":[10.0],"
            + "\"precipitation_probability_max\":[10],\"precipitation_sum\":[0.0]}}");
        boolean plainThrew = false;
        try { OpenMeteo.parseCurrent(plain, TAKASAKI); }
        catch (OpenMeteo.ModelDataException e) { plainThrew = true; }
        check(plainThrew, "meteo plain keys rejected as explicit failure");
        boolean arrThrew = false;
        try { OpenMeteo.arrJma(Json.obj(Json.obj(plain).get("daily")), "temperature_2m_max"); }
        catch (OpenMeteo.ModelDataException e) { arrThrew = true; }
        check(arrThrew, "meteo arrJma missing model key throws");
        boolean ecmwfThrew = false;
        try { OpenMeteo.arrEcmwf(Json.obj(Json.obj(plain).get("daily")), "precipitation_probability_max"); }
        catch (OpenMeteo.ModelDataException e) { ecmwfThrew = true; }
        check(ecmwfThrew, "meteo arrEcmwf missing model key throws");
        // 🧪 整形・絵文字・アイコン
        check(OpenMeteo.fmtNum(12.0).equals("12"), "fmtNum integer");
        check(OpenMeteo.fmtNum(12.5).equals("12.5"), "fmtNum decimal");
        check(OpenMeteo.wmoEmoji(0).equals("☀"), "wmo emoji sunny");
        check(OpenMeteo.wmoEmoji(95).equals("⛈"), "wmo emoji thunder");
        check(OpenMeteo.wxIcon(0, 90, 12).equals("🌧"), "wxIcon rain priority");
        check(OpenMeteo.wxIcon(0, 0, 23).equals("🌙"), "wxIcon night moon");
        check(OpenMeteo.wxIcon(0, 0, 12).equals("☀"), "wxIcon day sun");
        check(OpenMeteo.MODELS.equals("jma_seamless,ecmwf_ifs025"), "meteo models fixed order");
        // 🧪 時間別テーブル: 3時間区間の集約と区間最大
        // 🕐 基準時刻は3時間区間の境界（15時）に固定する。now() 基準で組み立てると
        // 開始時刻の3での剰余によってブロック数が変わり、実行時刻で成否が変わる
        // （時刻依存テストの固定時刻化。DESIGN.md 判断記録参照）
        LocalDateTime base = LocalDateTime.of(2026, 11, 28, 15, 0);
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");
        StringBuilder times = new StringBuilder(), temps = new StringBuilder(), codes = new StringBuilder(),
            pops = new StringBuilder(), precips = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            if (i > 0) { times.append(","); temps.append(","); codes.append(","); pops.append(","); precips.append(",");}
            times.append("\"").append(base.plusHours(i).format(fmt)).append("\"");
            temps.append(10 + i);
            codes.append(3);
            pops.append(i == 1? 80: 10);
            precips.append("1.0");
        }
        Map<String, Object> hourly = Json.obj(Json.parse("{\"time\":[" + times + "],\"temperature_2m_jma_seamless\":[" + temps
            + "],\"weather_code_jma_seamless\":[" + codes + "],\"precipitation_probability_ecmwf_ifs025\":[" + pops
            + "],\"precipitation_jma_seamless\":[" + precips + "]}"));
        List<WeatherTables.HourRow> rows = OpenMeteo.hourlyRows(hourly, base.minusMinutes(1));
        check(rows.size() == 2, "hourly rows 3h blocks");
        check(rows.get(0).popMax().equals("80"), "hourly block popMax captures peak");
        check(rows.get(0).precip().equals("3"), "hourly block precip sum");
        // 🧪 週間テーブル
        Map<String, Object> daily = Json.obj(Json.obj(data).get("daily"));
        List<WeatherTables.DayRow> wrows = OpenMeteo.weeklyRows(daily);
        check(wrows.size() == 2 && wrows.get(0).temp().equals("5〜15"), "weekly rows");
        check(wrows.get(0).pop().equals("90"), "weekly rows pop");
    }

    // ----------------------------------------
    // 📰 ニュース
    // ----------------------------------------
    private static void testNews() {
        check(NewsFeed.decodeEntities("a&lt;b&amp;c&#x9707;").equals("a<b&c震"), "news entity decode");
        check(NewsFeed.decodeEntities("通常テキスト").equals("通常テキスト"), "news entity plain");
        check(NewsFeed.summarizeDesc("<p>abc</p> def", 80).equals("abc def"), "news summary strips html");
        String longDesc = "あ".repeat(100);
        check(NewsFeed.summarizeDesc(longDesc, 80).length() == 81, "news summary truncated");
        check(NewsFeed.xmlTag("<item><title><![CDATA[見出し]]></title></item>", "title").equals("見出し"), "news xmlTag cdata");
        check(NewsFeed.rssTime("Sat, 28 Nov 2026 09:30:00 +0900").equals("9:30"), "news rss time");
        String rss0 = "<rss><channel>"
            + "<item><title>地震のニュース</title><link>http://n/1</link><description>震度5弱を観測</description><pubDate>Sat, 28 Nov 2026 09:30:00 +0900</pubDate></item>"
            + "<item><title>通常の話題</title><link>http://n/2</link><description>説明</description><pubDate>Sat, 28 Nov 2026 08:00:00 +0900</pubDate></item>"
            + "</channel></rss>";
        String rss1 = "<rss><channel>"
            + "<item><title>地震のニュース</title><link>http://n/1</link><description>重複</description><pubDate>Sat, 28 Nov 2026 09:30:00 +0900</pubDate></item>"
            + "<item><title>台風接近</title><link>http://n/3</link><description>大雨に注意</description><pubDate>Sat, 28 Nov 2026 07:00:00 +0900</pubDate></item>"
            + "</channel></rss>";
        List<NewsFeed.NewsItem> items = NewsFeed.parseNews(rss0, rss1);
        check(items.size() == 3, "news merged dedup by link");
        check(items.get(0).title().equals("地震のニュース"), "news disaster first");
        check(items.get(1).title().equals("台風接近"), "news disaster second");
        check(items.get(2).title().equals("通常の話題"), "news general last");
        check(NewsFeed.parseRss(null).isEmpty(), "news null rss empty");
        check(NewsFeed.DISASTER_KEYWORDS.contains("線状降水帯"), "news keywords include linear rain");
    }

    // ----------------------------------------
    // 🌧️ レーダー
    // ----------------------------------------
    private static void testRadar() {
        Object data = Json.parse("{\"radar\":{\"past\":[{\"time\":100,\"path\":\"/v2/a\"},{\"time\":200,\"path\":\"/v2/b\"}]}}");
        Radar.RainFrame f = Radar.parseRainFrame(data);
        check(f!= null && f.path().equals("/v2/b") && f.time() == 200, "radar latest frame");
        check(Radar.parseRainFrame(Json.parse("{}")) == null, "radar no frame null");
        Object jma = Json.parse("[{\"basetime\":\"20261128000500\",\"validtime\":\"20261128000500\"}]");
        Radar.JmaFrame jf = Radar.parseJmaFrame(jma);
        check(jf!= null && jf.baseTime().equals("20261128000500"), "jma frame parsed");
        check(jf.epochSec() > 0, "jma frame epoch");
        check(Radar.jmaTileUrl(jf, 8, 10, 20).equals(
        "https://www.jma.go.jp/bosai/jmatile/data/nowc/20261128000500/none/20261128000500/surf/hrpns/8/10/20.png"), "jma tile url");
        // 🧪 フレーム選択: 予報要素（basetime != validtime）や不正な時刻は採用せず、
        // 実況要素のうち validtime が最大のものを配列順に依らず選ぶ
        Object mixed = Json.parse("["
            + "{\"basetime\":\"20261128000000\",\"validtime\":\"20261128010000\"},"
            + "{\"basetime\":\"20261128001000\",\"validtime\":\"20261128001000\"},"
            + "{\"basetime\":\"20261128000500\",\"validtime\":\"20261128000500\"},"
            + "{\"basetime\":\"20261301000000\",\"validtime\":\"20261301000000\"},"
            + "{\"basetime\":\"202611280015\",\"validtime\":\"202611280015\"}]");
        Radar.JmaFrame sel = Radar.parseJmaFrame(mixed);
        check(sel != null && sel.validTime().equals("20261128001000"), "jma frame selects max valid actual frame");
        // 🧪 有効な実況フレームが無ければ null（無検証採用や鮮度の捏造をしない）
        check(Radar.parseJmaFrame(Json.parse("[{\"basetime\":\"20261128000000\",\"validtime\":\"20261128000500\"}]")) == null,
                "jma frame forecast-only null");
        check(Radar.parseJmaFrame(Json.parse("[]")) == null, "jma frame empty null");
        check(Radar.ageText(0, 1000).equals("観測時刻を取得できませんでした"), "radar age unknown epoch not fabricated");
        check(Radar.ageMinutes(1000, 1000 + 5 * 60) == 5, "radar age minutes");
        check(Radar.ageMinutes(2000, 1000) == 0, "radar age future clamped");
        check(Radar.ageText(1000, 1000 + 5 * 60).equals("約5分前の観測"), "radar age text");
        contains(Radar.ageText(1000, 1000 + 30 * 60), "古い情報です", "radar age stale note");
        int[] xy = Radar.tileXY(36.3219, 139.0023, 8);
        check(xy[0] == 226 && xy[1] == 100, "tile XY takasaki z8");
    }
}
