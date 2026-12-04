package aegis.parse;

import aegis.core.Json;

import java.util.Map;

// ========================================
// 🏷️ AdvisoryLabels — 警報系15種別のラベル・色表
// ========================================
// 📝 文言と色の正は Aegis Bot の embed 正典 (aegis-bot src/embeds/<kind>.ts)。
// Aegis 系全体統一・段階 4 で、従来このクライアントが落としていた
// 10 種別 (flood / sediment / tornado / record-rain / linear-rain /
// volcano / river / dam / heat / evacuation) の表示を bosai の
// lib/kind-labels.ts と同じ表で揃える。色は Bot の Discord embed 色
// (16進数) をそのまま文字列で保持する (このクライアントの通知は
// テキスト形式のため、色は Event.colorHex に載せて将来の embed
// 通知用に保持し、テストで正典との一致を固定する)
public final class AdvisoryLabels {
    private AdvisoryLabels() {}

    // ----------------------------------------
    // 🏷️ 種別名 (ハブの20種別すべて)
    // ----------------------------------------
    public static final Map<String, String> KIND_LABELS = Map.ofEntries(
            Map.entry("quake", "地震情報"),
            Map.entry("eew", "緊急地震速報"),
            Map.entry("tsunami", "津波情報"),
            Map.entry("warning", "気象警報・注意報"),
            Map.entry("typhoon", "台風情報"),
            Map.entry("flood", "指定河川洪水予報"),
            Map.entry("sediment", "土砂災害警戒情報"),
            Map.entry("tornado", "竜巻注意情報"),
            Map.entry("record-rain", "記録的短時間大雨情報"),
            Map.entry("linear-rain", "顕著な大雨に関する情報"),
            Map.entry("volcano", "火山情報"),
            Map.entry("river", "河川情報"),
            Map.entry("dam", "ダム情報"),
            Map.entry("heat", "熱中症警戒アラート"),
            Map.entry("evacuation", "避難情報"),
            Map.entry("quake-advisory", "地震関連の臨時・解説情報"),
            Map.entry("weather-info", "気象情報"),
            Map.entry("power-outage", "停電情報"),
            Map.entry("telecom-outage", "通信障害情報"),
            Map.entry("road-closure", "道路規制情報"));

    // 🏷️ 種別名。表に無い種別はハブの種別文字列そのままを返す
    public static String kindLabel(String kind) {
        return KIND_LABELS.getOrDefault(kind == null ? "" : kind, kind == null ? "" : kind);
    }

    // ----------------------------------------
    // 🎨 固定色の種別 (Bot の embed 色)
    // ----------------------------------------
    public static final String SEDIMENT_COLOR = "#d32f2f";
    public static final String TORNADO_COLOR = "#e64a19";
    public static final String RECORD_RAIN_COLOR = "#5e35b1";
    public static final String LINEAR_RAIN_COLOR = "#5e35b1";
    public static final String WEATHER_INFO_COLOR = "#607d8b";
    public static final String POWER_OUTAGE_COLOR = "#e64a19";
    public static final String POWER_OUTAGE_RECOVERED_COLOR = "#43a047";
    public static final String TELECOM_OUTAGE_DOWN_COLOR = "#d32f2f";
    public static final String TELECOM_OUTAGE_DEGRADED_COLOR = "#ef6c00";
    public static final String TELECOM_OUTAGE_RECOVERED_COLOR = "#43a047";
    // 🛣️ 道路規制情報の色 (通行止め中は停電情報と同じ橙赤、解除は
    // 停電・通信障害の復旧と同じ緑)
    public static final String ROAD_CLOSURE_COLOR = "#e64a19";
    public static final String ROAD_CLOSURE_LIFTED_COLOR = "#43a047";

    // road-closure cause category labels (hub vocabulary -> Japanese; unknown values
    // pass through raw, the same rule as the other status vocabularies)
    public static String roadClosureCategoryLabel(String category) {
        return switch (category == null ? "" : category) {
            case "accident" -> "事故";
            case "debris" -> "落下物";
            case "vehicle" -> "故障車";
            case "emergency-work" -> "緊急工事";
            case "weather-disaster" -> "気象・災害";
            case "planned-work" -> "工事・作業";
            case "other" -> "その他";
            default -> category == null ? "" : category;
        };
    }

    // road-closure road class labels (hub vocabulary -> Japanese; unknown values pass through raw)
    public static String roadClosureClassLabel(String roadClass) {
        return switch (roadClass == null ? "" : roadClass) {
            case "expressway" -> "高速道路";
            case "national" -> "国道";
            case "prefectural" -> "都道府県道";
            default -> roadClass == null ? "" : roadClass;
        };
    }

    // telecom-outage status labels (hub vocabulary -> Japanese; unknown values pass through raw).
    // Used both for the event status and for docomo's per-prefecture area status.
    public static String telecomOutageStatusLabel(String status) {
        return switch (status == null ? "" : status) {
            case "degraded" -> "利用しづらい";
            case "down" -> "利用不可";
            case "recovered" -> "復旧";
            default -> status == null ? "" : status;
        };
    }

    // 📋 影響エリアの表示上限 (先頭10件＋ほかN件。避難情報の地区上限と同じ流儀)
    public static final int TELECOM_AREA_LIMIT = 10;

    // quake-advisory colours: 警戒=red, 注意/北海道・三陸=orange, 調査中=yellow-dark, else grey-blue
    public static String quakeAdvisoryColor(String category, String keyword) {
        if ("巨大地震警戒".equals(keyword)) return "#d32f2f";
        if ("巨大地震注意".equals(keyword) || "hokkaido-sanriku".equals(category)) return "#ef6c00";
        if ("調査中".equals(keyword)) return "#f9a825";
        return "#607d8b";
    }
    // power-outage transition labels (hub vocabulary -> Japanese; unknown values pass through raw)
    public static String powerOutageTransitionLabel(String transition) {
        return switch (transition == null ? "" : transition) {
            case "occurred" -> "新規発生";
            case "grew" -> "増加";
            case "shrank" -> "減少（部分復旧）";
            case "changed" -> "内訳変更";
            case "recovered" -> "全復旧";
            default -> transition == null ? "" : transition;
        };
    }
    public static String quakeAdvisoryCategoryLabel(String category) {
        return switch (category == null ? "" : category) {
            case "nankai-temporary" -> "南海トラフ地震臨時情報";
            case "nankai-commentary" -> "南海トラフ地震関連解説情報";
            case "hokkaido-sanriku" -> "北海道・三陸沖後発地震注意情報";
            default -> category == null ? "" : category;
        };
    }

    // 🌊 洪水予報の色 (Bot flood.ts: 解除・重要度0は緑、氾濫発生は紫、
    // 危険は赤、警戒は橙、注意は黄)
    public static String floodColor(int severity, boolean cancelled) {
        if (cancelled || severity <= 0) return "#43a047";
        if (severity >= 5) return "#8e24aa";
        if (severity == 4) return "#d32f2f";
        if (severity == 3) return "#ef6c00";
        return "#f9a825";
    }

    // 🌋 火山の色 (Bot volcano.ts: 噴火速報とレベル4以上は赤、
    // レベル3と噴火警報・予報は橙、それ以外は灰青)
    public static String volcanoColor(String category, Integer level) {
        if ("噴火速報".equals(category)) return "#d32f2f";
        if (level != null && level >= 4) return "#d32f2f";
        if (level != null && level >= 3) return "#ef6c00";
        if ("噴火警報・予報".equals(category)) return "#ef6c00";
        return "#607d8b";
    }

    // 🌋 噴火警戒レベルの表示名 (レベル番号＋名称)
    public static String volcanoLevelLabel(Integer level, String levelName) {
        if (level == null) return "";
        return levelName != null && !levelName.isEmpty()
                ? "レベル" + level + "（" + levelName + "）" : "レベル" + level;
    }

    // 🏞️ 河川の状態色 (Bot river.ts: 状態の数値化 stateSeverity で引く)
    public static String riverColor(int stateSeverity) {
        if (stateSeverity >= 5) return "#8e24aa";
        if (stateSeverity == 4) return "#d32f2f";
        if (stateSeverity == 3) return "#e64a19";
        if (stateSeverity == 2) return "#ef6c00";
        if (stateSeverity == 1) return "#f9a825";
        if (stateSeverity < 0) return "#757575";
        return "#42a5f5";
    }

    // 🏞️ ダムの色 (Bot dam.ts: 放流中は橙、停止中は青)
    public static String damColor(boolean discharging) {
        return discharging ? "#ef6c00" : "#42a5f5";
    }

    // 🌡️ 熱中症の色 (Bot heat.ts: 特別警戒は紫、判定中は赤、警戒は橙)
    public static String heatColor(int level) {
        if (level >= 3) return "#8e24aa";
        if (level == 2) return "#d32f2f";
        if (level == 1) return "#ef6c00";
        return "#757575";
    }

    // ----------------------------------------
    // 🏃 避難情報 (Bot evacuation.ts)
    // ----------------------------------------
    // ⚠️ 警戒レベルの名称 (3=高齢者等避難 / 4=避難指示 / 5=緊急安全確保)
    public static String evacuationLevelLabel(int level) {
        return switch (level) {
            case 3 -> "レベル3 高齢者等避難";
            case 4 -> "レベル4 避難指示";
            case 5 -> "レベル5 緊急安全確保";
            default -> "レベル" + level;
        };
    }

    // 🎨 警戒レベルの公式色 (3=赤 #d32f2f / 4=紫 #8e24aa /
    // 5=黒 #212121)。レベル不明の発令は警戒色の橙、解除は灰
    public static String evacuationColor(String status, Integer maxLevel) {
        if ("lifted".equals(status)) return "#78909c";
        if (maxLevel != null) {
            switch (maxLevel) {
                case 5: return "#212121";
                case 4: return "#8e24aa";
                case 3: return "#d32f2f";
                default: break;
            }
        }
        return "#ef6c00";
    }

    // 🔗 避難情報の出典名 (Bot の規則: 公式ポータル由来は都道府県の
    // ポータル名、非公式フォールバックは媒体名そのもの)
    public static String evacuationSourceLabel(boolean official, String prefName) {
        return official ? prefName + "防災ポータル" : "Yahoo!天気・災害";
    }

    // 📋 対象地区の表示上限 (Bot と同じ10件。超過分は「ほかN地区」)
    public static final int EVACUATION_DISTRICT_LIMIT = 10;

    // 🌧️ 記録的短時間大雨の雨量種別 (Bot record-rain.ts: 「付近で約」は
    // 解析雨量、約なしの数値は観測)
    public static String rainfallTypeLabel(String rainfallType) {
        if ("observed".equals(rainfallType)) return "観測";
        if ("analysis".equals(rainfallType)) return "解析雨量";
        return "";
    }

    // 🔢 数値の表示整形 (5.0 → "5"、5.25 → "5.25")。欠測は null を返す
    public static String num(Object v) {
        if (!(v instanceof Number n)) return null;
        double d = n.doubleValue();
        if (d == Math.rint(d) && Math.abs(d) < 1e15) return String.valueOf((long) d);
        return String.valueOf(d);
    }

    // 🔢 整数として読む (読めなければ null)
    public static Integer intOrNull(Object v) {
        return v instanceof Number n ? n.intValue() : null;
    }

    // 🕐 ハブの発表時刻の表示 (ISO 8601 原表記・JST 表記のどちらでも
    // 原文を保つ。bosai の issuedMeta と同じく解釈できない形式は
    // そのまま出す)
    public static String reportTime(Map<String, Object> e) {
        String t = Json.str(e.get("reportDatetime"));
        return t.isEmpty() ? Json.str(e.get("time")) : t;
    }
}
