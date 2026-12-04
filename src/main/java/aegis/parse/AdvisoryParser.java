package aegis.parse;

import aegis.core.Event;
import aegis.core.Json;
import aegis.core.Severity;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

// ========================================
// 📋 AdvisoryParser — 警報系15種別の汎用変換
// ========================================
// 📌 Aegis 系全体統一・段階 4: 従来このクライアントが検証で落として
// いた10種別 (flood / sediment / tornado / record-rain / linear-rain /
// volcano / river / dam / heat / evacuation) を、種別ごとの薄い
// 変換関数＋共通の本文レンダラで Event 化する。タイトル・メタ行
// (時刻/官署/対象)・本文行の3点セットに整形する形は bosai の
// AdvisoryItem モデル (lib/kind-labels.ts) と Android の汎用表示
// (DisplayText.kt) と同じ汎用モデルで、ラベル・色は
// AdvisoryLabels の正典表に従う
// 🕐 時刻のラベル規則: 発表のみの種別は「発表時刻」、河川・ダムは
// 「観測時刻」と明示し、発生時刻とは決して書かない (共通仕様 §2)
// 📌 入力はハブのイベントそのもの (A2sConvert が検証済みのもの)。
// 必須項目が読めない場合は null を返し、呼び出し側が落とす
// (黙って落とすのではなく、検証を通った種別は必ず1件になる)
public final class AdvisoryParser {
    private AdvisoryParser() {}

    // 📋 対応する15種別 (ハブの種別文字列)
    public static final List<String> ADVISORY_KINDS = List.of(
            "flood", "sediment", "tornado", "record-rain", "linear-rain",
            "volcano", "river", "dam", "heat", "evacuation",
            "quake-advisory", "weather-info", "power-outage", "telecom-outage",
            "road-closure");

    public static boolean isAdvisoryKind(String kind) {
        return ADVISORY_KINDS.contains(kind);
    }

    // ----------------------------------------
    // 🔄 入口: ハブイベント1件 → Event 1件
    // ----------------------------------------
    public static Event parse(Map<String, Object> e) {
        if (e == null) return null;
        return switch (Json.str(e.get("kind"))) {
            case "flood" -> flood(e);
            case "sediment" -> sediment(e);
            case "tornado" -> tornado(e);
            case "record-rain" -> recordRain(e);
            case "linear-rain" -> linearRain(e);
            case "volcano" -> volcano(e);
            case "river" -> river(e);
            case "dam" -> dam(e);
            case "heat" -> heat(e);
            case "evacuation" -> evacuation(e);
            case "quake-advisory" -> quakeAdvisory(e);
            case "weather-info" -> weatherInfo(e);
            case "power-outage" -> powerOutage(e);
            case "telecom-outage" -> telecomOutage(e);
            case "road-closure" -> roadClosure(e);
            default -> null;
        };
    }

    // ----------------------------------------
    // 🧱 共通レンダラ: タイトル＋メタ行＋本文行 → Event
    // ----------------------------------------
    // 📌 本文は「メタ行 (／ 区切り)」「本文行…」の順。出典行は
    // Event.formatMessage が (出典: {source} / {occurredAt}) の
    // 既存形式で付けるため、ここでは occurredAt に代表時刻
    // (発表時刻または観測時刻) を入れる
    private static Event build(Map<String, Object> e, String kind, String title,
                               Severity severity, String colorHex,
                               List<String> meta, List<String> lines, String occurredAt) {
        List<String> body = new ArrayList<>();
        String metaLine = String.join(" ／ ", meta);
        if (!metaLine.isEmpty()) body.add(metaLine);
        body.addAll(lines);
        Event ev = new Event(kind, title, String.join("\n", body));
        ev.severity = severity;
        ev.colorHex = colorHex;
        ev.occurredAt = occurredAt == null ? "" : occurredAt;
        String key = Json.str(e.get("key"));
        ev.eventId = key.isEmpty() ? ev.ensureId() : "a2s-" + key;
        return ev;
    }

    // 📝 見出し文＋本文の行 (本文が見出しと同一なら見出しのみ)
    private static List<String> textLines(String headline, String text) {
        List<String> lines = new ArrayList<>();
        if (!headline.isEmpty()) lines.add(headline);
        if (!text.isEmpty() && !text.equals(headline)) lines.add(text);
        return lines;
    }

    // 🔗 メタ行の部品 (空の部品は落とす)
    private static List<String> meta(String... parts) {
        List<String> out = new ArrayList<>();
        for (String p : parts) if (p != null && !p.isEmpty()) out.add(p);
        return out;
    }

    private static String labelled(String label, String value) {
        return value == null || value.isEmpty() ? null : label + ": " + value;
    }

    private static String joined(List<Object> values) {
        List<String> ss = new ArrayList<>();
        for (Object o : values) {
            String s = Json.str(o);
            if (!s.isEmpty()) ss.add(s);
        }
        return String.join("、", ss);
    }

    private static List<String> strList(Object v) {
        List<String> out = new ArrayList<>();
        for (Object o : Json.arr(v)) {
            String s = Json.str(o);
            if (!s.isEmpty()) out.add(s);
        }
        return out;
    }

    // ----------------------------------------
    // 🌊 指定河川洪水予報
    // ----------------------------------------
    private static Event flood(Map<String, Object> e) {
        int severity = AdvisoryLabels.intOrNull(e.get("severity")) instanceof Integer s ? s : 0;
        boolean cancelled = Json.bool(e.get("cancelled"));
        String title = Json.str(e.get("title"));
        if (title.isEmpty()) title = (Json.str(e.get("river")) + " " + Json.str(e.get("category"))).trim();
        if (cancelled) title += "（解除）";
        Severity sev = cancelled ? Severity.MEDIUM
                : severity >= 4 ? Severity.CRITICAL
                : severity == 3 ? Severity.HIGH : Severity.MEDIUM;
        List<String> lines = textLines(Json.str(e.get("headline")), Json.str(e.get("text")));
        // 📍 対象観測所の現況 (Bot と同じ先頭8件＋ほかN観測所)
        List<Object> stations = Json.arr(e.get("stations"));
        if (!stations.isEmpty()) {
            List<String> parts = new ArrayList<>();
            for (Object sObj : stations.subList(0, Math.min(8, stations.size()))) {
                Map<String, Object> s = Json.obj(sObj);
                List<String> p = new ArrayList<>();
                p.add(Json.str(s.get("name")));
                String wl = Json.str(s.get("waterLevel"));
                if (!wl.isEmpty()) p.add("水位 " + wl + "m");
                String cond = Json.str(s.get("condition"));
                if (!cond.isEmpty()) p.add(cond);
                parts.add(String.join(" / ", p));
            }
            int rest = stations.size() - parts.size();
            lines.add("対象観測所の現況: " + String.join("、", parts) + (rest > 0 ? " ほか" + rest + "観測所" : ""));
        }
        String time = AdvisoryLabels.reportTime(e);
        return build(e, "flood", title, sev, AdvisoryLabels.floodColor(severity, cancelled),
                meta(labelled("対象河川", joined(Json.arr(e.get("rivers")))),
                        labelled("予報区域", Json.str(e.get("area"))),
                        labelled("種別", Json.str(e.get("category"))),
                        labelled("発表官署", Json.str(e.get("office"))),
                        labelled("発表時刻", time)),
                lines, time);
    }

    // ----------------------------------------
    // 🏔️ 土砂災害警戒情報
    // ----------------------------------------
    private static Event sediment(Map<String, Object> e) {
        boolean released = Json.bool(e.get("released"));
        String title = "土砂災害警戒情報 " + Json.str(e.get("prefName")) + " " + Json.str(e.get("cityName"))
                + (released ? "（解除）" : "");
        String time = AdvisoryLabels.reportTime(e);
        List<String> lines = new ArrayList<>();
        String headline = Json.str(e.get("headline"));
        if (!headline.isEmpty()) lines.add(headline);
        return build(e, "sediment", title.trim(), released ? Severity.MEDIUM : Severity.HIGH,
                AdvisoryLabels.SEDIMENT_COLOR,
                meta(labelled("発表時刻", time)), lines, time);
    }

    // ----------------------------------------
    // 🌪️ 竜巻注意情報
    // ----------------------------------------
    private static Event tornado(Map<String, Object> e) {
        boolean witnessed = Json.bool(e.get("witnessed"));
        String time = AdvisoryLabels.reportTime(e);
        return build(e, "tornado", witnessed ? "竜巻注意情報（目撃情報あり）" : "竜巻注意情報",
                Severity.HIGH, AdvisoryLabels.TORNADO_COLOR,
                meta(labelled("発表時刻", time),
                        labelled("対象地域", String.join("、", strList(e.get("areas")))),
                        labelled("発表官署", Json.str(e.get("office"))),
                        labelled("有効期限", Json.str(e.get("validUntil")))),
                textLines(Json.str(e.get("headline")), Json.str(e.get("text"))), time);
    }

    // ----------------------------------------
    // 🌧️ 記録的短時間大雨情報
    // ----------------------------------------
    private static Event recordRain(Map<String, Object> e) {
        String type = AdvisoryLabels.rainfallTypeLabel(Json.str(e.get("rainfallType")));
        String label = Json.str(e.get("rainfallLabel"));
        String rain = label.isEmpty() ? null
                : "雨量（1時間）: " + (type.isEmpty() ? label : label + "（" + type + "）");
        String time = AdvisoryLabels.reportTime(e);
        return build(e, "record-rain", "記録的短時間大雨情報",
                Severity.HIGH, AdvisoryLabels.RECORD_RAIN_COLOR,
                meta(labelled("発表時刻", time),
                        labelled("地点", Json.str(e.get("station"))),
                        rain,
                        labelled("対象地域", String.join("、", strList(e.get("areas"))))),
                textLines(Json.str(e.get("headline")), Json.str(e.get("text"))), time);
    }

    // ----------------------------------------
    // 🌧️ 顕著な大雨に関する情報 (線状降水帯)
    // ----------------------------------------
    private static Event linearRain(Map<String, Object> e) {
        String title = Json.str(e.get("title"), "顕著な大雨に関する情報");
        String time = AdvisoryLabels.reportTime(e);
        return build(e, "linear-rain", title,
                Severity.HIGH, AdvisoryLabels.LINEAR_RAIN_COLOR,
                meta(labelled("発表時刻", time),
                        labelled("対象地域", String.join("、", strList(e.get("areas")))),
                        labelled("発表官署", Json.str(e.get("office")))),
                textLines(Json.str(e.get("headline")), Json.str(e.get("text"))), time);
    }

    // ----------------------------------------
    // 🌋 火山情報
    // ----------------------------------------
    private static Event volcano(Map<String, Object> e) {
        String category = Json.str(e.get("category"));
        Integer level = AdvisoryLabels.intOrNull(e.get("level"));
        Severity sev = "噴火速報".equals(category) || (level != null && level >= 4) ? Severity.CRITICAL
                : (level != null && level >= 3) || "噴火警報・予報".equals(category) ? Severity.HIGH
                : Severity.MEDIUM;
        List<String> lines = textLines(Json.str(e.get("headline")), Json.str(e.get("text")));
        // 🌋 構造化詳細 (噴火時刻・火口名 / 噴煙の流向・高度) があれば行で足す
        Map<String, Object> eruption = Json.obj(e.get("eruption"));
        if (!eruption.isEmpty()) {
            List<String> p = new ArrayList<>();
            String et = Json.str(eruption.get("time"));
            if (!et.isEmpty()) p.add("噴火時刻: " + et);
            String crater = Json.str(eruption.get("craterName"));
            if (!crater.isEmpty()) p.add("火口: " + crater);
            if (!p.isEmpty()) lines.add(String.join(" ／ ", p));
        }
        Map<String, Object> plume = Json.obj(e.get("plume"));
        if (!plume.isEmpty()) {
            List<String> p = new ArrayList<>();
            String dir = Json.str(plume.get("direction"));
            if (!dir.isEmpty()) p.add("噴煙の流向: " + dir);
            String h = AdvisoryLabels.num(plume.get("heightAboveCraterM"));
            if (h != null) p.add("噴煙高度: 火口上 " + h + "m");
            if (!p.isEmpty()) lines.add(String.join(" ／ ", p));
        }
        String time = AdvisoryLabels.reportTime(e);
        String levelLabel = AdvisoryLabels.volcanoLevelLabel(level, Json.str(e.get("levelName")));
        return build(e, "volcano", (Json.str(e.get("volcanoName")) + " " + category).trim(), sev,
                AdvisoryLabels.volcanoColor(category, level),
                meta(labelled("発表時刻", time),
                        labelled("噴火警戒レベル", levelLabel),
                        labelled("対象市町村", String.join("、", strList(e.get("areas"))))),
                lines, time);
    }

    // ----------------------------------------
    // 🏞️ 河川観測値 (川の防災情報。値は速報値)
    // ----------------------------------------
    private static Event river(Map<String, Object> e) {
        int stateSeverity = AdvisoryLabels.intOrNull(e.get("stateSeverity")) instanceof Integer s ? s : 0;
        boolean isLevel = !"rain".equals(Json.str(e.get("metric")));
        String value = AdvisoryLabels.num(e.get("value"));
        String current;
        if (isLevel) {
            current = value != null ? "現在水位: " + value + "m" : "現在水位: 欠測";
        } else {
            List<String> p = new ArrayList<>();
            if (value != null) p.add("時間雨量: " + value + "mm");
            String r10 = AdvisoryLabels.num(e.get("rain10m"));
            if (r10 != null) p.add("10分雨量: " + r10 + "mm");
            current = p.isEmpty() ? "雨量: 欠測" : String.join(" ／ ", p);
        }
        List<String> lines = new ArrayList<>();
        if (isLevel) {
            // 📏 基準水位 (設定があるものだけ。Bot river.ts と同じ並び)
            Map<String, Object> t = Json.obj(e.get("thresholds"));
            List<String> p = new ArrayList<>();
            String[][] defs = {{"standby", "水防団待機"}, {"caution", "氾濫注意"}, {"refuge", "避難判断"},
                    {"danger", "氾濫危険"}, {"flood", "氾濫発生"}};
            for (String[] d : defs) {
                String v = AdvisoryLabels.num(t.get(d[0]));
                if (v != null) p.add(d[1] + " " + v + "m");
            }
            if (!p.isEmpty()) lines.add("基準水位: " + String.join(" / ", p));
        }
        lines.add("値は速報値（未精査）です。");
        Severity sev = stateSeverity >= 4 ? Severity.CRITICAL
                : stateSeverity == 3 ? Severity.HIGH
                : stateSeverity >= 1 ? Severity.MEDIUM
                : stateSeverity == 0 ? Severity.LOW : Severity.INFO;
        String observed = Json.str(e.get("observedAt"), Json.str(e.get("time")));
        String title = (Json.str(e.get("riverName")) + " " + Json.str(e.get("stationName"))
                + "（" + Json.str(e.get("levelState")) + "）").trim();
        return build(e, "river", title, sev, AdvisoryLabels.riverColor(stateSeverity),
                meta(labelled("水系", Json.str(e.get("systemName"))), current,
                        labelled("観測時刻", observed)),
                lines, observed);
    }

    // ----------------------------------------
    // 🏞️ ダム諸量 (川の防災情報。値は速報値)
    // ----------------------------------------
    private static Event dam(Map<String, Object> e) {
        boolean discharging = Json.bool(e.get("discharging"));
        String observed = Json.str(e.get("observedAt"), Json.str(e.get("time")));
        String title = (Json.str(e.get("name")) + "（" + Json.str(e.get("riverName")) + "） "
                + (discharging ? "放流開始" : "放流停止")).trim();
        return build(e, "dam", title, discharging ? Severity.MEDIUM : Severity.LOW,
                AdvisoryLabels.damColor(discharging),
                meta(labelled("水系", Json.str(e.get("systemName"))),
                        "貯水率: " + numOrMissing(e.get("storageRate"), "%"),
                        "貯水位: " + numOrMissing(e.get("storageLevel"), "m"),
                        "全流入量: " + numOrMissing(e.get("inflow"), "m³/s"),
                        "全放流量: " + numOrMissing(e.get("outflow"), "m³/s"),
                        labelled("観測時刻", observed)),
                List.of("値は速報値（未精査）です。"), observed);
    }

    private static String numOrMissing(Object v, String unit) {
        String n = AdvisoryLabels.num(v);
        return n == null ? "欠測" : n + unit;
    }

    // ----------------------------------------
    // 🌡️ 熱中症警戒アラート
    // ----------------------------------------
    private static Event heat(Map<String, Object> e) {
        int level = AdvisoryLabels.intOrNull(e.get("level")) instanceof Integer l ? l : 0;
        boolean released = Json.bool(e.get("released"));
        Severity sev = released ? Severity.MEDIUM
                : level >= 3 ? Severity.CRITICAL
                : level == 2 ? Severity.HIGH
                : level == 1 ? Severity.MEDIUM : Severity.LOW;
        // 🎯 対象日 (フラグが立っている日だけ)
        List<String> targets = new ArrayList<>();
        for (String key : List.of("target1", "target2")) {
            Map<String, Object> t = Json.obj(e.get(key));
            Integer flag = AdvisoryLabels.intOrNull(t.get("flag"));
            String date = Json.str(t.get("date"));
            if (flag != null && flag >= 1 && !date.isEmpty()) {
                targets.add((key.equals("target1") ? "当日（" : "翌日（") + date + "）");
            }
        }
        String wbgt = null;
        String mw = AdvisoryLabels.num(e.get("maxWbgt"));
        if (mw != null) {
            String st = Json.str(e.get("maxWbgtStation"));
            wbgt = "日最高WBGT: " + mw + (st.isEmpty() ? "" : "（" + st + "）");
        }
        List<String> lines = new ArrayList<>();
        // 🌡️ 地点別の日最高 WBGT (先頭5地点＋ほかN地点)
        List<Object> stations = Json.arr(e.get("stations"));
        if (!stations.isEmpty()) {
            List<String> parts = new ArrayList<>();
            for (Object sObj : stations.subList(0, Math.min(5, stations.size()))) {
                Map<String, Object> s = Json.obj(sObj);
                String w = AdvisoryLabels.num(s.get("wbgt"));
                if (w != null) parts.add(Json.str(s.get("name")) + " " + w);
            }
            int rest = stations.size() - parts.size();
            if (!parts.isEmpty()) lines.add("地点別WBGT: " + String.join("、", parts) + (rest > 0 ? " ほか" + rest + "地点" : ""));
        }
        String time = AdvisoryLabels.reportTime(e);
        String title = (Json.str(e.get("levelName")) + " " + Json.str(e.get("areaName"))).trim();
        return build(e, "heat", title, sev, AdvisoryLabels.heatColor(level),
                meta(labelled("都道府県", Json.str(e.get("prefName"))),
                        labelled("発表時刻", time),
                        labelled("対象日", String.join(" / ", targets)),
                        wbgt),
                lines, time);
    }

    // ----------------------------------------
    // 🏃 避難情報
    // ----------------------------------------
    private static Event evacuation(Map<String, Object> e) {
        boolean lifted = "lifted".equals(Json.str(e.get("status")));
        Integer maxLevel = AdvisoryLabels.intOrNull(e.get("maxLevel"));
        Severity sev = lifted ? Severity.MEDIUM
                : maxLevel != null && maxLevel >= 4 ? Severity.CRITICAL : Severity.HIGH;
        String place = Json.str(e.get("prefName")) + Json.str(e.get("cityName"));
        String title = lifted ? "避難情報 解除 " + place : "避難情報 " + place;
        List<String> lines = new ArrayList<>();
        String headline = Json.str(e.get("headline"));
        if (!headline.isEmpty()) lines.add(headline);
        // 📋 対象地区 (Bot と同じ先頭10件＋ほかN地区)
        List<Object> districts = Json.arr(e.get("districts"));
        if (!districts.isEmpty()) {
            List<String> parts = new ArrayList<>();
            int limit = Math.min(AdvisoryLabels.EVACUATION_DISTRICT_LIMIT, districts.size());
            for (Object dObj : districts.subList(0, limit)) {
                Map<String, Object> d = Json.obj(dObj);
                String name = Json.str(d.get("name"));
                if (name.isEmpty()) continue;
                String cat = Json.str(d.get("category"));
                parts.add(cat.isEmpty() ? name : name + "（" + cat + "）");
            }
            int rest = districts.size() - parts.size();
            lines.add("対象地区（" + districts.size() + "地区）: " + String.join("、", parts)
                    + (rest > 0 ? " ほか" + rest + "地区" : ""));
        }
        // ⚠️ 非公式ソース (Yahoo! フォールバック) は公式発表と取り違え
        // ないよう本文で明示する (Bot の規則)
        boolean official = Json.bool(e.get("official"));
        if (!official) {
            lines.add("⚠️ 非公式ソース（Yahoo!天気・災害）由来の情報です。避難の判断は自治体・都道府県の公式発表を確認してください");
        }
        String url = Json.str(e.get("sourceUrl"));
        if (!url.isEmpty()) lines.add("詳細: " + url);
        // 🕐 発表時刻 (announcedAt。代表時刻 time と同値)
        String time = Json.str(e.get("announcedAt"), Json.str(e.get("time")));
        List<String> totals = new ArrayList<>();
        String hh = AdvisoryLabels.num(e.get("totalHouseholds"));
        if (hh != null) totals.add(hh + "世帯");
        String pp = AdvisoryLabels.num(e.get("totalPeople"));
        if (pp != null) totals.add(pp + "人");
        return build(e, "evacuation", title, sev,
                AdvisoryLabels.evacuationColor(Json.str(e.get("status")), maxLevel),
                meta(maxLevel != null ? "警戒レベル: " + AdvisoryLabels.evacuationLevelLabel(maxLevel) : null,
                        labelled("発表時刻", time),
                        totals.isEmpty() ? null : "対象: " + String.join("・", totals)),
                lines, time);
    }

    // ----------------------------------------
    // 地震関連臨時・解説情報 (quake-advisory)
    // ----------------------------------------
    private static Event quakeAdvisory(Map<String, Object> e) {
        String category = Json.str(e.get("category"));
        String keyword = Json.str(e.get("keyword"));
        String title = Json.str(e.get("title"));
        if (title.isEmpty()) title = AdvisoryLabels.quakeAdvisoryCategoryLabel(category);
        Severity sev = "巨大地震警戒".equals(keyword) ? Severity.CRITICAL
                : "巨大地震注意".equals(keyword) || "hokkaido-sanriku".equals(category) ? Severity.HIGH : Severity.MEDIUM;
        String time = AdvisoryLabels.reportTime(e);
        return build(e, "quake-advisory", title, sev,
                AdvisoryLabels.quakeAdvisoryColor(category, keyword.isEmpty() ? null : keyword),
                meta(labelled("分類", AdvisoryLabels.quakeAdvisoryCategoryLabel(category)),
                        labelled("キーワード", keyword),
                        labelled("発表官署", Json.str(e.get("office"))),
                        labelled("発表時刻", time)),
                textLines(Json.str(e.get("headline")), Json.str(e.get("text"))), time);
    }

    // ----------------------------------------
    // 気象情報 (weather-info)
    // ----------------------------------------
    private static Event weatherInfo(Map<String, Object> e) {
        String title = Json.str(e.get("title"), "気象情報");
        String time = AdvisoryLabels.reportTime(e);
        return build(e, "weather-info", title, Severity.MEDIUM, AdvisoryLabels.WEATHER_INFO_COLOR,
                meta(labelled("分類", Json.str(e.get("category"))),
                        labelled("対象地域", String.join("、", strList(e.get("areas")))),
                        labelled("発表官署", Json.str(e.get("office"))),
                        labelled("発表時刻", time)),
                textLines(Json.str(e.get("headline")), Json.str(e.get("text"))), time);
    }

    // ----------------------------------------
    // 停電情報 (power-outage)
    // ----------------------------------------
    private static Event powerOutage(Map<String, Object> e) {
        boolean recovered = "recovered".equals(Json.str(e.get("status")));
        String transition = Json.str(e.get("transition"));
        List<String> lines = new ArrayList<>();
        List<Object> munis = Json.arr(e.get("municipalities"));
        if (!munis.isEmpty()) {
            List<String> parts = new ArrayList<>();
            for (Object mObj : munis) {
                Map<String, Object> m = Json.obj(mObj);
                String name = Json.str(m.get("name"));
                if (name.isEmpty()) continue;
                String label = Json.str(m.get("householdsLabel"));
                StringBuilder sb = new StringBuilder(name);
                if (!label.isEmpty()) sb.append(" ").append(label);
                // districts pass through explicitly
                List<Object> districts = Json.arr(m.get("districts"));
                if (!districts.isEmpty()) {
                    List<String> ds = new ArrayList<>();
                    for (Object dObj : districts) {
                        Map<String, Object> d = Json.obj(dObj);
                        String dn = Json.str(d.get("name"));
                        if (dn.isEmpty()) continue;
                        String dl = Json.str(d.get("householdsLabel"));
                        ds.add(dl.isEmpty() ? dn : dn + " " + dl);
                    }
                    if (!ds.isEmpty()) sb.append("（").append(String.join("、", ds)).append("）");
                }
                parts.add(sb.toString());
            }
            if (!parts.isEmpty()) lines.add("停電市区町村: " + String.join("、", parts));
        }
        String url = Json.str(e.get("sourceUrl"));
        if (!url.isEmpty()) lines.add("出典: " + url);
        String time = Json.str(e.get("reportedAt"), Json.str(e.get("time")));
        String total = Json.str(e.get("totalHouseholdsLabel"));
        String title = (recovered ? "停電復旧 " : "停電情報 ") + Json.str(e.get("prefName")) + "（" + Json.str(e.get("utilityName")) + "）";
        return build(e, "power-outage", title.trim(), recovered ? Severity.MEDIUM : Severity.HIGH,
                recovered ? AdvisoryLabels.POWER_OUTAGE_RECOVERED_COLOR : AdvisoryLabels.POWER_OUTAGE_COLOR,
                meta(labelled("事業者", Json.str(e.get("utilityName"))),
                        labelled("都道府県", Json.str(e.get("prefName"))),
                        labelled("状態", recovered ? "復旧" : "停電中"),
                        labelled("遷移", AdvisoryLabels.powerOutageTransitionLabel(transition)),
                        total.isEmpty() ? null : "合計: " + total,
                        labelled("発表時刻", time)),
                lines, time);
    }

    // ----------------------------------------
    // 通信障害情報 (telecom-outage)
    // ----------------------------------------
    // 📌 有効集合型 (停電情報と同じ)。スコープは事業者で、復旧
    // (recovered) は配信専用イベント。状態は必ず日本語ラベルで出し、
    // ハブの英語値をそのまま表示しない (未知の値は素通し)。
    // docomo はエリア (都道府県) ごとに状態が付くため併記し、
    // 他事業者は状態なしのエリア行をそのまま出す
    private static Event telecomOutage(Map<String, Object> e) {
        String status = Json.str(e.get("status"));
        boolean recovered = "recovered".equals(status);
        String statusLabel = AdvisoryLabels.telecomOutageStatusLabel(status);
        List<String> lines = new ArrayList<>();
        // 📍 影響エリア (先頭10件＋ほかN件)
        List<Object> areas = Json.arr(e.get("areas"));
        if (!areas.isEmpty()) {
            List<String> parts = new ArrayList<>();
            int limit = Math.min(AdvisoryLabels.TELECOM_AREA_LIMIT, areas.size());
            for (Object aObj : areas.subList(0, limit)) {
                Map<String, Object> a = Json.obj(aObj);
                String name = Json.str(a.get("name"));
                if (name.isEmpty()) continue;
                String aStatus = Json.str(a.get("status"));
                parts.add(aStatus.isEmpty() ? name
                        : name + "（" + AdvisoryLabels.telecomOutageStatusLabel(aStatus) + "）");
            }
            int rest = areas.size() - parts.size();
            if (!parts.isEmpty()) lines.add("影響エリア（" + areas.size() + "件）: "
                    + String.join("、", parts) + (rest > 0 ? " ほか" + rest + "件" : ""));
        }
        // 📝 概要 (対象サービス・原因などの短い抜粋。ハブ側で上限300字)
        String detail = Json.str(e.get("detail"));
        if (!detail.isEmpty()) lines.add("概要: " + detail);
        String url = Json.str(e.get("sourceUrl"));
        if (!url.isEmpty()) lines.add("出典: " + url);
        // 🕐 時刻は意味を取り違えないラベルで出す: 発生 (startedAt) /
        // 復旧 (endedAt) / 出典の掲載・更新 (reportedAt)。代表時刻は
        // ハブの time (= startedAt、無ければ reportedAt)
        String startedAt = Json.str(e.get("startedAt"));
        String endedAt = Json.str(e.get("endedAt"));
        String reportedAt = Json.str(e.get("reportedAt"));
        String time = Json.str(e.get("time"));
        if (time.isEmpty()) time = startedAt.isEmpty() ? reportedAt : startedAt;
        String carrierName = Json.str(e.get("carrierName"));
        String title = (recovered ? "通信障害復旧 " : "通信障害 ") + carrierName
                + (recovered || statusLabel.isEmpty() ? "" : "（" + statusLabel + "）");
        Severity sev = recovered ? Severity.MEDIUM
                : "down".equals(status) ? Severity.HIGH : Severity.MEDIUM;
        String color = recovered ? AdvisoryLabels.TELECOM_OUTAGE_RECOVERED_COLOR
                : "down".equals(status) ? AdvisoryLabels.TELECOM_OUTAGE_DOWN_COLOR
                : AdvisoryLabels.TELECOM_OUTAGE_DEGRADED_COLOR;
        return build(e, "telecom-outage", title.trim(), sev, color,
                meta(labelled("事業者", carrierName),
                        labelled("状態", statusLabel),
                        labelled("発生時刻", startedAt),
                        labelled("復旧時刻", endedAt),
                        labelled("掲載時刻", reportedAt)),
                lines, time);
    }

    // ----------------------------------------
    // 🛣️ 道路規制情報 (road-closure)
    // ----------------------------------------
    // 📌 有効集合型 (停電・通信障害と同じ)。ハブは現在有効な通行止めの
    // 全リストを保持し、リストから消えた規制を status="lifted" で
    // 1回だけ配信する (最後に有効だった内容のまま)。接続時の
    // スナップショット再生からはハブ側で除外されるため、河川・ダムと
    // 同じく REST ポーリング対象外で SSE でのみ受ける
    // (A2sClient のコメント・DESIGN 判断記録 16 参照)
    // 🕐 時刻は意味を取り違えないラベルで出す: 規制開始 (startedAt) /
    // 解除予定 (liftPlannedAt) / 発表 (announcedAt。RSS 由来のみ)。
    // 代表時刻はハブの time (= startedAt ?? announcedAt ?? 取得時刻)
    private static Event roadClosure(Map<String, Object> e) {
        boolean lifted = "lifted".equals(Json.str(e.get("status")));
        String title = Json.str(e.get("title"));
        if (title.isEmpty()) {
            title = (Json.str(e.get("roadName")) + " " + Json.str(e.get("section")) + " 通行止").trim();
        }
        if (lifted) title += "（解除）";
        // 📍 路線表記 (路線番号がある場合のみ併記する)
        String routeCode = Json.str(e.get("routeCode"));
        String roadName = Json.str(e.get("roadName"));
        String road = routeCode.isEmpty() ? roadName : roadName + "（" + routeCode + "）";
        // 📝 原因は分類ラベルと出典の原文の両方を出す (分類は原文からの
        // 導出のため、原文だけ・分類だけにしない)
        String categoryLabel = AdvisoryLabels.roadClosureCategoryLabel(Json.str(e.get("category")));
        String causeText = Json.str(e.get("causeText"));
        String cause = causeText.isEmpty() ? categoryLabel
                : categoryLabel.isEmpty() || categoryLabel.equals(causeText) ? causeText
                : categoryLabel + "（" + causeText + "）";
        String lengthKm = AdvisoryLabels.num(e.get("lengthKm"));
        List<String> lines = new ArrayList<>();
        if (Json.bool(e.get("winter"))) lines.add("冬期通行規制（冬期通行止め）です。");
        String note = Json.str(e.get("note"));
        if (!note.isEmpty()) lines.add("備考: " + note);
        String url = Json.str(e.get("sourceUrl"));
        if (!url.isEmpty()) lines.add("出典: " + url);
        String time = Json.str(e.get("time"));
        return build(e, "road-closure", title, lifted ? Severity.MEDIUM : Severity.HIGH,
                lifted ? AdvisoryLabels.ROAD_CLOSURE_LIFTED_COLOR : AdvisoryLabels.ROAD_CLOSURE_COLOR,
                meta(labelled("都道府県", Json.str(e.get("prefecture"))),
                        labelled("路線", road),
                        labelled("方向", Json.str(e.get("direction"))),
                        labelled("区間", Json.str(e.get("section"))),
                        labelled("原因", cause),
                        labelled("状態", lifted ? "解除" : "通行止め"),
                        labelled("道路種別", AdvisoryLabels.roadClosureClassLabel(Json.str(e.get("roadClass")))),
                        labelled("管理者", Json.str(e.get("administrator"))),
                        labelled("規制開始時刻", Json.str(e.get("startedAt"))),
                        labelled("解除予定時刻", Json.str(e.get("liftPlannedAt"))),
                        labelled("発表時刻", Json.str(e.get("announcedAt"))),
                        lengthKm == null ? null : "規制延長: " + lengthKm + "km"),
                lines, time);
    }
}
