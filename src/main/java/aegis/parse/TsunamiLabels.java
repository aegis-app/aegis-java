package aegis.parse;

// ========================================
// 🌊 TsunamiLabels — 津波のラベル表
// ========================================
// 📝 文言の正は Aegis Bot の表 (aegis-bot src/scale.ts の
// TSUNAMI_KIND_TEXTS と src/embeds/tsunami.ts の grade 表)。
// Aegis 系全体統一・段階 1 で Bot 文言へ統一した。A.A.S の語彙は
// 閉じている (tsunamiKind 7 値 / grade 5 値) が、表に無い値は生の
// 英語を出さず中立な文言へ倒す
public final class TsunamiLabels {
    private TsunamiLabels() {}

    // 🌊 grade (区域・イベントの格付け) の表示名。Unknown・表に無い
    // 値は「津波情報」。旧実装は Unknown を「津波予報」と訳して
    // いたが、津波予報は「若干の海面変動が予想される」という確定
    // した区分であり、未知の値へ被せると意味が変わるため改めた
    public static String gradeLabel(String grade) {
        return switch (grade == null ? "" : grade) {
            case "MajorWarning" -> "大津波警報";
            case "Warning" -> "津波警報";
            case "Watch" -> "津波注意報";
            case "Forecast" -> "津波予報";
            default -> "津波情報";
        };
    }

    // 🌊 tsunamiKind (地震の津波の見通し) の表示文。Bot の文の形
    // (embed) と同一。国外イベントの Unknown は「情報が無い」の
    // 意味のため「情報なし」へ振り替える。Checking・Unknown・
    // 表に無い値は「調査中」
    public static String kindLabel(String kind, boolean foreign) {
        if (foreign && "Unknown".equals(kind)) return "情報なし";
        return switch (kind == null ? "" : kind) {
            case "None" -> "津波の心配はありません";
            case "NonEffective" -> "若干の海面変動が予想されますが、津波被害の心配はありません";
            case "Forecast" -> "若干の海面変動の可能性があります";
            case "Advisory" -> "津波注意報が発表されています";
            case "Warning" -> "津波警報が発表されています";
            default -> "調査中";
        };
    }
}
